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

	"github.com/dromara/Jpom/go-agent/internal/app"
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
		"bin/AgentGo.sh":         newAgentGo,
		"bin/install-service.sh": newInstaller,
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

// dirNames 列出目录下的条目名（用于检查暂存文件残留）。
func dirNames(t *testing.T, dir string) []string {
	t.Helper()
	entries, err := os.ReadDir(dir)
	if err != nil {
		return nil
	}
	names := make([]string, 0, len(entries))
	for _, entry := range entries {
		names = append(names, entry.Name())
	}
	return names
}

// assertNoTempLeftovers 断言 bin 目录没有 <name>.tmp-<stamp>、data/temp 没有 .agent-upgrade-script-*。
func assertNoTempLeftovers(t *testing.T, a *app.App) {
	t.Helper()
	binDir := filepath.Dir(a.Executable)
	for _, name := range dirNames(t, binDir) {
		if strings.Contains(name, ".tmp-") {
			t.Errorf("bin 目录残留暂存文件: %s", name)
		}
	}
	for _, name := range dirNames(t, a.TempPath()) {
		if strings.HasPrefix(name, ".agent-upgrade-script-") {
			t.Errorf("data/temp 残留脚本暂存文件: %s", name)
		}
	}
}

// TestUpgradeScriptsAtomicReplaceLeavesNoTemp 原子替换成功路径：脚本落盘后不留暂存文件
// （暂存文件名与目标同目录，Replace 只能通过 os.Rename 收尾）。
func TestUpgradeScriptsAtomicReplaceLeavesNoTemp(t *testing.T) {
	a := upgradeTestApp(t)
	binDir := filepath.Dir(a.Executable)
	if err := os.MkdirAll(binDir, 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(binDir, "AgentGo.sh"), []byte("#!/bin/bash\n# old\n"), 0o755); err != nil {
		t.Fatal(err)
	}
	newAgentGo := []byte("#!/bin/bash\n# new launcher\n")
	newInstaller := []byte("#!/bin/bash\n# installer\n")
	container := scriptsContainer(t, fakeELF(elfMachineAMD64),
		map[string][]byte{"bin/AgentGo.sh": newAgentGo, "bin/install-service.sh": newInstaller},
		map[string]string{"bin/AgentGo.sh": sha256Hex(newAgentGo), "bin/install-service.sh": sha256Hex(newInstaller)})
	if _, err := installAgentPackageFor(a, container, targetPlatform{GOOS: "linux", GOARCH: "amd64"}); err != nil {
		t.Fatalf("带脚本的容器应升级成功: %v", err)
	}
	assertNoTempLeftovers(t, a)
	if info, err := os.Stat(filepath.Join(binDir, "install-service.sh")); err != nil || info.Mode().Perm()&0o100 == 0 {
		t.Errorf("install-service.sh 应可执行: %v", err)
	}
}

// TestUpgradeScriptsRollbackWhenLaterScriptFails 第二个脚本替换失败时，第一个已替换的脚本必须用备份恢复，
// 不允许留下「二进制已换、脚本半套」。这里把 install-service.sh 做成目录，让 os.Rename 必然失败。
func TestUpgradeScriptsRollbackWhenLaterScriptFails(t *testing.T) {
	a := upgradeTestApp(t)
	binDir := filepath.Dir(a.Executable)
	if err := os.MkdirAll(binDir, 0o755); err != nil {
		t.Fatal(err)
	}
	oldAgentGo := []byte("#!/bin/bash\n# old launcher v1\n")
	if err := os.WriteFile(filepath.Join(binDir, "AgentGo.sh"), oldAgentGo, 0o755); err != nil {
		t.Fatal(err)
	}
	// 目标路径是目录：临时文件写入正常，但 rename 到目录必然失败，模拟「第二个脚本替换失败」
	if err := os.MkdirAll(filepath.Join(binDir, "install-service.sh"), 0o755); err != nil {
		t.Fatal(err)
	}
	newAgentGo := []byte("#!/bin/bash\n# new launcher v2\n")
	newInstaller := []byte("#!/bin/bash\n# installer v2\n")
	container := scriptsContainer(t, fakeELF(elfMachineAMD64),
		map[string][]byte{"bin/AgentGo.sh": newAgentGo, "bin/install-service.sh": newInstaller},
		map[string]string{"bin/AgentGo.sh": sha256Hex(newAgentGo), "bin/install-service.sh": sha256Hex(newInstaller)})
	_, err := installAgentPackageFor(a, container, targetPlatform{GOOS: "linux", GOARCH: "amd64"})
	if err == nil {
		t.Fatal("第二个脚本替换失败时必须返回错误，不能当作升级成功")
	}
	if !strings.Contains(err.Error(), "replace launch script failed") {
		t.Errorf("错误信息应指明启动脚本替换失败: %v", err)
	}
	actual, readErr := os.ReadFile(filepath.Join(binDir, "AgentGo.sh"))
	if readErr != nil {
		t.Fatalf("回滚后 AgentGo.sh 应存在: %v", readErr)
	}
	if string(actual) != string(oldAgentGo) {
		t.Errorf("第二个脚本失败后第一个脚本必须恢复为旧内容，实际: %q", string(actual))
	}
	if info, statErr := os.Stat(filepath.Join(binDir, "install-service.sh")); statErr != nil || !info.IsDir() {
		t.Errorf("失败的目标不应被改写: %v", statErr)
	}
	assertNoTempLeftovers(t, a)
}
