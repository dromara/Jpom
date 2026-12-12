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
	"fmt"
	"os"
	"path/filepath"
	"runtime"
	"strings"
	"testing"
	"time"
)

// legacyScan 是改造前的实现：把区间行全部读进内存（用于等价性对照与反证）。
func legacyScan(path string, head, tail int, first bool, charset string) ([]lineTuple, error) {
	file, err := os.Open(path)
	if err != nil {
		return nil, err
	}
	defer func() { _ = file.Close() }()
	window := calculateSearchRange(head, tail, first)
	if window.start < 1 {
		window.start = 1
	}
	if window.last < 0 {
		window.last = 0
	}
	reader := bufio.NewReaderSize(file, 64*1024)
	lines := make([]lineTuple, 0, 32)
	lineNo := 0
	for {
		raw, readErr := reader.ReadBytes('\n')
		if len(raw) > 0 {
			lineNo++
			raw = bytes.TrimSuffix(raw, []byte("\n"))
			raw = bytes.TrimSuffix(raw, []byte("\r"))
			tuple := lineTuple{no: lineNo, text: decodeLine(raw, charset)}
			switch {
			case window.last > 0:
				lines = append(lines, tuple)
				if len(lines) > window.last {
					lines = lines[1:]
				}
			case lineNo >= window.start && (window.end < 0 || lineNo <= window.end):
				lines = append(lines, tuple)
			case window.end >= 0 && lineNo > window.end:
				return lines, nil
			}
		}
		if readErr != nil {
			return lines, nil
		}
	}
}

// legacyMatch 是改造前的匹配逻辑，用于等价性对照。
func legacyMatch(lines []lineTuple, keyword string, beforeCount, afterCount int, echo func(lineTuple)) int {
	if beforeCount < 0 {
		beforeCount = 0
	}
	if afterCount < 0 {
		afterCount = 0
	}
	matcher := buildMatcher(keyword)
	seen := make(map[int]struct{}, len(lines))
	shown := 0
	emit := func(tuple lineTuple) {
		if _, ok := seen[tuple.no]; ok {
			return
		}
		seen[tuple.no] = struct{}{}
		shown++
		echo(tuple)
	}
	hitIndex := 0
	beforeQueue := make([]lineTuple, 0, beforeCount)
	for _, tuple := range lines {
		if matcher(tuple.text) {
			for _, before := range beforeQueue {
				emit(before)
			}
			emit(tuple)
			hitIndex = tuple.no
		}
		if hitIndex > 0 && tuple.no > hitIndex && tuple.no <= hitIndex+afterCount {
			emit(tuple)
		}
		if beforeCount > 0 {
			beforeQueue = append([]lineTuple{tuple}, beforeQueue...)
			if len(beforeQueue) > beforeCount {
				beforeQueue = beforeQueue[:beforeCount]
			}
		}
	}
	return shown
}

func writeLogFile(t *testing.T, dir string, lines int, width int) string {
	t.Helper()
	path := filepath.Join(dir, "console.log")
	file, err := os.Create(path)
	if err != nil {
		t.Fatalf("create log: %v", err)
	}
	defer func() { _ = file.Close() }()
	builder := strings.Builder{}
	for index := 1; index <= lines; index++ {
		// 每 7 行放一个命中关键字，其余填充
		if index%7 == 0 {
			builder.WriteString(fmt.Sprintf("line %d: 启动成功 ERROR-CODE-%d\n", index, index))
			continue
		}
		text := fmt.Sprintf("line %d: %s\n", index, strings.Repeat("x", width))
		builder.WriteString(text)
		if builder.Len() > 1<<20 {
			if _, err := file.WriteString(builder.String()); err != nil {
				t.Fatalf("write log: %v", err)
			}
			builder.Reset()
		}
	}
	if builder.Len() > 0 {
		if _, err := file.WriteString(builder.String()); err != nil {
			t.Fatalf("write log: %v", err)
		}
	}
	return path
}

// TestScanSearchLinesStreamMatchesLegacy 保证流式实现与改造前（Java 同语义）逐行一致。
func TestScanSearchLinesStreamMatchesLegacy(t *testing.T) {
	dir := t.TempDir()
	path := writeLogFile(t, dir, 600, 30)
	cases := []struct {
		name   string
		head   int
		tail   int
		first  bool
		before int
		after  int
		search string
	}{
		{name: "tail-window", head: 0, tail: 100, first: false, before: 2, after: 3, search: "ERROR-CODE"},
		{name: "head-window", head: 120, tail: 40, first: false, before: 1, after: 1, search: "启动"},
		{name: "from-head", head: 0, tail: 0, first: true, before: 0, after: 2, search: "ERROR-CODE-70"},
		{name: "head-first", head: 200, tail: 10, first: true, before: 3, after: 0, search: "line 5"},
		{name: "empty-keyword", head: 0, tail: 50, first: false, before: 0, after: 0, search: ""},
	}
	for _, item := range cases {
		t.Run(item.name, func(t *testing.T) {
			legacyLines, err := legacyScan(path, item.head, item.tail, item.first, "")
			if err != nil {
				t.Fatalf("legacy scan: %v", err)
			}
			var want []string
			wantShown := legacyMatch(legacyLines, item.search, item.before, item.after, func(tuple lineTuple) {
				want = append(want, tuple.text)
			})
			var got []string
			emitter := newSearchEmitter(item.search, item.before, item.after, func(tuple lineTuple) error {
				got = append(got, tuple.text)
				return nil
			})
			scanned, truncated, err := scanSearchLinesStream(path, calculateSearchRange(item.head, item.tail, item.first), 0, "", emitter.feed)
			if err != nil {
				t.Fatalf("stream scan: %v", err)
			}
			if truncated {
				t.Fatalf("unexpected truncation with default limit")
			}
			if scanned != len(legacyLines) {
				t.Fatalf("scanned=%d want=%d", scanned, len(legacyLines))
			}
			if emitter.shown != wantShown {
				t.Fatalf("shown=%d want=%d", emitter.shown, wantShown)
			}
			if strings.Join(got, "\n") != strings.Join(want, "\n") {
				t.Fatalf("emitted lines differ:\n got=%v\nwant=%v", head(got, 5), head(want, 5))
			}
		})
	}
}

func head(list []string, size int) []string {
	if len(list) < size {
		return list
	}
	return list[:size]
}

// TestScanSearchLinesStreamKeepsMemoryBounded 反证点：改造前「从文件头搜索」会把
// 全部区间行留在内存（实测 500 MB 日志 → 651 MB 堆），改造后堆增长与文件大小无关。
func TestScanSearchLinesStreamKeepsMemoryBounded(t *testing.T) {
	dir := t.TempDir()
	path := writeLogFile(t, dir, 400000, 150) // 约 64 MB
	info, err := os.Stat(path)
	if err != nil {
		t.Fatalf("stat: %v", err)
	}
	runtime.GC()
	var before runtime.MemStats
	runtime.ReadMemStats(&before)

	count := 0
	emitter := newSearchEmitter("never-match-this-keyword", 0, 0, func(lineTuple) error {
		count++
		return nil
	})
	start := time.Now()
	scanned, truncated, err := scanSearchLinesStream(path, calculateSearchRange(0, 0, true), 1000000, "", emitter.feed)
	if err != nil {
		t.Fatalf("scan: %v", err)
	}
	var after runtime.MemStats
	runtime.ReadMemStats(&after)
	if truncated {
		t.Fatalf("unexpected truncation")
	}
	if scanned == 0 {
		t.Fatalf("no lines scanned")
	}
	growth := int64(after.HeapAlloc) - int64(before.HeapAlloc)
	t.Logf("file=%dMB scanned=%d heapGrowth=%dMB cost=%s", info.Size()/(1<<20), scanned, growth/(1<<20), time.Since(start).Truncate(time.Millisecond))
	if growth > 16<<20 {
		t.Fatalf("heap growth %dMB exceeds 16MB: search must not retain the scanned window", growth/(1<<20))
	}
}

// TestScanSearchLinesStreamTruncates 覆盖 max-search-lines 上限。
func TestScanSearchLinesStreamTruncates(t *testing.T) {
	dir := t.TempDir()
	path := writeLogFile(t, dir, 5000, 20)
	emitter := newSearchEmitter("", 0, 0, func(lineTuple) error { return nil })
	scanned, truncated, err := scanSearchLinesStream(path, calculateSearchRange(0, 0, true), 1000, "", emitter.feed)
	if err != nil {
		t.Fatalf("scan: %v", err)
	}
	if !truncated || scanned != 1000 {
		t.Fatalf("scanned=%d truncated=%v want 1000/true", scanned, truncated)
	}
}

// TestTailPollReadsInChunks 反证点：改造前 poll 按「新增字节数」一次性分配
// （实测 300 MB 文件、offset 归零 → 堆 395 MB），改造后按 1 MiB 分块。
func TestTailPollReadsInChunks(t *testing.T) {
	dir := t.TempDir()
	path := writeLogFile(t, dir, 400000, 150) // 约 64 MB
	info, err := os.Stat(path)
	if err != nil {
		t.Fatalf("stat: %v", err)
	}
	watcher := &tailWatcher{
		manager:  &TailManager{initReadLine: 10, watchers: map[string]*tailWatcher{}},
		path:     path,
		sessions: map[string]*Session{},
		recent:   make([]string, 0, 10),
		stop:     make(chan struct{}),
	}
	watcher.offset = 0 // 模拟日志被清空/轮转后的那一次 poll
	runtime.GC()
	var before runtime.MemStats
	runtime.ReadMemStats(&before)
	start := time.Now()
	watcher.poll()
	var after runtime.MemStats
	runtime.ReadMemStats(&after)
	growth := int64(after.HeapAlloc) - int64(before.HeapAlloc)
	t.Logf("file=%dMB offset=%d pending=%d heapGrowth=%dMB cost=%s", info.Size()/(1<<20), watcher.offset, len(watcher.pending), growth/(1<<20), time.Since(start).Truncate(time.Millisecond))
	if watcher.offset != info.Size() {
		t.Fatalf("offset=%d want=%d", watcher.offset, info.Size())
	}
	if len(watcher.pending) != 0 {
		t.Fatalf("pending=%d want 0", len(watcher.pending))
	}
	if growth > 16<<20 {
		t.Fatalf("heap growth %dMB exceeds 16MB: poll must read in chunks", growth/(1<<20))
	}
}
