//
// Copyright (c) 2019 Of Him Code Technology Studio
// Jpom is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
// 			http://license.coscl.org.cn/MulanPSL2
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
// See the Mulan PSL v2 for more details.
//

package app

import (
	"crypto/sha1"
	"encoding/hex"
	"os"
	"strings"
	"sync"
)

// isolationCgroupFile 内核暴露的当前进程 cgroup 归属。
const isolationCgroupFile = "/proc/self/cgroup"

// isolationMachineIDFiles 主机标识候选文件（Linux 发行版两种存放位置）。
var isolationMachineIDFiles = []string{"/etc/machine-id", "/var/lib/dbus/machine-id"}

// IsolationFacts 是当前进程的托管事实，随 /info 的 manifest 上报给 Server。
//
// 同机部署多个插件端时，谁拉起谁决定了 cgroup 归属：被别的插件端（或它的节点脚本）拉起的进程会落进
// 对方的 systemd 单元，该单元重启/升级时 systemd 按 KillMode=control-group 把整组进程 SIGTERM，
// 于是「升级 A 把 B 打掉」。判断这件事需要两个事实：本进程在哪个单元里、是不是同一台主机。
// 这两个事实只能由进程自己读，所以在这里采集，键名与 Java 插件端保持一致（serviceUnit/hostId）。
type IsolationFacts struct {
	// ServiceUnit systemd 单元名（如 jpom-agent.service），未由单元托管为空串
	ServiceUnit string
	// HostID 主机标识摘要（machine-id 的 sha1 前 12 位），读不到为空串
	HostID string
}

var (
	isolationOnce  sync.Once
	isolationCache IsolationFacts
)

// DetectIsolation 返回当前进程的托管事实（首次调用读取后缓存）。
func DetectIsolation() IsolationFacts {
	isolationOnce.Do(func() {
		isolationCache = IsolationFacts{
			ServiceUnit: ParseServiceUnit(readIsolationCgroup()),
			HostID:      HostIDOf(readIsolationMachineID()),
		}
	})
	return isolationCache
}

// ParseServiceUnit 解析 cgroup 文件内容，取出所在 systemd 单元名。
//
// cgroup v1 按控制器多行（5:cpu:/system.slice/x.service），v2 只有一行（0::/system.slice/x.service），
// 两种形态都取路径最后一段。路径不以 .service 结尾（裸进程在 session-*.scope、容器内为 /）返回空串，
// 表示「没有由 systemd 单元托管」。
func ParseServiceUnit(cgroupContent string) string {
	for _, line := range strings.Split(cgroupContent, "\n") {
		line = strings.TrimSpace(line)
		if line == "" {
			continue
		}
		// 格式：<hierarchy-id>:<controllers>:<path>，path 本身可能带冒号，所以只切最后一列
		idx := strings.LastIndex(line, ":")
		if idx < 0 {
			continue
		}
		path := strings.TrimSpace(line[idx+1:])
		if !strings.HasSuffix(path, ".service") {
			continue
		}
		unit := path
		if slash := strings.LastIndex(path, "/"); slash >= 0 {
			unit = path[slash+1:]
		}
		if unit != "" {
			return unit
		}
	}
	return ""
}

// HostIDOf 返回 machine-id 的摘要（sha1 前 12 位）。
//
// 只上报摘要不上报原值——原 machine-id 可被用于关联其它服务，摘要足够做「同一台主机」的比对。
func HostIDOf(machineID string) string {
	trimmed := strings.TrimSpace(machineID)
	if trimmed == "" {
		return ""
	}
	sum := sha1.Sum([]byte(trimmed))
	digest := hex.EncodeToString(sum[:])
	if len(digest) < 12 {
		return digest
	}
	return digest[:12]
}

func readIsolationCgroup() string {
	content, err := os.ReadFile(isolationCgroupFile)
	if err != nil {
		// 读不到（容器无权限、非 Linux）等同于「未托管」，不阻塞启动
		return ""
	}
	return string(content)
}

func readIsolationMachineID() string {
	for _, path := range isolationMachineIDFiles {
		content, err := os.ReadFile(path)
		if err != nil {
			continue
		}
		if strings.TrimSpace(string(content)) != "" {
			return string(content)
		}
	}
	return ""
}
