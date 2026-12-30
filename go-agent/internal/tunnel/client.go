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
	"context"
	"encoding/base64"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/url"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"github.com/gorilla/websocket"

	"github.com/dromara/Jpom/go-agent/internal/agentid"
	"github.com/dromara/Jpom/go-agent/internal/jpomheader"
	"github.com/dromara/Jpom/go-agent/internal/netx"
)

const (
	authorizeHeader = jpomheader.Authorize
	workspaceHeader = jpomheader.WorkspaceID
	encryptHeader   = jpomheader.TransportEncryption

	// DefaultMaxRequestBodyBytes 是经隧道转发的单请求体默认上限（1 GiB）。
	DefaultMaxRequestBodyBytes int64 = 1 << 30
	// requestChunkBuffer 是单请求的待写分片槽位数（每片 ≤ chunkSize，默认 32 KiB）。
	requestChunkBuffer = 4
	// maxRequestDuration 是单次隧道转发（含上传）的绝对上限，兜住"请求体永远收不全"。
	maxRequestDuration = 30 * time.Minute

	initialRetry = 3 * time.Second
	maxRetry     = 60 * time.Second
	writeTimeout = 30 * time.Second
	chunkSize    = 32 * 1024
)

// fatal reject codes: configuration problem, retrying is pointless.
var fatalCodes = map[int]bool{4001: true, 4002: true, 4003: true}

// Options configures the agent side tunnel client.
type Options struct {
	ServerURL     string
	MachineID     string
	Key           string
	AgentVersion  string
	OS            string
	Arch          string
	LocalHTTPBase string
	LocalWSBase   string
	Authorize     string
	// UserAgent is the standardized outbound User-Agent (handshake + loopback, Java parity)
	UserAgent string
	// AuthUser/AuthToken 随 HELLO 上报（服务端自动注册机器资产时补齐通讯账号与授权摘要）
	AuthUser       string
	AuthToken      string
	MaxConcurrency int
	Timeout        time.Duration
	// MaxRequestBodyBytes 是经隧道转发的单请求体上限（默认 1 GiB）。
	MaxRequestBodyBytes int64
	Logger              *slog.Logger
}

func (o Options) validate() error {
	if strings.TrimSpace(o.ServerURL) == "" {
		return fmt.Errorf("tunnel server url is empty")
	}
	if strings.TrimSpace(o.MachineID) == "" {
		return fmt.Errorf("tunnel machine id is empty")
	}
	if strings.TrimSpace(o.Key) == "" {
		return fmt.Errorf("tunnel key is empty")
	}
	return nil
}

// requestState 是「服务端正在上传的请求体」。
//
// 请求体按隧道分片直接流入本机 HTTP 请求（io.Pipe），不再整包缓存：历史实现把
// 整个 body 收在 bytes.Buffer 里，大文件上传/大表单会按请求体积常驻内存，默认
// 并发 16 时可达数 GB。chunks 只有 requestChunkBuffer 个槽位，既提供背压又把
// 单请求内存固定住。
type requestState struct {
	frame *Frame
	pipeR *io.PipeReader
	pipeW *io.PipeWriter
	// chunks 永远不关闭：结束用 done 广播，避免「关闭后再发送」panic。
	chunks chan []byte
	// done 在请求结束（接收完成 / 超限 / 本机出错 / 隧道断开）时关闭。
	done chan struct{}
	// bodyComplete 只在请求体全部到达时关闭：处理超时从这一刻才开始算，
	// 否则大文件上传会被 30s 超时误杀（旧实现是收齐 body 之后才发起本机请求）。
	bodyComplete chan struct{}

	mu       sync.Mutex
	size     int64
	failed   bool
	maxBytes int64

	doneOnce     sync.Once
	completeOnce sync.Once
}

// finish 结束该请求（幂等）：唤醒阻塞中的分片发送方与写协程。
func (s *requestState) finish() {
	s.doneOnce.Do(func() { close(s.done) })
}

// markBodyComplete 标记请求体已收齐（幂等）。
func (s *requestState) markBodyComplete() {
	s.completeOnce.Do(func() { close(s.bodyComplete) })
}

type streamState struct {
	sid     string
	conn    *websocket.Conn
	writeMu sync.Mutex
	closed  atomic.Bool
}

// Client keeps an outbound WebSocket connection to the Jpom server and forwards
// server requests to the local agent HTTP/WS endpoints.
type Client struct {
	opts     Options
	log      *slog.Logger
	dialer   *websocket.Dialer
	http     *http.Client
	connMu   sync.RWMutex
	conn     *websocket.Conn
	writeMu  sync.Mutex
	requests sync.Map // sid -> *requestState
	streams  sync.Map // sid -> *streamState
	sem      chan struct{}
	// maxBody 是单请求体上限（<=0 表示不限制，仅用于兼容旧调用）。
	maxBody int64

	heartbeat int32
	connected atomic.Bool
	// pushSupported mirrors HELLO_ACK.push: never push to a server that did not
	// advertise PUSH support (an older server closes the tunnel on unknown frames).
	pushSupported atomic.Bool
	stopped       atomic.Bool
	stop          chan struct{}
	wg            sync.WaitGroup
}

// New creates a tunnel client.
func New(opts Options) (*Client, error) {
	if err := opts.validate(); err != nil {
		return nil, err
	}
	if opts.MaxConcurrency <= 0 {
		opts.MaxConcurrency = 16
	}
	if opts.Timeout <= 0 {
		opts.Timeout = 30 * time.Second
	}
	if opts.MaxRequestBodyBytes <= 0 {
		opts.MaxRequestBodyBytes = DefaultMaxRequestBodyBytes
	}
	logger := opts.Logger
	if logger == nil {
		logger = slog.Default()
	}
	return &Client{
		opts:   opts,
		log:    logger,
		dialer: websocket.DefaultDialer,
		// 整体超时由 executeRequest 的 watchdog 控制（上传阶段不计时），
		// 这里不能用 Client.Timeout，否则大上传仍会被按整体超时中断。
		http:    netx.Client(opts.UserAgent, 0),
		sem:     make(chan struct{}, opts.MaxConcurrency),
		maxBody: opts.MaxRequestBodyBytes,
		stop:    make(chan struct{}),
	}, nil
}

// Start begins the connect/reconnect loop in background.
func (c *Client) Start() {
	c.wg.Add(1)
	go func() {
		defer c.wg.Done()
		backoff := initialRetry
		for !c.stopped.Load() {
			started := time.Now()
			err := c.serve()
			if c.stopped.Load() {
				return
			}
			if err != nil {
				c.log.Warn("tunnel disconnected", "error", err)
			}
			if time.Since(started) > 30*time.Second {
				backoff = initialRetry
			}
			c.log.Info("tunnel reconnect scheduled", "after", backoff.String())
			select {
			case <-c.stop:
				return
			case <-time.After(backoff):
			}
			if backoff < maxRetry {
				backoff *= 2
				if backoff > maxRetry {
					backoff = maxRetry
				}
			}
		}
	}()
}

// Stop closes the connection and waits for the background loop.
func (c *Client) Stop() {
	if c.stopped.Swap(true) {
		return
	}
	close(c.stop)
	c.closeConn(websocket.CloseNormalClosure, "client stopped")
	c.wg.Wait()
}

// Connected reports whether the handshake completed and the socket is alive.
func (c *Client) Connected() bool {
	return c.connected.Load()
}

func (c *Client) serve() error {
	target, err := NormalizeURL(c.opts.ServerURL)
	if err != nil {
		return err
	}
	dialer := *c.dialer
	dialer.HandshakeTimeout = c.opts.Timeout
	conn, resp, err := dialer.Dial(target, agentid.Header(c.opts.UserAgent))
	if err != nil {
		if resp != nil {
			return fmt.Errorf("dial tunnel %s: %w (http %d)", target, err, resp.StatusCode)
		}
		return fmt.Errorf("dial tunnel %s: %w", target, err)
	}
	defer func() {
		_ = conn.Close()
	}()

	c.connMu.Lock()
	c.conn = conn
	c.connMu.Unlock()
	// 每条新连接都要重新等 HELLO_ACK 声明能力位，不能沿用上一条连接的结果
	c.pushSupported.Store(false)

	if err := c.handshake(conn); err != nil {
		return err
	}
	c.connected.Store(true)
	c.log.Info("tunnel connected", "server", target, "machine", c.opts.MachineID)
	defer func() {
		c.connected.Store(false)
		c.failAllPending()
	}()

	return c.readLoop(conn)
}

func (c *Client) handshake(conn *websocket.Conn) error {
	ts := time.Now().Unix()
	nonce := Nonce()
	hello := &Frame{
		Type:         TypeHello,
		MachineID:    c.opts.MachineID,
		Key:          c.opts.Key,
		AgentVersion: c.opts.AgentVersion,
		OS:           c.opts.OS,
		Arch:         c.opts.Arch,
		AuthUser:     c.opts.AuthUser,
		AuthToken:    c.opts.AuthToken,
		Ts:           ts,
		Nonce:        nonce,
		Sign:         Sign(c.opts.Key, c.opts.MachineID, ts, nonce),
	}
	payload, err := EncodeControl(hello)
	if err != nil {
		return err
	}
	if err := c.writeText(conn, payload); err != nil {
		return err
	}
	_ = conn.SetReadDeadline(time.Now().Add(c.opts.Timeout))
	for {
		_, data, err := conn.ReadMessage()
		if err != nil {
			return fmt.Errorf("wait hello ack: %w", err)
		}
		frame, err := DecodeControl(data)
		if err != nil {
			return err
		}
		switch frame.Type {
		case TypeHelloAck:
			_ = conn.SetReadDeadline(time.Time{})
			c.pushSupported.Store(frame.Push != nil && *frame.Push)
			if frame.Heartbeat > 0 {
				atomic.StoreInt32(&c.heartbeat, int32(frame.Heartbeat))
			}
			return nil
		case TypeReject:
			c.connected.Store(false)
			msg := frame.Msg
			if msg == "" {
				msg = "handshake rejected"
			}
			if fatalCodes[frame.Code] {
				c.stopped.Store(true)
			}
			return fmt.Errorf("handshake rejected: %s", msg)
		case TypePing:
			_ = c.writeControl(conn, &Frame{Type: TypePong})
		}
	}
}

func (c *Client) readLoop(conn *websocket.Conn) error {
	timeout := time.Duration(c.currentHeartbeat()) * time.Second * (MaxMissedPong + 1)
	for {
		if c.stopped.Load() {
			return nil
		}
		_ = conn.SetReadDeadline(time.Now().Add(timeout))
		messageType, data, err := conn.ReadMessage()
		if err != nil {
			return err
		}
		switch messageType {
		case websocket.TextMessage:
			c.onText(conn, data)
		case websocket.BinaryMessage:
			c.onBinary(data)
		}
	}
}

func (c *Client) currentHeartbeat() int {
	value := atomic.LoadInt32(&c.heartbeat)
	if value <= 0 {
		return DefaultHeartbeatSeconds
	}
	return int(value)
}

func (c *Client) onText(conn *websocket.Conn, data []byte) {
	frame, err := DecodeControl(data)
	if err != nil {
		c.log.Warn("invalid control frame", "error", err, "raw", string(data))
		return
	}
	switch frame.Type {
	case TypePing:
		_ = c.writeControl(conn, &Frame{Type: TypePong})
	case TypePong:
	case TypeReq:
		state := c.newRequestState(frame)
		c.requests.Store(frame.Sid, state)
		c.wg.Add(1)
		go c.runRequest(state)
	case TypeReqBodyEnd:
		c.finishRequest(frame.Sid)
	case TypeAbort:
		if _, ok := c.requests.LoadAndDelete(frame.Sid); ok {
			c.log.Debug("request aborted by server", "sid", frame.Sid, "code", frame.Code)
		}
		if value, ok := c.streams.LoadAndDelete(frame.Sid); ok {
			value.(*streamState).closeLocal(frame.Code)
		}
	case TypeOpen:
		c.handleOpen(frame)
	case TypeClose, TypeEnd:
		if value, ok := c.streams.LoadAndDelete(frame.Sid); ok {
			value.(*streamState).closeLocal(frame.Code)
		}
	}
}

func (c *Client) onBinary(data []byte) {
	sid, payload, fin, err := DecodeData(data)
	if err != nil {
		c.log.Warn("invalid data frame", "error", err)
		return
	}
	if value, ok := c.streams.Load(sid); ok {
		stream := value.(*streamState)
		if len(payload) > 0 {
			stream.writeMu.Lock()
			_ = stream.conn.WriteMessage(websocket.TextMessage, payload)
			stream.writeMu.Unlock()
		}
		if fin {
			_ = stream.conn.Close()
		}
		return
	}
	value, ok := c.requests.Load(sid)
	if !ok {
		return
	}
	state := value.(*requestState)
	if len(payload) > 0 {
		c.pushBody(state, payload)
	}
	if fin {
		c.finishRequest(sid)
	}
}

// newRequestState 建立一个流式请求体：隧道分片 → chunks → pipe → 本机 HTTP。
func (c *Client) newRequestState(frame *Frame) *requestState {
	pipeR, pipeW := io.Pipe()
	return &requestState{
		frame:        frame,
		pipeR:        pipeR,
		pipeW:        pipeW,
		chunks:       make(chan []byte, requestChunkBuffer),
		done:         make(chan struct{}),
		bodyComplete: make(chan struct{}),
		maxBytes:     c.maxBody,
	}
}

// finishRequest 表示请求体已全部到达：唤醒写协程排空并关闭写端（本机请求读到 EOF）。
func (c *Client) finishRequest(sid string) {
	value, ok := c.requests.LoadAndDelete(sid)
	if !ok {
		return
	}
	state := value.(*requestState)
	state.markBodyComplete()
	state.finish()
}

// pushBody 把一片请求体交给写入协程；超限时中断该请求并把剩余分片丢弃。
func (c *Client) pushBody(state *requestState, payload []byte) {
	state.mu.Lock()
	if state.failed {
		state.mu.Unlock()
		return
	}
	state.size += int64(len(payload))
	if state.maxBytes > 0 && state.size > state.maxBytes {
		state.failed = true
		state.mu.Unlock()
		state.finish()
		_ = state.pipeR.CloseWithError(errRequestBodyTooLarge)
		c.requests.Delete(state.frame.Sid)
		_ = c.writeControl(c.conn, &Frame{Type: TypeAbort, Sid: state.frame.Sid, Code: 413,
			Msg: fmt.Sprintf("request body exceeds %d bytes", state.maxBytes)})
		return
	}
	state.mu.Unlock()
	chunk := make([]byte, len(payload))
	copy(chunk, payload)
	select {
	case state.chunks <- chunk:
	case <-state.done:
	}
}

// runRequest 在并发名额内执行一次转发：先把分片灌入 pipe，再按流式回传响应。
func (c *Client) runRequest(state *requestState) {
	defer c.wg.Done()
	select {
	case c.sem <- struct{}{}:
	case <-c.stop:
		state.finish()
		_ = state.pipeR.CloseWithError(errTunnelStopped)
		return
	}
	defer func() { <-c.sem }()
	// 写协程：分片 → pipe。结束用 done 广播（不关闭 chunks，避免发送侧 panic）；
	// 本机请求不读 body 时（例如直接返回 4xx）写失败要标记失败并广播，避免 readLoop 卡死。
	go func() {
		defer func() { _ = state.pipeW.Close() }()
		for {
			select {
			case chunk := <-state.chunks:
				if _, err := state.pipeW.Write(chunk); err != nil {
					state.mu.Lock()
					state.failed = true
					state.mu.Unlock()
					state.finish()
					return
				}
			case <-state.done:
				for {
					select {
					case chunk := <-state.chunks:
						if _, err := state.pipeW.Write(chunk); err != nil {
							return
						}
					default:
						return
					}
				}
			}
		}
	}()
	defer func() {
		state.finish()
		c.requests.Delete(state.frame.Sid)
	}()
	c.executeRequest(state)
}

var (
	errRequestBodyTooLarge = fmt.Errorf("request body exceeds %d bytes", DefaultMaxRequestBodyBytes)
	errTunnelStopped       = fmt.Errorf("tunnel stopped")
)

func (c *Client) executeRequest(state *requestState) {
	frame := state.frame
	fail := func(code int, msg string) {
		state.finish()
		_ = state.pipeR.CloseWithError(io.ErrClosedPipe)
		_ = c.writeControl(c.conn, &Frame{Type: TypeAbort, Sid: frame.Sid, Code: code, Msg: msg})
	}
	defer func() { _ = state.pipeR.Close() }()
	target := strings.TrimSuffix(c.opts.LocalHTTPBase, "/") + frame.Path
	if !strings.HasPrefix(frame.Path, "/") {
		target = strings.TrimSuffix(c.opts.LocalHTTPBase, "/") + "/" + frame.Path
	}
	method := frame.Method
	if method == "" {
		method = http.MethodPost
	}
	// 超时只约束「请求体收齐之后」的处理阶段：上传时长由隧道分片决定，不能被
	// 30s 超时误杀（旧实现是收齐 body 才发起本机请求，因此只有处理耗时受限）。
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	go func() {
		select {
		case <-state.bodyComplete:
		case <-ctx.Done():
			return
		}
		timer := time.NewTimer(c.opts.Timeout)
		defer timer.Stop()
		select {
		case <-timer.C:
			cancel()
		case <-ctx.Done():
		}
	}()
	go func() {
		// 绝对上限：请求体始终不完整（服务端异常）时也不能永久占着并发名额。
		timer := time.NewTimer(maxRequestDuration)
		defer timer.Stop()
		select {
		case <-timer.C:
			cancel()
		case <-ctx.Done():
		}
	}()
	// GET 也要转发 body：服务端到插件端的「参数全部走表单 body」（隧道 TunnelRequestBody），
	// 例如 /build/download 的 jobId/buildModelId 就是这种形态；丢掉 body 会让 GET 请求丢参数
	// （2026-11-19 真机验证：产物下载一直 404）。本机 handler 通过 query+body 双读兼容。
	// 请求体按隧道分片流式喂入，不再整包驻留（见 requestState）。
	var reader io.Reader = state.pipeR
	request, err := http.NewRequestWithContext(ctx, method, target, reader)
	if err != nil {
		fail(400, err.Error())
		return
	}
	if c.opts.UserAgent != "" {
		// 回环请求同样带插件端统一标识（Java 端由 hutool 全局头覆盖同一路径）
		request.Header.Set(agentid.HeaderName, c.opts.UserAgent)
	}
	for name, value := range frame.Headers {
		switch strings.ToLower(name) {
		case "host", "connection", "content-length", "transfer-encoding", "accept-encoding", "keep-alive", "upgrade":
			continue
		}
		request.Header.Set(name, value)
	}
	if frame.ContentType != "" {
		request.Header.Set("Content-Type", frame.ContentType)
	}
	if c.opts.Authorize != "" {
		request.Header.Set(authorizeHeader, c.opts.Authorize)
	}
	response, err := c.http.Do(request)
	if err != nil {
		fail(502, err.Error())
		return
	}
	defer func() {
		_ = response.Body.Close()
	}()
	headers := map[string]string{}
	for name, values := range response.Header {
		switch strings.ToLower(name) {
		case "content-length", "transfer-encoding", "connection", "keep-alive", "server", "date":
			continue
		}
		if len(values) > 0 {
			headers[name] = values[0]
		}
	}
	if err := c.writeControl(c.conn, &Frame{Type: TypeRes, Sid: frame.Sid, Status: response.StatusCode, Headers: headers}); err != nil {
		return
	}
	buffer := make([]byte, chunkSize)
	for {
		read, readErr := response.Body.Read(buffer)
		if read > 0 {
			chunk := make([]byte, read)
			copy(chunk, buffer[:read])
			if err := c.writeBody(frame.Sid, chunk); err != nil {
				return
			}
		}
		if readErr == io.EOF {
			break
		}
		if readErr != nil {
			fail(502, readErr.Error())
			return
		}
	}
	_ = c.writeBodyFrame(frame.Sid, nil, true)
	_ = c.writeControl(c.conn, &Frame{Type: TypeEnd, Sid: frame.Sid})
}

func (c *Client) handleOpen(frame *Frame) {
	query := url.Values{}
	for key, value := range frame.Query {
		query.Set(key, value)
	}
	if c.opts.Authorize != "" {
		query.Set(authorizeHeader, c.opts.Authorize)
	}
	target := strings.TrimSuffix(c.opts.LocalWSBase, "/") + frame.Path
	if len(query) > 0 {
		target += "?" + query.Encode()
	}
	conn, resp, err := websocket.DefaultDialer.Dial(target, agentid.Header(c.opts.UserAgent))
	if err != nil {
		status := 0
		if resp != nil {
			status = resp.StatusCode
		}
		ok := false
		_ = c.writeControl(c.conn, &Frame{Type: TypeOpenAck, Sid: frame.Sid, Ok: &ok, Code: status, Msg: err.Error()})
		return
	}
	stream := &streamState{sid: frame.Sid, conn: conn}
	c.streams.Store(frame.Sid, stream)
	ok := true
	if err := c.writeControl(c.conn, &Frame{Type: TypeOpenAck, Sid: frame.Sid, Ok: &ok}); err != nil {
		_ = conn.Close()
		c.streams.Delete(frame.Sid)
		return
	}
	c.wg.Add(1)
	go func() {
		defer c.wg.Done()
		for {
			messageType, data, err := conn.ReadMessage()
			if err != nil {
				if !stream.closed.Load() {
					_ = c.writeControl(c.conn, &Frame{Type: TypeClose, Sid: frame.Sid, Code: websocket.CloseNormalClosure})
				}
				c.streams.Delete(frame.Sid)
				return
			}
			if messageType != websocket.TextMessage && messageType != websocket.BinaryMessage {
				continue
			}
			// 双向流的消息帧不带 FIN：FIN 会让对端关闭本机连接
			frames, err := SplitStream(frame.Sid, data)
			if err != nil {
				continue
			}
			for _, bodyFrame := range frames {
				if err := c.writeBodyFrameBytes(bodyFrame); err != nil {
					return
				}
			}
		}
	}()
}

func (s *streamState) closeLocal(code int) {
	if s.closed.Swap(true) {
		return
	}
	if code == 0 {
		code = websocket.CloseNormalClosure
	}
	_ = s.conn.WriteControl(websocket.CloseMessage, websocket.FormatCloseMessage(code, ""), time.Now().Add(writeTimeout))
	_ = s.conn.Close()
}

func (c *Client) failAllPending() {
	c.requests.Range(func(key, value any) bool {
		state := value.(*requestState)
		state.finish()
		_ = state.pipeR.CloseWithError(errTunnelStopped)
		c.requests.Delete(key)
		return true
	})
	c.streams.Range(func(key, value any) bool {
		value.(*streamState).closeLocal(websocket.CloseAbnormalClosure)
		c.streams.Delete(key)
		return true
	})
}

func (c *Client) closeConn(code int, reason string) {
	c.connMu.RLock()
	conn := c.conn
	c.connMu.RUnlock()
	if conn == nil {
		return
	}
	_ = conn.WriteControl(websocket.CloseMessage, websocket.FormatCloseMessage(code, reason), time.Now().Add(writeTimeout))
	_ = conn.Close()
}

// PushSupported reports whether the server advertised PUSH support in HELLO_ACK.
func (c *Client) PushSupported() bool {
	return c.pushSupported.Load()
}

// SendPush pushes one one-way message to the server. It returns an error when
// the tunnel is offline; callers retry on the next tick instead of buffering.
func (c *Client) SendPush(topic string, seq int64, body []byte) error {
	if !c.PushSupported() {
		return fmt.Errorf("server does not support push")
	}
	if !c.Connected() {
		return fmt.Errorf("tunnel not connected")
	}
	c.connMu.RLock()
	conn := c.conn
	c.connMu.RUnlock()
	if conn == nil {
		return fmt.Errorf("tunnel not connected")
	}
	return c.writeControl(conn, NewPush(topic, seq, string(body)))
}

func (c *Client) writeControl(conn *websocket.Conn, frame *Frame) error {
	if conn == nil {
		return fmt.Errorf("tunnel not connected")
	}
	payload, err := EncodeControl(frame)
	if err != nil {
		return err
	}
	return c.writeText(conn, payload)
}

func (c *Client) writeText(conn *websocket.Conn, payload []byte) error {
	c.writeMu.Lock()
	defer c.writeMu.Unlock()
	_ = conn.SetWriteDeadline(time.Now().Add(writeTimeout))
	return conn.WriteMessage(websocket.TextMessage, payload)
}

func (c *Client) writeBody(sid string, payload []byte) error {
	frames, err := Split(sid, payload)
	if err != nil {
		return err
	}
	for _, frame := range frames {
		if err := c.writeBodyFrameBytes(frame); err != nil {
			return err
		}
	}
	return nil
}

func (c *Client) writeBodyFrame(sid string, payload []byte, fin bool) error {
	frame, err := EncodeData(sid, payload, fin)
	if err != nil {
		return err
	}
	return c.writeBodyFrameBytes(frame)
}

func (c *Client) writeBodyFrameBytes(frame []byte) error {
	c.connMu.RLock()
	conn := c.conn
	c.connMu.RUnlock()
	if conn == nil {
		return fmt.Errorf("tunnel not connected")
	}
	c.writeMu.Lock()
	defer c.writeMu.Unlock()
	_ = conn.SetWriteDeadline(time.Now().Add(writeTimeout))
	return conn.WriteMessage(websocket.BinaryMessage, frame)
}

// NormalizeURL converts http(s)/bare hosts into a ws(s) tunnel URL, appending
// the endpoint path when the URL carries none.
func NormalizeURL(raw string) (string, error) {
	value := strings.TrimSpace(raw)
	if value == "" {
		return "", fmt.Errorf("tunnel server url is empty")
	}
	switch {
	case strings.HasPrefix(value, "http://"):
		value = "ws://" + strings.TrimPrefix(value, "http://")
	case strings.HasPrefix(value, "https://"):
		value = "wss://" + strings.TrimPrefix(value, "https://")
	case !strings.HasPrefix(value, "ws://") && !strings.HasPrefix(value, "wss://"):
		value = "ws://" + value
	}
	parsed, err := url.Parse(value)
	if err != nil {
		return "", fmt.Errorf("invalid tunnel server url %q: %w", raw, err)
	}
	if parsed.Host == "" {
		return "", fmt.Errorf("invalid tunnel server url %q: missing host", raw)
	}
	if parsed.Path == "" || parsed.Path == "/" {
		parsed.Path = EndpointPath
	}
	return parsed.String(), nil
}

// LoopbackAddr rewrites a listen address such as ":2123" or "0.0.0.0:2123"
// into an address that can be dialed from the same machine.
func LoopbackAddr(listen string) string {
	value := strings.TrimSpace(listen)
	if value == "" {
		return "127.0.0.1:2123"
	}
	index := strings.LastIndex(value, ":")
	if index < 0 {
		return "127.0.0.1:" + value
	}
	host := value[:index]
	port := value[index+1:]
	if host == "" || host == "0.0.0.0" || host == "::" || host == "[::]" {
		host = "127.0.0.1"
	}
	return host + ":" + port
}

// BasicAuthHeader is kept for compatibility with older tooling that passed
// credentials as a query parameter; the tunnel itself uses HELLO signing.
func BasicAuthHeader(name, pwd string) string {
	return base64.StdEncoding.EncodeToString([]byte(name + ":" + pwd))
}
