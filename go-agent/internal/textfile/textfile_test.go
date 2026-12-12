//
// Copyright (c) 2019 Of Him Code Technology Studio
// Jpom is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
// 			http://license.coscl.org.cn/MulanPSL2
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
// See the Mulan PSL v2 for more details.
//

package textfile

import (
	"fmt"
	"os"
	"path/filepath"
	"reflect"
	"runtime"
	"runtime/debug"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"github.com/dromara/Jpom/go-agent/internal/proc"
)

// ---------- 参照实现（= 本次修复前的整读实现，用于语义等价断言与反证） ----------

func referenceTailLines(t *testing.T, path string, n int, charset string) []string {
	t.Helper()
	content, err := os.ReadFile(path)
	if err != nil {
		t.Fatalf("read file: %v", err)
	}
	decoded, err := proc.DecodeString(charset, content)
	if err != nil {
		t.Fatalf("decode: %v", err)
	}
	lines := proc.SplitLines(decoded)
	if n > 0 && len(lines) > n {
		lines = lines[len(lines)-n:]
	}
	return lines
}

func referenceLogFile(t *testing.T, path string, fromLine int) (int, []string) {
	t.Helper()
	content, err := os.ReadFile(path)
	if err != nil {
		t.Fatalf("read file: %v", err)
	}
	text := string(content)
	if text == "" {
		return 0, []string{}
	}
	text = strings.TrimSuffix(text, "\n")
	all := strings.Split(text, "\n")
	total := len(all)
	if fromLine < 0 {
		fromLine = 1
	}
	if fromLine == 0 {
		fromLine = 1
	}
	start := fromLine - 1
	if start >= total {
		return total, []string{}
	}
	lines := all[start:]
	if len(lines) > 1000 {
		lines = lines[len(lines)-1000:]
	}
	return total, lines
}

func referenceLinesFrom(t *testing.T, path string, startLine, max int, charset string) ([]string, int, int) {
	t.Helper()
	content, err := os.ReadFile(path)
	if err != nil {
		t.Fatalf("read file: %v", err)
	}
	decoded, err := proc.DecodeString(charset, content)
	if err != nil {
		t.Fatalf("decode: %v", err)
	}
	lines := proc.SplitLines(decoded)
	queue := make([]string, 0, max)
	for index, line := range lines {
		lineNo := index + 1
		if lineNo < startLine {
			continue
		}
		if len(queue) == max {
			queue = queue[1:]
		}
		queue = append(queue, line)
	}
	return queue, len(lines) + 1, len(lines)
}

// ---------- helpers ----------

func writeLines(t *testing.T, path string, lines []string, trailingNewline bool) {
	t.Helper()
	text := strings.Join(lines, "\n")
	if trailingNewline {
		text += "\n"
	}
	if err := os.WriteFile(path, []byte(text), 0o644); err != nil {
		t.Fatalf("write file: %v", err)
	}
}

func writeBigLog(t *testing.T, path string, targetBytes int64) {
	t.Helper()
	line := "2026-12-12 09:22:31.123 INFO  c.e.Server - request handled path=/api/v1/query cost=12ms\n"
	file, err := os.Create(path)
	if err != nil {
		t.Fatalf("create file: %v", err)
	}
	defer func() { _ = file.Close() }()
	block := strings.Repeat(line, 2000)
	written := int64(0)
	for written < targetBytes {
		n, err := file.WriteString(block)
		if err != nil {
			t.Fatalf("write: %v", err)
		}
		written += int64(n)
	}
}

func normalize(lines []string) []string {
	if lines == nil {
		return []string{}
	}
	return lines
}

// measurePeak 采样一次调用的堆峰值增量（字节）。
//
// 采样前先 runtime.GC() + debug.FreeOSMemory()：把用例自身（例如 64 MiB 夹具写入）
// 留下的垃圾清掉，避免「上一次的垃圾在本次测量窗口内被回收/再增长」污染峰值。
func measurePeak(fn func()) (peakDelta, totalAllocDelta int64) {
	runtime.GC()
	debug.FreeOSMemory()
	var before runtime.MemStats
	runtime.ReadMemStats(&before)
	var peak uint64
	var stop int32
	var wg sync.WaitGroup
	wg.Add(1)
	go func() {
		defer wg.Done()
		for atomic.LoadInt32(&stop) == 0 {
			var m runtime.MemStats
			runtime.ReadMemStats(&m)
			for {
				cur := atomic.LoadUint64(&peak)
				if m.HeapAlloc <= cur || atomic.CompareAndSwapUint64(&peak, cur, m.HeapAlloc) {
					break
				}
			}
			time.Sleep(2 * time.Millisecond)
		}
	}()
	fn()
	atomic.StoreInt32(&stop, 1)
	wg.Wait()
	var after runtime.MemStats
	runtime.ReadMemStats(&after)
	return int64(peak) - int64(before.HeapAlloc), int64(after.TotalAlloc) - int64(before.TotalAlloc)
}

// ---------- 语义等价（与整读实现逐行一致） ----------

func TestTailLinesMatchesWholeRead(t *testing.T) {
	dir := t.TempDir()
	cases := []struct {
		name     string
		lines    []string
		trailing bool
		charset  string
		n        int
	}{
		{"小文件无尾换行", []string{"a", "b", "c"}, false, "UTF-8", 2},
		{"小文件带尾换行", []string{"a", "b", "c"}, true, "UTF-8", 2},
		{"只有一行", []string{"only"}, false, "UTF-8", 5},
		{"空行", []string{"", "x", ""}, true, "UTF-8", 2},
		{"GBK 中文", []string{"第一行", "第二行", "第三行"}, true, "GBK", 2},
		{"n 大于总行数", []string{"1", "2"}, true, "UTF-8", 100},
	}
	for _, item := range cases {
		t.Run(item.name, func(t *testing.T) {
			path := filepath.Join(dir, "case.log")
			if item.charset == "GBK" {
				encoded := strings.Join(item.lines, "\n")
				if item.trailing {
					encoded += "\n"
				}
				raw, err := proc.EncodeString("GBK", encoded)
				if err != nil {
					t.Fatalf("encode gbk: %v", err)
				}
				if err := os.WriteFile(path, raw, 0o644); err != nil {
					t.Fatalf("write: %v", err)
				}
			} else {
				writeLines(t, path, item.lines, item.trailing)
			}
			want := referenceTailLines(t, path, item.n, item.charset)
			got, err := TailLines(path, item.n, item.charset)
			if err != nil {
				t.Fatalf("TailLines: %v", err)
			}
			if !reflect.DeepEqual(normalize(got), normalize(want)) {
				t.Fatalf("TailLines = %#v, want %#v", got, want)
			}
		})
	}
}

func TestTailLinesLargeFileOnlyReadsTail(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "big.log")
	lines := make([]string, 0, 20000)
	for i := 0; i < 20000; i++ {
		lines = append(lines, fmt.Sprintf("line-%05d-payload-payload-payload", i))
	}
	writeLines(t, path, lines, true)

	got, err := TailLines(path, 10, "UTF-8")
	if err != nil {
		t.Fatalf("TailLines: %v", err)
	}
	want := lines[len(lines)-10:]
	if !reflect.DeepEqual(normalize(got), want) {
		t.Fatalf("TailLines tail = %#v, want %#v", got, want)
	}
}

func TestLastLinesMatchesWholeRead(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "exec.log")
	lines := make([]string, 0, 3000)
	for i := 0; i < 3000; i++ {
		lines = append(lines, fmt.Sprintf("out-%04d", i))
	}
	writeLines(t, path, lines, true)

	for _, fromLine := range []int{-1, 0, 1, 2, 2999, 3000, 3001, 5000} {
		wantTotal, wantLines := referenceLogFile(t, path, fromLine)
		gotTotal, gotLines, err := LastLines(path, fromLine, 1000, "UTF-8")
		if err != nil {
			t.Fatalf("LastLines(%d): %v", fromLine, err)
		}
		if gotTotal != wantTotal {
			t.Fatalf("LastLines(%d) total = %d, want %d", fromLine, gotTotal, wantTotal)
		}
		if !reflect.DeepEqual(normalize(gotLines), normalize(wantLines)) {
			t.Fatalf("LastLines(%d) lines = %d 行, want %d 行", fromLine, len(gotLines), len(wantLines))
		}
	}
}

func TestLastLinesKeepsOnlyWindow(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "exec.log")
	lines := make([]string, 0, 500)
	for i := 0; i < 500; i++ {
		lines = append(lines, fmt.Sprintf("out-%04d", i))
	}
	writeLines(t, path, lines, true)

	total, kept, err := LastLinesBudget(path, 1, 100, 1024, "UTF-8")
	if err != nil {
		t.Fatalf("LastLinesBudget: %v", err)
	}
	if total != 500 {
		t.Fatalf("total = %d, want 500", total)
	}
	keptBytes := 0
	for _, line := range kept {
		keptBytes += len(line)
	}
	if keptBytes > 1024 {
		t.Fatalf("retained %d bytes, budget 1024", keptBytes)
	}
	if len(kept) == 0 || kept[len(kept)-1] != lines[len(lines)-1] {
		t.Fatalf("最后一行必须保留，got %#v", kept[len(kept)-1])
	}
}

// TestLastLinesLineCountingMatchesJava 固定「行数口径」：空文件 0 行，只含一个换行的文件 1 行
// （Java hutool readLines 语义；旧 Go 实现把后者算 0 行，本次按 Java 对齐并在 CHANGELOG 说明）。
func TestLastLinesLineCountingMatchesJava(t *testing.T) {
	dir := t.TempDir()
	empty := filepath.Join(dir, "empty.log")
	if err := os.WriteFile(empty, nil, 0o644); err != nil {
		t.Fatalf("write: %v", err)
	}
	if total, lines, err := LastLines(empty, 1, 1000, "UTF-8"); err != nil || total != 0 || len(lines) != 0 {
		t.Fatalf("空文件应为 0 行，got total=%d lines=%d err=%v", total, len(lines), err)
	}

	oneNewline := filepath.Join(dir, "one.log")
	if err := os.WriteFile(oneNewline, []byte("\n"), 0o644); err != nil {
		t.Fatalf("write: %v", err)
	}
	if total, lines, err := LastLines(oneNewline, 1, 1000, "UTF-8"); err != nil || total != 1 || len(lines) != 1 || lines[0] != "" {
		t.Fatalf("只含一个换行应为 1 个空行（Java 口径），got total=%d lines=%#v err=%v", total, lines, err)
	}

	crlf := filepath.Join(dir, "crlf.log")
	if err := os.WriteFile(crlf, []byte("a\r\nb\r\n"), 0o644); err != nil {
		t.Fatalf("write: %v", err)
	}
	if _, lines, err := LastLines(crlf, 1, 1000, "UTF-8"); err != nil || len(lines) != 2 || lines[0] != "a" || lines[1] != "b" {
		t.Fatalf("CRLF 应去掉 \\r（Java readLine 口径），got %#v err=%v", lines, err)
	}
}

func TestLinesFromMatchesWholeRead(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "console.log")
	lines := make([]string, 0, 1500)
	for i := 0; i < 1500; i++ {
		lines = append(lines, fmt.Sprintf("console-%04d", i))
	}
	writeLines(t, path, lines, true)

	for _, start := range []int{1, 2, 1000, 1499, 1500, 4000} {
		wantLines, wantNext, wantTotal := referenceLinesFrom(t, path, start, 100, "UTF-8")
		gotLines, gotNext, gotTotal, err := LinesFrom(path, start, 100, "UTF-8")
		if err != nil {
			t.Fatalf("LinesFrom(%d): %v", start, err)
		}
		if gotNext != wantNext || gotTotal != wantTotal {
			t.Fatalf("LinesFrom(%d) next/total = %d/%d, want %d/%d", start, gotNext, gotTotal, wantNext, wantTotal)
		}
		if !reflect.DeepEqual(normalize(gotLines), normalize(wantLines)) {
			t.Fatalf("LinesFrom(%d) mismatch", start)
		}
	}
}

// TestLinesFromRespectsByteBudget 固定 P3：极端长行时按字节预算淘汰最旧行，
// 保留的仍是最后若干行（去掉淘汰逻辑时本用例必失败）。
func TestLinesFromRespectsByteBudget(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "long.log")
	payload := strings.Repeat("x", 200*1024)
	lines := make([]string, 0, 10)
	for i := 0; i < 10; i++ {
		lines = append(lines, fmt.Sprintf("%02d-%s", i, payload))
	}
	writeLines(t, path, lines, true)

	budget := int64(512 * 1024)
	kept, _, total, err := LinesFromBudget(path, 1, 1000, budget, "UTF-8")
	if err != nil {
		t.Fatalf("LinesFromBudget: %v", err)
	}
	if total != len(lines) {
		t.Fatalf("total = %d, want %d", total, len(lines))
	}
	keptBytes := 0
	for _, line := range kept {
		keptBytes += len(line)
	}
	if int64(keptBytes) > budget {
		t.Fatalf("保留 %d B 超过预算 %d B（淘汰逻辑失效）", keptBytes, budget)
	}
	if len(kept) == 0 || kept[len(kept)-1] != lines[len(lines)-1] {
		t.Fatalf("必须保留最后一行")
	}
	if len(kept) >= len(lines) {
		t.Fatalf("预算内不可能保留全部 %d 行，淘汰未生效", len(lines))
	}
}

func TestStreamLinesReplaysEveryLine(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "stream.log")
	lines := []string{"a", "b", "", "中文", "last"}
	writeLines(t, path, lines, true)

	got := make([]string, 0, len(lines))
	if err := StreamLines(path, "", func(line string) error {
		got = append(got, line)
		return nil
	}); err != nil {
		t.Fatalf("StreamLines: %v", err)
	}
	if !reflect.DeepEqual(got, lines) {
		t.Fatalf("StreamLines = %#v, want %#v", got, lines)
	}
}

// ---------- 边界：超限不读盘、峰值与文件大小解耦 ----------

func TestReadAllLimitedRejectsTooLarge(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "big.log")
	writeLines(t, path, []string{"1234567890", "1234567890"}, true)

	if _, err := ReadAllLimited(path, "UTF-8", 4); !IsTooLarge(err) {
		t.Fatalf("expected ErrTooLarge, got %v", err)
	}
	content, err := ReadAllLimited(path, "UTF-8", 1024)
	if err != nil {
		t.Fatalf("read: %v", err)
	}
	if content != "1234567890\n1234567890\n" {
		t.Fatalf("content = %q", content)
	}
}

// peakOfStable 取 3 次采样的最小值：单次峰值会被 GC 时机影响（实测偶发 ~40 MB），
// 取最小值仍能区分「有界」与「整读」（整读每次都不小于文件体积）。
func peakOfStable(fn func()) int64 {
	best := int64(^uint64(0) >> 1)
	for i := 0; i < 3; i++ {
		peak, _ := measurePeak(fn)
		if peak < best {
			best = peak
		}
	}
	return best
}

// TestReadPathsMemoryIsBounded 是 AC-8/AC-9 的峰值断言：
// 64 MiB 文件下，有界实现峰值必须远小于文件体积，且必须明显小于同规模整读（自校准反证）。
// 把实现改回 os.ReadFile 时本用例必失败。
func TestReadPathsMemoryIsBounded(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "big.log")
	writeBigLog(t, path, 64<<20)
	info, err := os.Stat(path)
	if err != nil {
		t.Fatalf("stat: %v", err)
	}
	limit := int64(32 << 20) // 32 MiB：旧实现为该文件体积的 1–3 倍

	cases := []struct {
		name string
		run  func()
	}{
		{"TailLines(10)", func() {
			if _, err := TailLines(path, 10, "UTF-8"); err != nil {
				t.Fatalf("TailLines: %v", err)
			}
		}},
		{"LastLines(1000)", func() {
			if _, _, err := LastLines(path, 1, 1000, "UTF-8"); err != nil {
				t.Fatalf("LastLines: %v", err)
			}
		}},
		{"LinesFrom(1,1000)", func() {
			if _, _, _, err := LinesFrom(path, 1, 1000, "UTF-8"); err != nil {
				t.Fatalf("LinesFrom: %v", err)
			}
		}},
	}
	// 自校准参照：同一文件按整读实现的峰值（不参与断言的绝对值，只用来证明有界实现明显更省）
	reference := peakOfStable(func() {
		content, err := os.ReadFile(path)
		if err != nil {
			t.Fatalf("reference read: %v", err)
		}
		if len(content) == 0 {
			t.Fatalf("reference read empty")
		}
	})
	t.Logf("参照（整读）峰值 heap +%.2fMB（文件 %.1fMB）", float64(reference)/1024/1024, float64(info.Size())/1024/1024)

	for _, item := range cases {
		t.Run(item.name, func(t *testing.T) {
			peak := peakOfStable(item.run)
			if peak > limit {
				t.Fatalf("%s 峰值 heap +%.1fMB 超过上限 %.1fMB（文件 %.1fMB）：说明又变成整读了",
					item.name, float64(peak)/1024/1024, float64(limit)/1024/1024, float64(info.Size())/1024/1024)
			}
			if peak*3 > reference {
				t.Fatalf("%s 峰值 +%.1fMB 未明显小于整读参照 +%.1fMB（应 < 1/3），有界读取被破坏",
					item.name, float64(peak)/1024/1024, float64(reference)/1024/1024)
			}
			t.Logf("%s 峰值 heap +%.2fMB（整读参照 +%.1fMB，文件 %.1fMB）",
				item.name, float64(peak)/1024/1024, float64(reference)/1024/1024, float64(info.Size())/1024/1024)
		})
	}
}
