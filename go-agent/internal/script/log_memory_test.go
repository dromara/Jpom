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
	"fmt"
	"os"
	"path/filepath"
	"runtime"
	"runtime/debug"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"github.com/dromara/Jpom/go-agent/internal/textfile"
)

// TestReadLogFileMemoryIsBounded 是 AC-9 的峰值断言：脚本执行日志的
// 「查看」（ReadLogFile）与「控制台附加回放」（StreamLines）都只按行流式读取，
// 64 MiB 日志下峰值必须远小于文件体积；改回 os.ReadFile + strings.Split 时本用例必失败。
func TestReadLogFileMemoryIsBounded(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "exec.log")
	line := "2026-12-12 09:22:31 INFO  c.e.Server - request handled path=/api/v1/query cost=12ms\n"
	file, err := os.Create(path)
	if err != nil {
		t.Fatalf("create: %v", err)
	}
	block := strings.Repeat(line, 2000)
	written := int64(0)
	for written < 64<<20 {
		n, writeErr := file.WriteString(block)
		if writeErr != nil {
			t.Fatalf("write: %v", writeErr)
		}
		written += int64(n)
	}
	_ = file.Close()

	const limit = int64(32 << 20)

	measureOnce := func(fn func()) (int64, int64) {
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

	// minOf3：单次峰值受 GC 时机影响（独立复核实测偶发 ~40 MB），取 3 次最小值；
	// 整读实现每次都 ≥ 文件体积，因此最小值仍能可靠区分有界/整读。
	minOf3 := func(fn func()) int64 {
		best := int64(^uint64(0) >> 1)
		for i := 0; i < 3; i++ {
			peak, _ := measureOnce(fn)
			if peak < best {
				best = peak
			}
		}
		return best
	}

	// 自校准参照：同一文件按整读实现的峰值
	reference := minOf3(func() {
		content, readErr := os.ReadFile(path)
		if readErr != nil {
			t.Fatalf("reference read: %v", readErr)
		}
		if len(content) == 0 {
			t.Fatalf("reference read empty")
		}
	})
	t.Logf("参照（整读）峰值 heap +%.2fMB（文件 %.1fMB）", float64(reference)/1024/1024, float64(written)/1024/1024)

	peakOf := func(name string, fn func()) {
		delta := minOf3(fn)
		if delta > limit {
			t.Fatalf("%s 峰值 heap +%.1fMB 超过上限 %.1fMB（文件 %.1fMB）", name, float64(delta)/1024/1024, float64(limit)/1024/1024, float64(written)/1024/1024)
		}
		if delta*3 > reference {
			t.Fatalf("%s 峰值 +%.1fMB 未明显小于整读参照 +%.1fMB（应 < 1/3）", name, float64(delta)/1024/1024, float64(reference)/1024/1024)
		}
		t.Logf("%s 峰值 heap +%.2fMB（整读参照 +%.1fMB，文件 %.1fMB）", name, float64(delta)/1024/1024, float64(reference)/1024/1024, float64(written)/1024/1024)
	}

	peakOf("ReadLogFile", func() {
		total, lines, readErr := ReadLogFile(path, 1)
		if readErr != nil {
			t.Fatalf("ReadLogFile: %v", readErr)
		}
		if len(lines) != 1000 {
			t.Fatalf("应保留最后 1000 行，got %d", len(lines))
		}
		if total <= 1000 {
			t.Fatalf("总行数异常: %d", total)
		}
	})

	peakOf("StreamLines(console replay)", func() {
		count := 0
		if streamErr := streamForTest(path, func(string) error {
			count++
			return nil
		}); streamErr != nil {
			t.Fatalf("StreamLines: %v", streamErr)
		}
		if count <= 1000 {
			t.Fatalf("回放行数异常: %d", count)
		}
	})
}

// streamForTest 直接复用生产路径的逐行回放实现（不额外造一套逻辑）。
func streamForTest(path string, fn func(string) error) error {
	return textfile.StreamLines(path, "", fn)
}

// TestReadLogFileEquivalentToWholeRead 保证有界实现与「整读后截取」逐行一致。
func TestReadLogFileEquivalentToWholeRead(t *testing.T) {
	dir := t.TempDir()
	path := filepath.Join(dir, "exec.log")
	lines := make([]string, 0, 2500)
	for i := 0; i < 2500; i++ {
		lines = append(lines, fmt.Sprintf("out-%04d", i))
	}
	if err := os.WriteFile(path, []byte(strings.Join(lines, "\n")+"\n"), 0o644); err != nil {
		t.Fatalf("write: %v", err)
	}
	for _, fromLine := range []int{-1, 0, 1, 2, 2499, 2500, 2501} {
		wantTotal, wantLines := referenceReadLogFile(t, path, fromLine)
		gotTotal, gotLines, err := ReadLogFile(path, fromLine)
		if err != nil {
			t.Fatalf("ReadLogFile(%d): %v", fromLine, err)
		}
		if gotTotal != wantTotal {
			t.Fatalf("ReadLogFile(%d) total=%d want %d", fromLine, gotTotal, wantTotal)
		}
		if strings.Join(gotLines, "|") != strings.Join(wantLines, "|") {
			t.Fatalf("ReadLogFile(%d) 行内容不一致", fromLine)
		}
	}
}

// referenceReadLogFile 是本次修复前的实现（整读 + 截取），仅用于等价断言。
func referenceReadLogFile(t *testing.T, path string, fromLine int) (int, []string) {
	t.Helper()
	content, err := os.ReadFile(path)
	if err != nil {
		t.Fatalf("read: %v", err)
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
	kept := all[start:]
	if len(kept) > 1000 {
		kept = kept[len(kept)-1000:]
	}
	return total, kept
}
