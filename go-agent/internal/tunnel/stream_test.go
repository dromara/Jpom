//
// Copyright (c) 2019 Of Him Code Technology Studio
// Jpom is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
// 			http://license.coscl.org.cn/MulanPSL2
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
// See the Mulan PSL v2 for more details.
//

package tunnel

import (
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"runtime"
	"sync/atomic"
	"testing"
	"time"
)

// TestRequestBodyStreamsWithoutBuffering 反证点：改造前请求体全部收在 bytes.Buffer，
// 64 MiB 上传即 64 MiB 常驻；改造后按隧道分片流式喂入本机请求。
func TestRequestBodyStreamsWithoutBuffering(t *testing.T) {
	var received int64
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		size, _ := io.Copy(io.Discard, r.Body)
		atomic.StoreInt64(&received, size)
		_, _ = w.Write([]byte("ok"))
	}))
	defer server.Close()
	client := newProbeClient(t, server.URL, 0)
	state := client.newRequestState(&Frame{Type: TypeReq, Sid: "sid-stream", Method: http.MethodPost, Path: "/upload"})
	client.requests.Store("sid-stream", state)
	client.wg.Add(1)
	go client.runRequest(state)

	const chunkSize = 32 * 1024
	const total = 64 << 20
	chunk := make([]byte, chunkSize)
	runtime.GC()
	var before runtime.MemStats
	runtime.ReadMemStats(&before)
	for sent := 0; sent < total; sent += chunkSize {
		client.pushBody(state, chunk)
	}
	client.finishRequest("sid-stream")
	done := make(chan struct{})
	go func() { client.wg.Wait(); close(done) }()
	select {
	case <-done:
	case <-time.After(60 * time.Second):
		t.Fatalf("request did not finish")
	}
	var after runtime.MemStats
	runtime.ReadMemStats(&after)
	growth := int64(after.HeapAlloc) - int64(before.HeapAlloc)
	t.Logf("sent=%dMB received=%dMB heapGrowth=%dMB", total>>20, atomic.LoadInt64(&received)>>20, growth>>20)
	if atomic.LoadInt64(&received) != total {
		t.Fatalf("received=%d want=%d", atomic.LoadInt64(&received), total)
	}
	if growth > 16<<20 {
		t.Fatalf("heap growth %dMB exceeds 16MB: request body must be streamed", growth>>20)
	}
}

// TestRequestBodyLimitAborts 超过 max-request-body-bytes 时中断该请求，不阻塞其它请求。
func TestRequestBodyLimitAborts(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_, _ = io.Copy(io.Discard, r.Body)
	}))
	defer server.Close()
	client := newProbeClient(t, server.URL, 1<<20)
	state := client.newRequestState(&Frame{Type: TypeReq, Sid: "sid-limit", Method: http.MethodPost, Path: "/upload"})
	client.requests.Store("sid-limit", state)
	client.wg.Add(1)
	go client.runRequest(state)
	chunk := make([]byte, 32*1024)
	for sent := 0; sent < 4<<20; sent += len(chunk) {
		client.pushBody(state, chunk)
	}
	state.mu.Lock()
	failed := state.failed
	state.mu.Unlock()
	if !failed {
		t.Fatalf("expected request marked failed after exceeding limit")
	}
}

func newProbeClient(t *testing.T, localBase string, maxBody int64) *Client {
	t.Helper()
	client, err := New(Options{
		ServerURL:           "ws://127.0.0.1:1",
		MachineID:           "probe",
		Key:                 "probe",
		LocalHTTPBase:       localBase,
		MaxConcurrency:      2,
		Timeout:             10 * time.Second,
		MaxRequestBodyBytes: maxBody,
		Logger:              slog.New(slog.NewTextHandler(io.Discard, nil)),
	})
	if err != nil {
		t.Fatalf("new client: %v", err)
	}
	return client
}

// TestPushBodyAfterAbortDoesNotPanic 覆盖 B1：请求被中断后仍有分片到达，不得 panic。
func TestPushBodyAfterAbortDoesNotPanic(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		// 不读 body 直接返回 400：本机请求提前结束
		w.WriteHeader(http.StatusBadRequest)
	}))
	defer server.Close()
	client := newProbeClient(t, server.URL, 0)
	state := client.newRequestState(&Frame{Type: TypeReq, Sid: "sid-abort", Method: http.MethodPost, Path: "/upload"})
	client.requests.Store("sid-abort", state)
	client.wg.Add(1)
	go client.runRequest(state)
	chunk := make([]byte, 32*1024)
	for sent := 0; sent < 8<<20; sent += len(chunk) {
		client.pushBody(state, chunk) // 不得 panic
	}
	client.finishRequest("sid-abort")
	done := make(chan struct{})
	go func() { client.wg.Wait(); close(done) }()
	select {
	case <-done:
	case <-time.After(30 * time.Second):
		t.Fatalf("request did not finish")
	}
}

// TestPushBodyDoesNotBlockWhenHandlerReturns 覆盖 B2：本机 handler 不读 body 时，
// readLoop 侧的分片投递必须能退出（不能永久阻塞整条隧道）。
func TestPushBodyDoesNotBlockWhenHandlerReturns(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusBadRequest)
	}))
	defer server.Close()
	client := newProbeClient(t, server.URL, 0)
	state := client.newRequestState(&Frame{Type: TypeReq, Sid: "sid-block", Method: http.MethodPost, Path: "/upload"})
	client.requests.Store("sid-block", state)
	client.wg.Add(1)
	go client.runRequest(state)
	chunk := make([]byte, 32*1024)
	deadline := time.Now().Add(10 * time.Second)
	sent := 0
	for time.Now().Before(deadline) {
		donePush := make(chan struct{})
		go func() {
			client.pushBody(state, chunk)
			close(donePush)
		}()
		select {
		case <-donePush:
		case <-time.After(100 * time.Millisecond):
			t.Fatalf("pushBody blocked >100ms after handler returned (must be non-blocking)")
		}
		sent++
		if sent > 400 { // 12.8 MB：旧实现会在 handler 返回后仍阻塞
			break
		}
	}
	client.finishRequest("sid-block")
	t.Logf("pushed=%d chunks in %s", sent, time.Since(deadline.Add(-10*time.Second)).Truncate(time.Millisecond))
}

// TestSlowUploadIsNotKilledByProcessingTimeout 覆盖 B3：上传耗时超过 Timeout 仍应成功。
func TestSlowUploadIsNotKilledByProcessingTimeout(t *testing.T) {
	var received int64
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		size, _ := io.Copy(io.Discard, r.Body)
		atomic.StoreInt64(&received, size)
	}))
	defer server.Close()
	client := newProbeClient(t, server.URL, 0)
	client.opts.Timeout = time.Second // 上传明显超过 1s
	state := client.newRequestState(&Frame{Type: TypeReq, Sid: "sid-slow", Method: http.MethodPost, Path: "/upload"})
	client.requests.Store("sid-slow", state)
	client.wg.Add(1)
	go client.runRequest(state)
	chunk := make([]byte, 32*1024)
	const total = 4 << 20
	for sent := 0; sent < total; sent += len(chunk) {
		client.pushBody(state, chunk)
		time.Sleep(40 * time.Millisecond) // 约 5s 的上传
	}
	client.finishRequest("sid-slow")
	done := make(chan struct{})
	go func() { client.wg.Wait(); close(done) }()
	select {
	case <-done:
	case <-time.After(60 * time.Second):
		t.Fatalf("slow upload did not finish")
	}
	if atomic.LoadInt64(&received) != total {
		t.Fatalf("received=%d want=%d", atomic.LoadInt64(&received), total)
	}
}
