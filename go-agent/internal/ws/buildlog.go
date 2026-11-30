//
// Copyright (c) 2019 Of Him Code Technology Studio
// Jpom is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
// 			http://license.coscl.org.cn/MulanPSL2
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
// See the Mulan PSL v2 for more details.
//

package ws

import (
	"strconv"
	"sync"
	"time"

	"github.com/dromara/Jpom/go-agent/internal/app"
	"github.com/dromara/Jpom/go-agent/internal/builder"
	"github.com/dromara/Jpom/go-agent/internal/httpx"
	"github.com/dromara/Jpom/go-agent/internal/i18n"
)

// buildLogPingInterval 心跳间隔（PROTOCOL §3：每 10s 一次，Server 20s 无帧转 /build/status）。
const buildLogPingInterval = 10 * time.Second

// buildLogResubscribeDelay 订阅者被摘除后重新订阅前的退避，避免慢消费者场景下空转。
const buildLogResubscribeDelay = 200 * time.Millisecond

// HandleBuildLog 暴露 WS /build-log?jobId=..&fromSeq=..（PROTOCOL §3）。
//
// 约定与 agent 既有 WS 一致：Server 是 websocket 客户端，握手鉴权走查询参数
// （Jpom-Agent-Authorize），因此注册为 public 路由。这是**只读流**，收到的文本帧一律忽略
// （只用于探测对端关闭）。
func HandleBuildLog(a *app.App, builds *builder.Manager) httpx.Handler {
	return func(c *httpx.Context) {
		session, err := upgrade(c)
		if err != nil {
			return
		}
		lang := query(c.R, "lang")
		if lang == "" && a.Config != nil {
			lang = a.Config.Jpom.System.Lang
		}
		if !a.CheckAuthorize(query(c.R, authorizeParam)) {
			a.Log().Warn("build log websocket authorization failed", "remote", c.R.RemoteAddr)
			session.CloseWithReason(closeCannotAccept, i18n.T(lang, "i18n.auth_info_error.c184"))
			return
		}
		jobID := query(c.R, "jobId")
		fromSeq, _ := strconv.Atoi(query(c.R, "fromSeq"))
		streamJobLog(session, builds, jobID, fromSeq, lang)
	}
}

// streamJobLog 把 job 事件流推给一个 WS 会话，直到任务终态或对端断开。
//
// 订阅者会因构建日志洪峰写满发送缓冲而被摘除（见 builder.JobLog.emit）。此时不能直接
// 断开连接：Server 只连一次、不带 fromSeq 重连，断开就意味着再也收不到 exit 终态，
// 构建会一直停在「构建中」。因此这里按已发送的最大 seq 自动续订，把摘除变成对
// Server 完全透明的内部重连；job 已不存在（进程重启/清理）时按 lost 终态收尾。
func streamJobLog(session *Session, builds *builder.Manager, jobID string, fromSeq int, lang string) {
	done := make(chan struct{})
	var once sync.Once
	stop := func() { once.Do(func() { close(done) }) }
	defer stop()
	defer session.Close()

	go func() {
		for {
			if _, _, readErr := session.Read(); readErr != nil {
				stop()
				return
			}
		}
	}()

	ticker := time.NewTicker(buildLogPingInterval)
	defer ticker.Stop()

	sent := fromSeq
	for {
		backlog, live, cancel, err := builds.Subscribe(jobID, sent)
		if err != nil {
			// 未知 job：按 lost 终态收尾，Server 直接把构建判失败。
			_ = session.SendJSON(builder.Event{
				Type:    builder.TypeExit,
				State:   builder.StateLost,
				Message: i18n.T(lang, "i18n.task_not_exist.47e9"),
			})
			return
		}
		exited := false
		sendFailed := false
		for _, event := range backlog {
			if sendErr := session.SendJSON(event); sendErr != nil {
				sendFailed = true
				break
			}
			if event.Seq > sent {
				sent = event.Seq
			}
			if event.Type == builder.TypeExit {
				exited = true
			}
		}
		if sendFailed {
			cancel()
			return
		}
		if exited {
			cancel()
			return
		}

	live:
		for {
			select {
			case event, ok := <-live:
				if !ok {
					// 慢消费者被摘除：按已发送 seq 续订，退避后重新订阅补发。
					break live
				}
				if sendErr := session.SendJSON(event); sendErr != nil {
					cancel()
					return
				}
				if event.Seq > sent {
					sent = event.Seq
				}
				if event.Type == builder.TypeExit {
					cancel()
					return
				}
			case <-ticker.C:
				if sendErr := session.SendJSON(builder.Event{Type: builder.TypePing}); sendErr != nil {
					cancel()
					return
				}
			case <-done:
				cancel()
				return
			}
		}
		cancel()
		select {
		case <-time.After(buildLogResubscribeDelay):
		case <-done:
			return
		}
	}
}
