//
// Copyright (c) 2019 Of Him Code Technology Studio
// Jpom is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
// 			http://license.coscl.org.cn/MulanPSL2
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
// See the Mulan PSL v2 for more details.
//

// Package textfile 是插件端读取「用户文本文件」（项目日志、脚本执行日志）的唯一收口点。
//
// 为什么需要单独一层：历史实现用 os.ReadFile + string + strings.Split 把整份文件物化，
// 一次「查看日志」的峰值内存就按文件体积的 2–6 倍增长（实测 512 MB 日志 → 进程 RSS 3.13 GB）。
// Java 插件端有 -Xmx600m 兜底，只会抛 OutOfMemoryError；Go 运行时没有堆上限，
// 大分配直接从内核拿内存，会把整台机器拖死。因此这里所有入口都必须自带边界：
//   - 整读必须带字节上限（ReadAllLimited，超限不读盘）；
//   - 只取尾部若干行必须倒读窗口（TailLines）；
//   - 只要最后 N 行必须流式扫描 + 环形缓冲（LastLines / LinesFrom）；
//   - 需要回放全部行时逐行回调（StreamLines）。
//
// 单行也带上限，避免「无换行的畸形日志」把单行撑爆。
package textfile

import (
	"bufio"
	"errors"
	"fmt"
	"io"
	"os"
	"strings"

	"github.com/dromara/Jpom/go-agent/internal/proc"
)

const (
	// DefaultMaxViewBytes 是在线查看一个文本文件的默认上限（10 MiB）。
	// 超过上限不再整读，直接提示下载查看：文本编辑器再大也放不下。
	DefaultMaxViewBytes int64 = 10 << 20
	// maxTailWindow 是 TailLines 倒读窗口的绝对上限。
	maxTailWindow int64 = 8 << 20
	// tailWindowStart 是 TailLines 倒读的初始窗口。
	tailWindowStart int64 = 256 << 10
	// maxLineBytes 是单行读取上限，超出部分截断（只影响畸形/二进制日志）。
	maxLineBytes = 1 << 20
	// DefaultMaxRetainedBytes 是「最后 N 行」结果集的内存预算（默认 8 MiB）。
	DefaultMaxRetainedBytes int64 = 8 << 20
)

// ErrTooLarge 表示文件超过允许整读的上限（调用方应提示用户下载查看）。
var ErrTooLarge = errors.New("text file is too large to read")

// TooLargeError 带上文件体积与上限，便于日志与提示文案定位。
type TooLargeError struct {
	Path string
	Size int64
	Max  int64
}

// Error implements error.
func (e *TooLargeError) Error() string {
	return fmt.Sprintf("%s: size %d exceeds limit %d (%s)", ErrTooLarge, e.Size, e.Max, e.Path)
}

// Unwrap allows errors.Is(err, ErrTooLarge).
func (e *TooLargeError) Unwrap() error { return ErrTooLarge }

// IsTooLarge 判断错误是否为「文件超过整读上限」。
func IsTooLarge(err error) bool { return errors.Is(err, ErrTooLarge) }

// ReadAllLimited 按字符集读取整个文本文件，超过 maxBytes 时返回 TooLargeError。
//
// 先 stat 判定再读，且读取过程也用 LimitReader 兜底（防止判定与读取之间文件被写大）。
func ReadAllLimited(path, charset string, maxBytes int64) (string, error) {
	if maxBytes <= 0 {
		maxBytes = DefaultMaxViewBytes
	}
	info, err := os.Stat(path)
	if err != nil {
		return "", err
	}
	if info.IsDir() {
		return "", fmt.Errorf("%s is a directory", path)
	}
	if info.Size() > maxBytes {
		return "", &TooLargeError{Path: path, Size: info.Size(), Max: maxBytes}
	}
	file, err := os.Open(path)
	if err != nil {
		return "", err
	}
	defer func() { _ = file.Close() }()
	// 多读一个字节：文件在 stat 之后被写大时同样判超限
	data, err := io.ReadAll(io.LimitReader(file, maxBytes+1))
	if err != nil {
		return "", err
	}
	if int64(len(data)) > maxBytes {
		return "", &TooLargeError{Path: path, Size: int64(len(data)), Max: maxBytes}
	}
	return decode(data, charset)
}

// TailLines 返回文件最后 n 行（按字符集解码）。
//
// 从文件尾部按窗口倒读，窗口从 256 KiB 起逐级翻倍（上限 8 MiB），
// 因此峰值内存与文件大小无关；窗口不足时返回能读到的行（不会退回整读）。
func TailLines(path string, n int, charset string) ([]string, error) {
	if n <= 0 {
		return nil, nil
	}
	file, err := os.Open(path)
	if err != nil {
		return nil, err
	}
	defer func() { _ = file.Close() }()
	info, err := file.Stat()
	if err != nil {
		return nil, err
	}
	size := info.Size()
	window := tailWindowStart
	for {
		start := size - window
		if start < 0 {
			start = 0
		}
		buffer := make([]byte, size-start)
		read, readErr := file.ReadAt(buffer, start)
		if readErr != nil && readErr != io.EOF {
			return nil, readErr
		}
		text, err := decode(buffer[:read], charset)
		if err != nil {
			return nil, err
		}
		lines := proc.SplitLines(text)
		if start > 0 && len(lines) > 0 {
			// 窗口首行可能被截断，丢弃
			lines = lines[1:]
		}
		if len(lines) >= n || start == 0 || window >= maxTailWindow {
			if len(lines) > n {
				lines = lines[len(lines)-n:]
			}
			return lines, nil
		}
		window *= 2
	}
}

// LastLines 等价于 Java FileUtils.readLogFile 的取值语义：
// 从头逐行扫描（total 为文件总行数），返回 fromLine（1 基）之后的最后 maxLines 行。
//
// 与「先整读再截取」逐行等价，但内存只与 maxLines 和字节预算有关。
func LastLines(path string, fromLine, maxLines int, charset string) (int, []string, error) {
	return LastLinesBudget(path, fromLine, maxLines, DefaultMaxRetainedBytes, charset)
}

// LastLinesBudget 是 LastLines 的可指定字节预算版本。
func LastLinesBudget(path string, fromLine, maxLines int, maxRetainedBytes int64, charset string) (int, []string, error) {
	if fromLine < 1 {
		fromLine = 1
	}
	if maxLines <= 0 {
		maxLines = 1000
	}
	if maxRetainedBytes <= 0 {
		maxRetainedBytes = DefaultMaxRetainedBytes
	}
	total := 0
	kept := make([]string, 0, minInt(maxLines, 1024))
	keptBytes := int64(0)
	err := scanLines(path, maxLineBytes, charset, func(line string) error {
		total++
		if total < fromLine {
			return nil
		}
		kept = append(kept, line)
		keptBytes += int64(len(line))
		for len(kept) > maxLines || (keptBytes > maxRetainedBytes && len(kept) > 1) {
			keptBytes -= int64(len(kept[0]))
			kept = kept[1:]
		}
		return nil
	})
	if err != nil {
		return 0, nil, err
	}
	return total, kept, nil
}

// LinesFrom 等价于原「从第 startLine 行开始读取、最多保留 max 行」的语义：
// 返回最后 max 行、下次起始行号（total+1）与总行数；内存与文件大小无关。
func LinesFrom(path string, startLine, max int, charset string) ([]string, int, int, error) {
	return LinesFromBudget(path, startLine, max, DefaultMaxRetainedBytes, charset)
}

// LinesFromBudget 是 LinesFrom 的可指定字节预算版本（默认 8 MiB）。
func LinesFromBudget(path string, startLine, max int, maxRetainedBytes int64, charset string) ([]string, int, int, error) {
	if startLine < 1 {
		startLine = 1
	}
	if max <= 0 {
		max = 1000
	}
	if maxRetainedBytes <= 0 {
		maxRetainedBytes = DefaultMaxRetainedBytes
	}
	queue := make([]string, 0, minInt(max, 1024))
	keptBytes := int64(0)
	total := 0
	err := scanLines(path, maxLineBytes, charset, func(line string) error {
		total++
		if total < startLine {
			return nil
		}
		if len(queue) == max {
			keptBytes -= int64(len(queue[0]))
			queue = queue[1:]
		}
		queue = append(queue, line)
		keptBytes += int64(len(line))
		// 只有极端长行才会触发字节淘汰：正常日志 1000 行远小于预算，
		// 行为与「按行数截取」完全一致；不加上限时最坏可驻留 max × 1 MiB。
		for keptBytes > maxRetainedBytes && len(queue) > 1 {
			keptBytes -= int64(len(queue[0]))
			queue = queue[1:]
		}
		return nil
	})
	if err != nil {
		return nil, startLine, 0, err
	}
	return queue, total + 1, total, nil
}

// StreamLines 逐行读取整份文件并回调（脚本控制台回放），内存只与单行上限有关。
//
// 与 Java NodeScriptProcessBuilder#addWatcher 的 FileUtil.readLines 回调一致：
// 全部行都会回放，但不再把整份文件驻留成切片。
func StreamLines(path, charset string, fn func(line string) error) error {
	return scanLines(path, maxLineBytes, charset, fn)
}

// scanLines 逐行扫描文件，按字符集解码后回调；单行超过 limit 时截断该行。
func scanLines(path string, limit int, charset string, fn func(line string) error) error {
	file, err := os.Open(path)
	if err != nil {
		return err
	}
	defer func() { _ = file.Close() }()
	reader := bufio.NewReaderSize(file, 64<<10)
	for {
		raw, _, readErr := readLine(reader, limit)
		if readErr != nil {
			if readErr == io.EOF {
				return nil
			}
			return readErr
		}
		line, err := decode(raw, charset)
		if err != nil {
			return err
		}
		if err := fn(line); err != nil {
			return err
		}
	}
}

// readLine 读取一行（去掉行尾换行），单行超过 limit 时截断丢弃其余部分。
func readLine(reader *bufio.Reader, limit int) ([]byte, bool, error) {
	line := make([]byte, 0, 256)
	truncated := false
	for {
		chunk, err := reader.ReadSlice('\n')
		if len(line) < limit {
			room := limit - len(line)
			if len(chunk) > room {
				line = append(line, chunk[:room]...)
				truncated = true
			} else {
				line = append(line, chunk...)
			}
		} else if len(chunk) > 0 {
			truncated = true
		}
		if err == bufio.ErrBufferFull {
			continue
		}
		if err != nil {
			if err == io.EOF {
				if len(line) == 0 && !truncated {
					return nil, false, io.EOF
				}
				return trimLineEnd(line), truncated, nil
			}
			return trimLineEnd(line), truncated, err
		}
		return trimLineEnd(line), truncated, nil
	}
}

// trimLineEnd 去掉行尾的 \n 与 \r。
func trimLineEnd(line []byte) []byte {
	line = bytesTrimSuffix(line, '\n')
	return bytesTrimSuffix(line, '\r')
}

func bytesTrimSuffix(line []byte, suffix byte) []byte {
	if len(line) > 0 && line[len(line)-1] == suffix {
		return line[:len(line)-1]
	}
	return line
}

// decode 按字符集解码；空字符集按系统默认。
func decode(data []byte, charset string) (string, error) {
	if strings.TrimSpace(charset) == "" {
		return string(data), nil
	}
	return proc.DecodeString(charset, data)
}

// HumanSize 把字节数格式化为 B/KB/MB/GB/TB（1024 进制，最多一位小数），用于提示文案。
func HumanSize(size int64) string {
	if size <= 0 {
		return "0 B"
	}
	units := []string{"B", "KB", "MB", "GB", "TB"}
	value := float64(size)
	index := 0
	for value >= 1024 && index < len(units)-1 {
		value /= 1024
		index++
	}
	if index == 0 {
		return fmt.Sprintf("%d %s", size, units[index])
	}
	return fmt.Sprintf("%.1f %s", value, units[index])
}

func minInt(a, b int) int {
	if a < b {
		return a
	}
	return b
}
