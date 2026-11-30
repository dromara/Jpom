//
// Copyright (c) 2019 Of Him Code Technology Studio
// Jpom is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
// 			http://license.coscl.org.cn/MulanPSL2
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
// See the Mulan PSL v2 for more details.
//

package builder

import (
	"os"
	"path/filepath"
	"strings"
	"testing"

	"github.com/dromara/Jpom/go-agent/internal/proc"
)

// TestJobLogSeqAndReplay 覆盖 seq 单调分配、fromSeq 补发与日志文件落盘（PROTOCOL §3）。
func TestJobLogSeqAndReplay(t *testing.T) {
	logPath := filepath.Join(t.TempDir(), "#1.log")
	jobLog, err := NewJobLog(logPath, "UTF-8")
	if err != nil {
		t.Fatalf("NewJobLog: %v", err)
	}
	defer func() { _ = jobLog.Close() }()

	jobLog.StageStart(StagePull)
	jobLog.Log(StagePull, "line-1")
	jobLog.Log(StagePull, "line-2")

	backlog, live, cancel := jobLog.Subscribe(1)
	if len(backlog) != 2 || backlog[0].Seq != 2 || backlog[1].Line != "line-2" {
		t.Fatalf("补发历史异常: %+v", backlog)
	}
	jobLog.Log(StagePull, "line-3")
	select {
	case event := <-live:
		if event.Seq != 4 || event.Line != "line-3" {
			t.Fatalf("实时事件异常: %+v", event)
		}
	default:
		t.Fatalf("订阅者没有收到实时事件")
	}
	cancel()

	content, err := os.ReadFile(logPath)
	if err != nil {
		t.Fatalf("读取日志文件: %v", err)
	}
	// 只有 log 帧落文件（stage/env/result/exit 帧在 job 状态里）。
	if string(content) != "line-1\nline-2\nline-3\n" {
		t.Fatalf("日志文件内容异常: %q", string(content))
	}

	all, _, cancelAll := jobLog.Subscribe(0)
	if len(all) != 4 || all[0].Type != TypeStage || all[0].Event != "start" {
		t.Fatalf("fromSeq=0 应补发全部事件: %+v", all)
	}
	cancelAll()
}

// TestJobLogTruncateAndDecode 覆盖单行 8KiB 截断与控制台编码解码。
func TestJobLogTruncateAndDecode(t *testing.T) {
	logPath := filepath.Join(t.TempDir(), "#2.log")
	jobLog, err := NewJobLog(logPath, "GBK")
	if err != nil {
		t.Fatalf("NewJobLog: %v", err)
	}
	defer func() { _ = jobLog.Close() }()

	jobLog.Log(StageExecuteCommand, strings.Repeat("a", MaxLineBytes*2))
	encoded, err := proc.EncodeString("GBK", "中文输出")
	if err != nil {
		t.Fatalf("encode gbk: %v", err)
	}
	jobLog.LogBytes(StageExecuteCommand, append(encoded, '\n'))

	events, _, cancel := jobLog.Subscribe(0)
	defer cancel()
	if len(events) != 2 {
		t.Fatalf("事件数 = %d", len(events))
	}
	if len(events[0].Line) != MaxLineBytes {
		t.Errorf("超长行未截断: %d", len(events[0].Line))
	}
	if events[1].Line != "中文输出" {
		t.Errorf("GBK 解码异常: %q", events[1].Line)
	}
}

// TestJobLogBurstKeepsSubscriber 覆盖构建日志瞬时洪峰：突发 2000 行不应把正常订阅者
// 判成慢消费者（2026-11-28 群反馈的真实场景：Xcode 构建输出把 256 帧缓冲打满）。
func TestJobLogBurstKeepsSubscriber(t *testing.T) {
	jobLog, err := NewJobLog(filepath.Join(t.TempDir(), "#burst.log"), "UTF-8")
	if err != nil {
		t.Fatalf("NewJobLog: %v", err)
	}
	defer func() { _ = jobLog.Close() }()

	_, live, cancel := jobLog.Subscribe(0)
	defer cancel()
	for i := 0; i < 2000; i++ {
		jobLog.Log(StageExecuteCommand, "write-file /tmp/build/obj")
	}
	if buffered := len(live); buffered != 2000 {
		t.Fatalf("洪峰后订阅缓冲只剩 %d 帧（期望 2000），订阅者被误摘除", buffered)
	}
	select {
	case _, ok := <-live:
		if !ok {
			t.Fatal("洪峰后订阅者被摘除（channel 已关闭）")
		}
	default:
		t.Fatal("订阅通道为空")
	}
}

// TestJobLogSlowConsumerDropped 覆盖真正的慢消费者：超过发送缓冲后仍被摘除（防止构建进程
// 被不读的订阅者拖死），订阅方按已收 seq 续订即可补到 exit 终态。
func TestJobLogSlowConsumerDropped(t *testing.T) {
	jobLog, err := NewJobLog(filepath.Join(t.TempDir(), "#slow.log"), "UTF-8")
	if err != nil {
		t.Fatalf("NewJobLog: %v", err)
	}
	defer func() { _ = jobLog.Close() }()

	_, live, cancel := jobLog.Subscribe(0)
	defer cancel()
	for i := 0; i < subscriberBuffer+8; i++ {
		jobLog.Log(StageExecuteCommand, "chunk")
	}
	drained := 0
	for range live {
		drained++
	}
	if drained != subscriberBuffer {
		t.Fatalf("摘除位置异常：%d（期望 %d）", drained, subscriberBuffer)
	}

	jobLog.Exit(0, StateSuccess, "")
	backlog, _, cancelReplay := jobLog.Subscribe(drained)
	defer cancelReplay()
	// 摘除后继续产生的事件都还在环形缓冲里：续订从已收 seq 之后补发，末帧必须是 exit。
	if len(backlog) == 0 {
		t.Fatal("续订没有补到任何事件")
	}
	last := backlog[len(backlog)-1]
	if last.Type != TypeExit || last.State != StateSuccess {
		t.Fatalf("续订末帧应为 exit 终态: %+v", last)
	}
	if backlog[0].Seq != drained+1 {
		t.Fatalf("补发起点异常: %d（期望 %d）", backlog[0].Seq, drained+1)
	}
}
