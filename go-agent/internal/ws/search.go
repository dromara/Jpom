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
	"bufio"
	"bytes"
	"io"
	"os"
	"regexp"
	"strings"
)

// maxSearchLinesDefault 是日志搜索一次扫描的区间行数上限。
//
// 日志文件动辄数 GB，若把区间行全部留在内存再匹配（历史实现），一次搜索就能
// 按文件大小吃满内存（实测 500 MB 日志 → 651 MB 堆）。改为边读边匹配后仍需要
// 一个扫描上限：它同时约束 CPU/IO 时间与输出量，超限时向调用方回报截断。
const maxSearchLinesDefault = 20000

// lineTuple is one numbered log line.
type lineTuple struct {
	no   int
	text string
}

// searchProjectLog performs the console log search
// (AgentWebSocketConsoleHandle#searchLog / FileSearchUtil#searchList): the
// matched lines are sent one by one, then a summary line whose two counts are
// exactly the Java FileSearchUtil values (interval line count, echoed count).
func (m *Manager) searchProjectLog(session *Session, project map[string]any, request map[string]any, charset string) {
	var file string
	if logKey := bodyString(request, "logKey"); strings.TrimSpace(logKey) != "" && m.ProjectRuntime != nil {
		// 项目配置的日志文件：客户端只回传标识，路径由插件端解析
		item, ok := m.ProjectRuntime.ResolveDslLogFile(project, logKey)
		if !ok {
			_ = session.Send(m.translate(session, "i18n.file_not_found.d952"))
			return
		}
		file = item.Path
		if item.Charset != "" {
			charset = item.Charset
		}
	} else {
		libDir, err := m.projectLibDir(project)
		if err != nil {
			_ = session.Send(m.translate(session, "i18n.command_execution_failed_details.77ed"))
			_ = session.Send(err.Error())
			return
		}
		var ok bool
		file, ok = resolveSubFile(libDir, bodyString(request, "logFile"))
		if !ok {
			_ = session.Send(m.translate(session, "i18n.file_not_found.d952"))
			return
		}
	}
	keyword := bodyString(request, "keyword")
	beforeCount := bodyInt(request, "beforeCount")
	afterCount := bodyInt(request, "afterCount")
	head := bodyInt(request, "head")
	tail := bodyInt(request, "tail")
	first := bodyBool(request, "first")
	limit := m.searchLineLimit()
	go func() {
		// 流式按行读取 + 边读边匹配：区间行不再整段驻留内存（Java 只保留区间行，
		// 这里连区间行也不留，逐行匹配后立即回传）。
		emitter := newSearchEmitter(keyword, beforeCount, afterCount, func(tuple lineTuple) error {
			return session.Send(tuple.text)
		})
		scanned, truncated, err := scanSearchLinesStream(file, calculateSearchRange(head, tail, first), limit, charset, emitter.feed)
		if err != nil {
			_ = session.Send(m.translate(session, "i18n.command_execution_failed_details.77ed"))
			_ = session.Send(err.Error())
			return
		}
		// Java: search_result_display(区间行数, 命中显示行数)。
		_ = session.Send(m.translate(session, "i18n.search_result_display.d2c3", scanned, emitter.shown))
		if truncated {
			_ = session.Send(m.translate(session, "i18n.search_truncated_by_limit.7c1d", limit))
		}
	}()
}

// searchLineLimit 返回日志搜索扫描行数上限（配置 jpom.project.log.max-search-lines）。
func (m *Manager) searchLineLimit() int {
	if m.App != nil && m.App.Config != nil && m.App.Config.Jpom.Project.Log.MaxSearchLines > 0 {
		return m.App.Config.Jpom.Project.Log.MaxSearchLines
	}
	return maxSearchLinesDefault
}

// searchEmitter 把「关键词匹配 + 前后文窗口 + 去重」做成逐行状态机，
// 语义与 Java FileSearchUtil#searchList / LimitQueue 一致，但不持有区间行。
type searchEmitter struct {
	matcher     func(string) bool
	beforeCount int
	afterCount  int
	// before 是最近 beforeCount 行的窗口，下标 0 为最近一行（LimitQueue#offerFirst）。
	before  []lineTuple
	lastHit int
	seen    map[int]struct{}
	shown   int
	echo    func(lineTuple) error
}

func newSearchEmitter(keyword string, beforeCount, afterCount int, echo func(lineTuple) error) *searchEmitter {
	if beforeCount < 0 {
		beforeCount = 0
	}
	if afterCount < 0 {
		afterCount = 0
	}
	return &searchEmitter{
		matcher:     buildMatcher(keyword),
		beforeCount: beforeCount,
		afterCount:  afterCount,
		seen:        make(map[int]struct{}),
		echo:        echo,
	}
}

// feed 处理一行（必须按行号升序调用）。
func (e *searchEmitter) feed(tuple lineTuple) error {
	if e.matcher(tuple.text) {
		for index := 0; index < len(e.before); index++ {
			if err := e.emit(e.before[index]); err != nil {
				return err
			}
		}
		if err := e.emit(tuple); err != nil {
			return err
		}
		e.lastHit = tuple.no
	}
	if e.lastHit > 0 && tuple.no > e.lastHit && tuple.no <= e.lastHit+e.afterCount {
		if err := e.emit(tuple); err != nil {
			return err
		}
	}
	if e.beforeCount > 0 {
		e.before = append([]lineTuple{tuple}, e.before...)
		if len(e.before) > e.beforeCount {
			e.before = e.before[:e.beforeCount]
		}
	}
	return nil
}

// emit 回传一行并去重（Java cacheLineNum）。
func (e *searchEmitter) emit(tuple lineTuple) error {
	if _, ok := e.seen[tuple.no]; ok {
		return nil
	}
	e.seen[tuple.no] = struct{}{}
	e.shown++
	return e.echo(tuple)
}

// buildMatcher builds the keyword matcher: empty keyword matches everything,
// otherwise a case insensitive contains OR a regular expression.
func buildMatcher(keyword string) func(string) bool {
	if keyword == "" {
		return func(string) bool { return true }
	}
	lower := strings.ToLower(keyword)
	expression, err := regexp.Compile(keyword)
	if err != nil {
		expression = nil
	}
	return func(line string) bool {
		if strings.Contains(strings.ToLower(line), lower) {
			return true
		}
		if expression != nil {
			return expression.MatchString(line)
		}
		return false
	}
}

// searchRange is the [start, end] line window selected by head/tail/first.
type searchRange struct {
	start int
	end   int
	last  int // last > 0: keep only the last N lines (readLastLine semantics)
}

// calculateSearchRange mirrors FileSearchUtil#calculate:
//
//	head > 0 && first  -> [min(tail, head), head]
//	head > 0 && !first -> [max(head-tail, 1), head]
//	head <= 0 && first -> [tail, +inf)
//	head <= 0 && !first-> last tail lines
func calculateSearchRange(head, tail int, first bool) searchRange {
	if head > 0 {
		if first {
			start := tail
			if start > head {
				start = head
			}
			return searchRange{start: start, end: head}
		}
		start := head - tail
		if start < 1 {
			start = 1
		}
		return searchRange{start: start, end: head}
	}
	if first {
		return searchRange{start: tail, end: -1}
	}
	return searchRange{last: tail}
}

// searchReadObserver 是流式扫描的最小可观测钩子：每读出一段原始字节（一行，含换行符）
// 就回调该段字节数，供测试确定性地断言「是否流式扫描」。
//
// 默认 nil：生产路径只多一次 nil 判断，不产生额外分配，也不改变扫描行为。
var searchReadObserver func(size int)

// scanSearchLinesStream 逐行读取区间并回调，内存只与窗口/上限有关，与文件大小无关。
//
// 返回区间行数（对应 Java CollUtil.size(strings)）与是否因超出 limit 被截断。
// last > 0 时语义为「保留最后 N 行」，因此需要小块环形缓冲，读取结束再回放；
// 其余窗口都是边读边回调，不保留任何行。
func scanSearchLinesStream(path string, window searchRange, limit int, charset string, feed func(lineTuple) error) (int, bool, error) {
	file, err := os.Open(path)
	if err != nil {
		return 0, false, err
	}
	defer func() { _ = file.Close() }()
	if window.start < 1 {
		window.start = 1
	}
	if window.last < 0 {
		window.last = 0
	}
	if limit <= 0 {
		limit = maxSearchLinesDefault
	}
	reader := bufio.NewReaderSize(file, 64*1024)
	var ring []lineTuple
	scanned := 0
	truncated := false
	lineNo := 0
	for {
		raw, readErr := reader.ReadBytes('\n')
		if len(raw) > 0 {
			if searchReadObserver != nil {
				searchReadObserver(len(raw))
			}
			lineNo++
			raw = bytes.TrimSuffix(raw, []byte("\n"))
			raw = bytes.TrimSuffix(raw, []byte("\r"))
			tuple := lineTuple{no: lineNo, text: decodeLine(raw, charset)}
			switch {
			case window.last > 0:
				// readLastLine：环形保留最后 N 行，且不超过扫描上限。
				ring = append(ring, tuple)
				if len(ring) > window.last {
					ring = ring[1:]
				}
				if len(ring) > limit {
					ring = ring[len(ring)-limit:]
					truncated = true
				}
			case lineNo >= window.start && (window.end < 0 || lineNo <= window.end):
				if scanned >= limit {
					truncated = true
					return scanned, truncated, nil
				}
				if err := feed(tuple); err != nil {
					return scanned, truncated, err
				}
				scanned++
			case window.end >= 0 && lineNo > window.end:
				return scanned, truncated, nil
			}
		}
		if readErr != nil {
			if readErr == io.EOF {
				break
			}
			return scanned, truncated, readErr
		}
	}
	for _, tuple := range ring {
		if err := feed(tuple); err != nil {
			return scanned, truncated, err
		}
		scanned++
	}
	return scanned, truncated, nil
}
