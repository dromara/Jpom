//
// Copyright (c) 2019 Of Him Code Technology Studio
// Jpom is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
// 			http://license.coscl.org.cn/MulanPSL2
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
// See the Mulan PSL v2 for more details.
//

package sysinfo

import (
	"crypto/sha256"
	"encoding/binary"
	"errors"
	"os"
	"path/filepath"
	"testing"
)

// trailerJSONBytes 构造 trailer v1 的 json 负载。
//
// 这里刻意用字面量拼 json 而不是序列化 AgentTrailer：测试要校验收到的字段名与契约一致
// （version/buildTime/minVersion/platform），不能依赖自己的结构体标签自证。
func trailerJSONBytes(version, buildTime, minVersion, platform string) []byte {
	return []byte(`{"version":"` + version + `","buildTime":"` + buildTime +
		`","minVersion":"` + minVersion + `","platform":"` + platform + `"}`)
}

// appendTrailerBytes 按契约把元信息追加到二进制尾部：
// [body][json][8B uint64 BE = len(json)][32B sha256(body)][16B magic]。
func appendTrailerBytes(body, meta []byte) []byte {
	digest := sha256.Sum256(body)
	length := make([]byte, 8)
	binary.BigEndian.PutUint64(length, uint64(len(meta)))
	result := make([]byte, 0, len(body)+len(meta)+TrailerFixedSize)
	result = append(result, body...)
	result = append(result, meta...)
	result = append(result, length...)
	result = append(result, digest[:]...)
	result = append(result, []byte(TrailerMagic)...)
	return result
}

// trailerBinary 构造「最小 ELF 头 + trailer」的候选可执行文件（linux/amd64 默认可执行）。
func trailerBinary(version, minVersion, platform string) []byte {
	return appendTrailerBytes(fakeELF(elfMachineAMD64), trailerJSONBytes(version, "2026-12-13T02:00:00Z", minVersion, platform))
}

// TestTrailerContractConstants 锁定 Trailer v1 契约常量（magic 16 字节、固定段 56 字节）。
// 三端逐字节一致，任何一个数值变化都必须三端同时改，否则读不到对方的包。
func TestTrailerContractConstants(t *testing.T) {
	if TrailerMagic != "JPOMAGENTMETA001" {
		t.Errorf("TrailerMagic = %q", TrailerMagic)
	}
	if len(TrailerMagic) != 16 {
		t.Errorf("magic 长度 = %d, want 16", len(TrailerMagic))
	}
	// 8B 长度 + 32B body sha256 + 16B magic
	if TrailerFixedSize != 56 {
		t.Errorf("TrailerFixedSize = %d, want 56", TrailerFixedSize)
	}
}

// TestReadTrailerValid trailer 正常时字段逐个解析正确，且追加 trailer 后 ELF 头仍可校验
// （ELF/PE/Mach-O 忽略尾部数据，所以发布包追加后仍可直接执行）。
func TestReadTrailerValid(t *testing.T) {
	path := filepath.Join(t.TempDir(), "agent")
	content := appendTrailerBytes(fakeELF(elfMachineAMD64), trailerJSONBytes("2.11.16.3", "2026-12-13T02:00:00Z", "1.0.0", "linux/amd64"))
	if err := os.WriteFile(path, content, 0o755); err != nil {
		t.Fatal(err)
	}
	trailer, err := ReadTrailer(path)
	if err != nil {
		t.Fatalf("正常 trailer 应读取成功: %v", err)
	}
	if trailer.Version != "2.11.16.3" {
		t.Errorf("version = %q", trailer.Version)
	}
	if trailer.BuildTime != "2026-12-13T02:00:00Z" {
		t.Errorf("buildTime = %q", trailer.BuildTime)
	}
	if trailer.MinVersion != "1.0.0" {
		t.Errorf("minVersion = %q", trailer.MinVersion)
	}
	if trailer.Platform != "linux/amd64" {
		t.Errorf("platform = %q", trailer.Platform)
	}
	// 追加 trailer 不影响可执行文件头校验
	if err := verifyExecutableFor(path, targetPlatform{GOOS: "linux", GOARCH: "amd64"}); err != nil {
		t.Errorf("追加 trailer 后二进制仍应是合法 ELF: %v", err)
	}
}

// TestReadTrailerMissing 没有 trailer 的文件一律返回 ErrNoTrailer（调用方回退 -version）。
func TestReadTrailerMissing(t *testing.T) {
	dir := t.TempDir()
	plain := filepath.Join(dir, "plain-agent")
	if err := os.WriteFile(plain, fakeELF(elfMachineAMD64), 0o755); err != nil {
		t.Fatal(err)
	}
	if _, err := ReadTrailer(plain); !errors.Is(err, ErrNoTrailer) {
		t.Errorf("没有 trailer 应返回 ErrNoTrailer, got %v", err)
	}
	empty := filepath.Join(dir, "empty-agent")
	if err := os.WriteFile(empty, nil, 0o644); err != nil {
		t.Fatal(err)
	}
	if _, err := ReadTrailer(empty); !errors.Is(err, ErrNoTrailer) {
		t.Errorf("空文件应返回 ErrNoTrailer, got %v", err)
	}
	// 真实运行的测试二进制由 go 构建产出，没有 trailer：读取不得误判
	executable, err := os.Executable()
	if err != nil {
		t.Fatal(err)
	}
	if _, err := ReadTrailer(executable); !errors.Is(err, ErrNoTrailer) {
		t.Errorf("未追加 trailer 的真实二进制应返回 ErrNoTrailer, got %v", err)
	}
}

// TestReadTrailerCorrupted 各类损坏都按「无 trailer」处理（契约：任一步失败即回退 -version）。
func TestReadTrailerCorrupted(t *testing.T) {
	body := fakeELF(elfMachineAMD64)
	meta := trailerJSONBytes("2.11.16.3", "2026-12-13T02:00:00Z", "1.0.0", "linux/amd64")
	valid := appendTrailerBytes(body, meta)
	cases := []struct {
		name    string
		content []byte
	}{
		{name: "只有 body", content: body},
		{name: "magic 被改", content: withFlippedMagic(valid)},
		{name: "body sha256 不符", content: withFlippedDigest(valid)},
		{name: "body 被改（摘要不匹配）", content: withFlippedBody(valid)},
		{name: "json 长度为零", content: withJSONLength(valid, 0)},
		{name: "json 长度越过 body 起点", content: withJSONLength(valid, uint64(len(body)+len(meta)+1))},
		{name: "json 非法", content: appendTrailerBytes(body, []byte("not-json"))},
		{name: "被截断", content: valid[:len(valid)-8]},
	}
	for _, testCase := range cases {
		t.Run(testCase.name, func(t *testing.T) {
			path := filepath.Join(t.TempDir(), "agent")
			if err := os.WriteFile(path, testCase.content, 0o755); err != nil {
				t.Fatal(err)
			}
			trailer, err := ReadTrailer(path)
			if !errors.Is(err, ErrNoTrailer) {
				t.Fatalf("损坏的 trailer 应返回 ErrNoTrailer, got %v (trailer=%+v)", err, trailer)
			}
		})
	}
}

// withFlippedMagic 改写末尾 magic 的一个字节。
func withFlippedMagic(content []byte) []byte {
	result := append([]byte(nil), content...)
	result[len(result)-1] ^= 0xff
	return result
}

// withFlippedDigest 改写 body 摘要区域的一个字节。
func withFlippedDigest(content []byte) []byte {
	result := append([]byte(nil), content...)
	offset := len(result) - len(TrailerMagic) - 1
	result[offset] ^= 0xff
	return result
}

// withFlippedBody 改写 body 的第一个字节：body 变了但摘要没变，必须判为损坏。
func withFlippedBody(content []byte) []byte {
	result := append([]byte(nil), content...)
	result[0] ^= 0xff
	return result
}

// withJSONLength 把 8 字节大端 json 长度改成指定值。
func withJSONLength(content []byte, jsonLength uint64) []byte {
	result := append([]byte(nil), content...)
	offset := len(result) - TrailerFixedSize
	binary.BigEndian.PutUint64(result[offset:offset+8], jsonLength)
	return result
}
