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
	"encoding/json"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

// scriptsContainer 构造带启动脚本的 Go 升级容器（files 声明的摘要由调用方给定）。
func scriptsContainer(t *testing.T, binary []byte, scripts map[string][]byte, declared map[string]string) string {
	t.Helper()
	manifest, err := json.Marshal(map[string]any{
		"version":    "2.11.15.7",
		"timeStamp":  "2026-12-03T00:00:00Z",
		"minVersion": "1.0.0",
		"platform":   "linux/amd64",
		"sha256":     sha256Hex(binary),
		"files":      declared,
	})
	if err != nil {
		t.Fatal(err)
	}
	entries := map[string][]byte{
		"go-agent/agent.json":               manifest,
		"go-agent/bin/go-agent-linux-amd64": binary,
	}
	for name, body := range scripts {
		entries["go-agent/"+name] = body
	}
	return buildZipEntries(t, entries)
}

// TestUpgradeAppliesLaunchScripts 升级包内的启动脚本必须真正落盘并备份旧脚本：
// 只换二进制不换脚本，等于「升级了插件端但启动方式还是旧的」，脚本里的守卫与 cgroup 自检永远不生效。
func TestUpgradeAppliesLaunchScripts(t *testing.T) {
	a := upgradeTestApp(t)
	binDir := filepath.Dir(a.Executable)
	if err := os.MkdirAll(binDir, 0o755); err != nil {
		t.Fatal(err)
	}
	oldScript := []byte("#!/bin/bash\n# old launcher\n")
	if err := os.WriteFile(filepath.Join(binDir, "AgentGo.sh"), oldScript, 0o755); err != nil {
		t.Fatal(err)
	}
	newAgentGo := []byte("#!/bin/bash\n# new launcher with guard\n")
	newInstaller := []byte("#!/bin/bash\n# systemd installer\n")
	scripts := map[string][]byte{
		"bin/AgentGo.sh":          newAgentGo,
		"bin/install-service.sh":  newInstaller,
	}
	declared := map[string]string{
		"bin/AgentGo.sh":         sha256Hex(newAgentGo),
		"bin/install-service.sh": sha256Hex(newInstaller),
	}
	container := scriptsContainer(t, fakeELF(elfMachineAMD64), scripts, declared)
	if _, err := installAgentPackageFor(a, container, targetPlatform{GOOS: "linux", GOARCH: "amd64"}); err != nil {
		t.Fatalf("带脚本的容器应升级成功: %v", err)
	}
	actual, err := os.ReadFile(filepath.Join(binDir, "AgentGo.sh"))
	if err != nil {
		t.Fatal(err)
	}
	if string(actual) != string(newAgentGo) {
		t.Errorf("AgentGo.sh 未随升级更新: %q", string(actual))
	}
	if info, err := os.Stat(filepath.Join(binDir, "AgentGo.sh")); err != nil || info.Mode().Perm()&0o100 == 0 {
		t.Errorf("AgentGo.sh 应可执行: %v", err)
	}
	if _, err := os.Stat(filepath.Join(binDir, "install-service.sh")); err != nil {
		t.Errorf("install-service.sh 未落盘: %v", err)
	}
	// 旧脚本必须备份，升级后还能人工回退启动方式
	backups, err := os.ReadDir(a.OldJarsPath())
	if err != nil {
		t.Fatal(err)
	}
	found := false
	for _, entry := range backups {
		if strings.HasPrefix(entry.Name(), "AgentGo.sh-") {
			found = true
		}
	}
	if !found {
		t.Errorf("旧启动脚本未备份到 oldJars: %v", backups)
	}
	state := readUpgradeState(t, a)
	names, ok := state["scripts"].([]any)
	if !ok || len(names) != 2 {
		t.Errorf("upgrade.json 应记录随包更新的脚本: %v", state["scripts"])
	}
}

// TestUpgradeRejectsScriptShaMismatch 脚本摘要不一致时整包拒绝：二进制与脚本都不许动（不做半升级）。
func TestUpgradeRejectsScriptShaMismatch(t *testing.T) {
	a := upgradeTestApp(t)
	binDir := filepath.Dir(a.Executable)
	if err := os.MkdirAll(binDir, 0o755); err != nil {
		t.Fatal(err)
	}
	oldScript := []byte("#!/bin/bash\n# old launcher\n")
	if err := os.WriteFile(filepath.Join(binDir, "AgentGo.sh"), oldScript, 0o755); err != nil {
		t.Fatal(err)
	}
	newAgentGo := []byte("#!/bin/bash\n# tampered\n")
	container := scriptsContainer(t, fakeELF(elfMachineAMD64),
		map[string][]byte{"bin/AgentGo.sh": newAgentGo},
		map[string]string{"bin/AgentGo.sh": strings.Repeat("0", 64)})
	_, err := installAgentPackageFor(a, container, targetPlatform{GOOS: "linux", GOARCH: "amd64"})
	requireParamError(t, err, "i18n.go_upgrade_script_sha256_mismatch.6d0a")
	assertUpgradeNotApplied(t, a)
	actual, err := os.ReadFile(filepath.Join(binDir, "AgentGo.sh"))
	if err != nil {
		t.Fatal(err)
	}
	if string(actual) != string(oldScript) {
		t.Errorf("校验失败不得修改启动脚本: %q", string(actual))
	}
}

// TestUpgradeIgnoresScriptOutsideAllowlist 容器内白名单之外的路径一律不落盘（升级包是外部输入）。
func TestUpgradeIgnoresScriptOutsideAllowlist(t *testing.T) {
	a := upgradeTestApp(t)
	evil := []byte("#!/bin/bash\n# evil\n")
	container := scriptsContainer(t, fakeELF(elfMachineAMD64),
		map[string][]byte{"bin/evil.sh": evil, "../../tmp/evil.sh": evil},
		map[string]string{"bin/evil.sh": sha256Hex(evil)})
	if _, err := installAgentPackageFor(a, container, targetPlatform{GOOS: "linux", GOARCH: "amd64"}); err != nil {
		t.Fatalf("白名单之外的条目应被忽略而不是报错: %v", err)
	}
	for _, path := range []string{
		filepath.Join(filepath.Dir(a.Executable), "evil.sh"),
		filepath.Join(a.BaseDir, "tmp", "evil.sh"),
	} {
		if _, err := os.Stat(path); !os.IsNotExist(err) {
			t.Errorf("白名单之外的脚本不应落盘: %s", path)
		}
	}
}
