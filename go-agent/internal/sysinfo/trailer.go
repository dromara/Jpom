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
	"crypto/subtle"
	"encoding/binary"
	"errors"
	"io"
	"os"
	"strings"
)

// 二进制 trailer（Trailer v1）元信息：发布包的版本/平台等信息直接追加在可执行文件尾部，
// 升级包因此不再需要旁挂 agent.json，校验阶段也不必执行候选程序。
//
// 布局（三端逐字节一致）：
//
//	[body bytes][json UTF-8][8B uint64 BE = len(json)][32B sha256(body)][16B magic]
//
// ELF/PE/Mach-O 加载器按头部记录的长度加载，文件尾部的附加数据被忽略，
// 因此追加 trailer 后二进制仍可正常执行（Go 打包脚本在 build 之后追加）。
const (
	// TrailerMagic 是 trailer 的结尾标记（16 字节 ASCII，正好对齐）。
	TrailerMagic = "JPOMAGENTMETA001"

	trailerMagicSize  = len(TrailerMagic)
	trailerDigestSize = sha256.Size
	trailerLengthSize = 8
	// TrailerFixedSize 是「json 长度 + body 摘要 + magic」三段的总字节数（56）。
	TrailerFixedSize = trailerLengthSize + trailerDigestSize + trailerMagicSize
	// maxTrailerJSONSize 限制 trailer 声明的 json 长度：先按长度断言再读取，
	// 避免被构造的 length 字段把整段二进制当作 json 读进内存。
	maxTrailerJSONSize = 64 * 1024
)

// AgentTrailer 是 Trailer v1 携带的元信息，字段名与契约一致。
type AgentTrailer struct {
	Version    string `json:"version"`
	BuildTime  string `json:"buildTime"`
	MinVersion string `json:"minVersion"`
	Platform   string `json:"platform"`
}

// ErrNoTrailer 表示文件尾部没有合法的 Trailer v1。
//
// 「没有 trailer」与「trailer 损坏/被篡改」都返回本错误：按契约，任一步校验失败即视为
// 无 trailer，调用方据此回退执行 "-version" 读取版本（旧发布包兼容路径）。
var ErrNoTrailer = errors.New("agent binary trailer not found")

// ReadTrailer 读取可执行文件尾部的 Trailer v1 元信息（不执行文件本身）。
//
// 校验顺序与契约一致：文件长度 -> 末 16B magic -> 32B body sha256 -> 8B json 长度 ->
// 长度断言（size >= 56+jsonLen）-> 解析 json -> 流式 sha256(body[0:jsonStart]) 比对。
// 任一步失败返回 ErrNoTrailer；文件本身打不开/读不了时返回底层错误。
func ReadTrailer(path string) (*AgentTrailer, error) {
	file, err := os.Open(path)
	if err != nil {
		return nil, err
	}
	defer func() { _ = file.Close() }()
	info, err := file.Stat()
	if err != nil {
		return nil, err
	}
	return readTrailerAt(file, info.Size())
}

// readTrailerAt 从已打开的文件读取 trailer，size 是文件总长度。
func readTrailerAt(file *os.File, size int64) (*AgentTrailer, error) {
	fixedSize := int64(TrailerFixedSize)
	if size < fixedSize {
		return nil, ErrNoTrailer
	}
	// 1) 末尾 magic
	magic := make([]byte, trailerMagicSize)
	if _, err := file.ReadAt(magic, size-int64(trailerMagicSize)); err != nil {
		return nil, ErrNoTrailer
	}
	if string(magic) != TrailerMagic {
		return nil, ErrNoTrailer
	}
	// 2) body 摘要
	digest := make([]byte, trailerDigestSize)
	if _, err := file.ReadAt(digest, size-int64(trailerMagicSize+trailerDigestSize)); err != nil {
		return nil, ErrNoTrailer
	}
	// 3) json 长度（大端 uint64）
	length := make([]byte, trailerLengthSize)
	if _, err := file.ReadAt(length, size-fixedSize); err != nil {
		return nil, ErrNoTrailer
	}
	jsonLength := binary.BigEndian.Uint64(length)
	// 长度断言：json 至少要有 "{}"，且不能越过 body 起点。
	if jsonLength < 2 || jsonLength > maxTrailerJSONSize || int64(jsonLength) > size-fixedSize {
		return nil, ErrNoTrailer
	}
	jsonStart := size - fixedSize - int64(jsonLength)
	payload := make([]byte, jsonLength)
	if _, err := file.ReadAt(payload, jsonStart); err != nil {
		return nil, ErrNoTrailer
	}
	var trailer AgentTrailer
	if err := jsonUnmarshal(payload, &trailer); err != nil {
		return nil, ErrNoTrailer
	}
	// 4) 流式 sha256(body[0:jsonStart])，避免把整个二进制读进内存
	hash := sha256.New()
	if _, err := io.Copy(hash, io.NewSectionReader(file, 0, jsonStart)); err != nil {
		return nil, ErrNoTrailer
	}
	if subtle.ConstantTimeCompare(hash.Sum(nil), digest) != 1 {
		return nil, ErrNoTrailer
	}
	trailer.Version = strings.TrimSpace(trailer.Version)
	trailer.BuildTime = strings.TrimSpace(trailer.BuildTime)
	trailer.MinVersion = strings.TrimSpace(trailer.MinVersion)
	trailer.Platform = strings.TrimSpace(trailer.Platform)
	return &trailer, nil
}
