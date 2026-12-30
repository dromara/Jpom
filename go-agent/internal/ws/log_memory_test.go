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
	"sync"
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

// legacyWholeFileScan 复刻改造前的搜索读取方式：把整段区间一次性读进内存再逐行处理，
// 并通过同一个 searchReadObserver 上报「一整块」。仅用于反证：流式断言必须判它失败。
func legacyWholeFileScan(t *testing.T, path string) (int, bool, error) {
	t.Helper()
	content, err := os.ReadFile(path)
	if err != nil {
		return 0, false, err
	}
	if len(content) > 0 && searchReadObserver != nil {
		searchReadObserver(len(content))
	}
	lines := bytes.Split(content, []byte("\n"))
	scanned := 0
	for _, raw := range lines {
		if len(raw) == 0 {
			continue
		}
		scanned++
	}
	return scanned, false, nil
}

// TestScanSearchLinesStreamKeepsMemoryBounded 反证点：改造前「从文件头搜索」会把
// 全部区间行留在内存（实测 500 MB 日志 → 651 MB 堆），改造后内存只与窗口/上限有关。
//
// 判定只看 searchReadObserver 记录到的每段字节数（确定、与 GC 无关）；
// HeapAlloc 差值仅 t.Logf 观测，不再作为失败判据。
func TestScanSearchLinesStreamKeepsMemoryBounded(t *testing.T) {
	dir := t.TempDir()
	const lineCount = 400000
	path := writeLogFile(t, dir, lineCount, 150) // 约 55 MB
	info, err := os.Stat(path)
	if err != nil {
		t.Fatalf("stat: %v", err)
	}
	count := 0
	emitter := newSearchEmitter("never-match-this-keyword", 0, 0, func(lineTuple) error {
		count++
		return nil
	})
	runtime.GC()
	var before runtime.MemStats
	runtime.ReadMemStats(&before)
	start := time.Now()
	var scanned int
	var truncated bool
	var scanErr error
	trace := recordReads(t, &searchReadObserver, func() {
		scanned, truncated, scanErr = scanSearchLinesStream(path, calculateSearchRange(0, 0, true), 1000000, "", emitter.feed)
	})
	cost := time.Since(start)
	var after runtime.MemStats
	runtime.ReadMemStats(&after)
	growth := int64(after.HeapAlloc) - int64(before.HeapAlloc)
	if scanErr != nil {
		t.Fatalf("scan: %v", scanErr)
	}
	blocks, total := trace.snapshot()
	// 仅观测，不作为失败判据（含钩子轨迹自身的小分配）
	t.Logf("file=%dMB scanned=%d emitted=%d blocks=%d maxBlock=%d total=%d heapGrowth=%dMB cost=%s",
		info.Size()/(1<<20), scanned, count, len(blocks), maxReadBlock(blocks), total, growth/(1<<20), cost.Truncate(time.Millisecond))
	if problems := chunkReadViolations(blocks, total, info.Size(), searchScanChunkLimit); len(problems) > 0 {
		t.Fatalf("search must scan the file in chunks of <= %d bytes: %v", searchScanChunkLimit, problems)
	}
	// 扫描结果语义不变：整文件、无截断、逐行回调（关键字不命中，故未回放任何行）
	if truncated {
		t.Fatalf("unexpected truncation")
	}
	if scanned != lineCount {
		t.Fatalf("scanned=%d want=%d", scanned, lineCount)
	}
	if count != 0 {
		t.Fatalf("emitted=%d want 0 for a non-matching keyword", count)
	}
}

// TestScanSearchLinesStreamCatchesWholeFileScan 是上一条用例的反证：同一钩子、
// 同一断言函数套到「整段读入内存」的扫描实现上必须判失败，
// 证明流式断言真的能抓住回退（而不是恒真）。
func TestScanSearchLinesStreamCatchesWholeFileScan(t *testing.T) {
	dir := t.TempDir()
	path := writeLogFile(t, dir, 20000, 150) // 约 3 MB
	info, err := os.Stat(path)
	if err != nil {
		t.Fatalf("stat: %v", err)
	}
	var scanned int
	trace := recordReads(t, &searchReadObserver, func() {
		var scanErr error
		scanned, _, scanErr = legacyWholeFileScan(t, path)
		if scanErr != nil {
			t.Fatalf("legacy scan: %v", scanErr)
		}
	})
	blocks, total := trace.snapshot()
	t.Logf("legacy whole-file scan: file=%dMB scanned=%d blocks=%d maxBlock=%d total=%d", info.Size()/(1<<20), scanned, len(blocks), maxReadBlock(blocks), total)
	if len(blocks) != 1 {
		t.Fatalf("legacy scan should report exactly one block, got %d", len(blocks))
	}
	if blocks[0] != int(info.Size()) {
		t.Fatalf("legacy block=%d want file size %d", blocks[0], info.Size())
	}
	if problems := chunkReadViolations(blocks, total, info.Size(), searchScanChunkLimit); len(problems) == 0 {
		t.Fatalf("chunk assertion failed to catch a whole-file scan of %d bytes", blocks[0])
	} else {
		t.Logf("chunk assertion correctly rejects legacy scan: %v", problems)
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

// tailChunkLimit 是分块读取的单块上限，必须与 tailReadChunk 一致。
const tailChunkLimit = 1 << 20

// searchScanChunkLimit 是流式扫描的单块上限：bufio 读缓冲为 64 KiB，
// 夹具单行约 156 字节，1 MiB 留足余量又远小于整读（约 55 MB），足以区分流式与整读。
const searchScanChunkLimit = 1 << 20

// readSizeTrace 记录一次读取过程中每一块的字节数（由分块读取钩子喂养）。
type readSizeTrace struct {
	mu     sync.Mutex
	blocks []int
	total  int
}

func (trace *readSizeTrace) observe(size int) {
	trace.mu.Lock()
	trace.blocks = append(trace.blocks, size)
	trace.total += size
	trace.mu.Unlock()
}

func (trace *readSizeTrace) snapshot() ([]int, int) {
	trace.mu.Lock()
	defer trace.mu.Unlock()
	blocks := make([]int, len(trace.blocks))
	copy(blocks, trace.blocks)
	return blocks, trace.total
}

// recordReads 装上 hook 执行 run，返回记录到的分块轨迹。
// 结束即还原 hook（默认 nil），避免影响同包其它用例。
func recordReads(t *testing.T, hook *func(size int), run func()) *readSizeTrace {
	t.Helper()
	trace := &readSizeTrace{}
	previous := *hook
	*hook = trace.observe
	defer func() { *hook = previous }()
	run()
	return trace
}

// chunkReadViolations 返回分块读取断言的违反项，空切片表示通过：
//  1. 除最后一块外每块 <= limit；
//  2. 总字节 == 文件大小；
//  3. 最大单块 <= limit。
//
// 断言只依赖钩子记录到的每块字节数，与堆分配、GC 时机无关，因此结果确定。
func chunkReadViolations(blocks []int, total int, fileSize int64, limit int) []string {
	problems := make([]string, 0, 4)
	if len(blocks) == 0 {
		problems = append(problems, "no read recorded: nothing was read")
	}
	for index, size := range blocks {
		if index < len(blocks)-1 && size > limit {
			problems = append(problems, fmt.Sprintf("block #%d read %d bytes > %d but is not the last block", index, size, limit))
		}
		if size > limit {
			problems = append(problems, fmt.Sprintf("block #%d read %d bytes: largest single block exceeds %d", index, size, limit))
		}
	}
	if int64(total) != fileSize {
		problems = append(problems, fmt.Sprintf("total read %d bytes != file size %d", total, fileSize))
	}
	return problems
}

// legacyWholeFileRead 复刻改造前的读取方式：按「本次新增字节数」一次性分配缓冲区
// 读完整段新增内容，并通过同一个 tailReadObserver 上报。仅用于反证：
// 分块断言必须能把它判为失败。
func legacyWholeFileRead(t *testing.T, path string) {
	t.Helper()
	file, err := os.Open(path)
	if err != nil {
		t.Fatalf("open: %v", err)
	}
	defer func() { _ = file.Close() }()
	info, err := file.Stat()
	if err != nil {
		t.Fatalf("stat: %v", err)
	}
	buffer := make([]byte, info.Size()) // 一次性分配整个新增区间
	read, err := file.Read(buffer)
	if err != nil && read == 0 {
		t.Fatalf("read: %v", err)
	}
	if read > 0 && tailReadObserver != nil {
		tailReadObserver(read)
	}
}

// TestTailPollReadsInChunks 反证点：改造前 poll 按「新增字节数」一次性分配
// （实测 300 MB 文件、offset 归零 → 堆 395 MB），改造后按 1 MiB 分块。
//
// 判定只看 tailReadObserver 记录到的每块字节数（确定、与 GC 无关）；
// HeapAlloc 差值仅 t.Logf 观测，不再作为失败判据。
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
	trace := recordReads(t, &tailReadObserver, watcher.poll)
	cost := time.Since(start)
	var after runtime.MemStats
	runtime.ReadMemStats(&after)
	growth := int64(after.HeapAlloc) - int64(before.HeapAlloc)
	blocks, total := trace.snapshot()
	// 仅观测，不作为失败判据（含钩子轨迹自身的小分配）
	t.Logf("file=%dMB offset=%d pending=%d blocks=%d maxBlock=%d total=%d heapGrowth=%dMB cost=%s",
		info.Size()/(1<<20), watcher.offset, len(watcher.pending), len(blocks), maxReadBlock(blocks), total, growth/(1<<20), cost.Truncate(time.Millisecond))
	if problems := chunkReadViolations(blocks, total, info.Size(), tailChunkLimit); len(problems) > 0 {
		t.Fatalf("poll must read in chunks of <= %d bytes: %v", tailChunkLimit, problems)
	}
	if watcher.offset != info.Size() {
		t.Fatalf("offset=%d want=%d", watcher.offset, info.Size())
	}
	if len(watcher.pending) != 0 {
		t.Fatalf("pending=%d want 0", len(watcher.pending))
	}
}

func maxReadBlock(blocks []int) int {
	largest := 0
	for _, size := range blocks {
		if size > largest {
			largest = size
		}
	}
	return largest
}

// TestTailPollReadsInChunksCatchesWholeFileRead 是上一条用例的反证：同一钩子、
// 同一断言函数套到「一次性读整段新增内容」的实现上必须判失败，
// 证明分块断言真的能抓住回退（而不是恒真）。
func TestTailPollReadsInChunksCatchesWholeFileRead(t *testing.T) {
	dir := t.TempDir()
	// 文件需大于 1 MiB，才能体现「一次性读取」的单块超过上限
	path := writeLogFile(t, dir, 20000, 150) // 约 3 MB
	info, err := os.Stat(path)
	if err != nil {
		t.Fatalf("stat: %v", err)
	}
	trace := recordReads(t, &tailReadObserver, func() { legacyWholeFileRead(t, path) })
	blocks, total := trace.snapshot()
	t.Logf("legacy whole-file read: file=%dMB blocks=%d maxBlock=%d total=%d", info.Size()/(1<<20), len(blocks), maxReadBlock(blocks), total)
	if len(blocks) != 1 {
		t.Fatalf("legacy read should report exactly one block, got %d", len(blocks))
	}
	if blocks[0] != int(info.Size()) {
		t.Fatalf("legacy block=%d want file size %d", blocks[0], info.Size())
	}
	// 总字节一致，唯一违反项必须是「单块超过 1 MiB」
	if problems := chunkReadViolations(blocks, total, info.Size(), tailChunkLimit); len(problems) == 0 {
		t.Fatalf("chunk assertion failed to catch a whole-file read of %d bytes", blocks[0])
	} else {
		t.Logf("chunk assertion correctly rejects legacy read: %v", problems)
	}
}
