//
// Copyright (c) 2019 Of Him Code Technology Studio
// Jpom is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
// 			http://license.coscl.org.cn/MulanPSL2
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
// See the Mulan PSL v2 for more details.
//

package script

import (
	"os"
	"path/filepath"
	"testing"
	"time"
)

// TestReadLogFileMissingFileIsError 固定「脚本执行日志页」的历史契约：
// 日志文件不存在时返回错误（HTTP 层 → code=405 + i18n.log_file_error），
// 与修复前 os.ReadFile 的行为一致；控制台附加（Attach）则对缺文件宽容跳过。
func TestReadLogFileMissingFileIsError(t *testing.T) {
	missing := filepath.Join(t.TempDir(), "not-exist.log")
	if _, _, err := ReadLogFile(missing, 1); err == nil {
		t.Fatalf("缺失日志必须返回错误（否则前端会显示空日志而不是提示）")
	} else if !os.IsNotExist(err) {
		t.Fatalf("应保留 os.IsNotExist 语义，got %v", err)
	}
}

// TestAttachToleratesDeletedLogFile 固定 P2-b：运行中执行日志被清理时，
// 控制台附加必须静默跳过回放（旧行为），不能把错误抛给前端、也不能摘掉会话。
func TestAttachToleratesDeletedLogFile(t *testing.T) {
	instance := testApp(t)
	manager := NewManager(instance)
	executor := NewExecutor(manager)
	// 用足够长的运行时间，让「删除日志 → 附加回放」稳定发生在执行过程中：
	// 若命令先结束，execution 会从 running 里摘掉，Attach 会按新执行重新创建日志并回放它的行，
	// 断言就变成「got N 行」而不稳定（历史 flaky：2.11.16.2 / .5 / .6 各出现过一次）。
	item := map[string]any{"id": "s5", "name": "attach", "context": "sleep 30", "workspaceId": "DEFAULT"}
	executeID := NewExecutionID()
	if err := executor.Start(item, executeID, "", nil, "zh-CN"); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(executor.CloseAll)
	logFile := manager.LogFile("s5", executeID)
	deadline := time.Now().Add(5 * time.Second)
	// 必须等「首屏内容已落盘」再删：只等文件存在时，Start 之后的首次写入（开始执行等 2 行）可能还没发生，
	// 删掉后那两行写入会把文件重新建出来，随后 Attach 就会回放 2 行，断言随机失败（2027-01-01 压力复现 got 2）。
	for {
		if fi, err := os.Stat(logFile); err == nil && fi.Size() > 0 {
			break
		}
		if time.Now().After(deadline) {
			t.Fatalf("执行日志未生成: %s", logFile)
		}
		time.Sleep(20 * time.Millisecond)
	}
	if err := os.Remove(logFile); err != nil {
		t.Fatalf("删除日志: %v", err)
	}

	sent := 0
	if err := executor.Attach(item, executeID, "", "session-1", func(string) error {
		sent++
		return nil
	}, "zh-CN"); err != nil {
		t.Fatalf("日志被清理时附加必须宽容跳过，got error: %v", err)
	}
	if sent != 0 {
		t.Fatalf("没有可回放内容时应发送 0 行，got %d", sent)
	}
}
