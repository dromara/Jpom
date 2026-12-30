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
	"os"
	"path/filepath"
	"testing"

	"github.com/dromara/Jpom/go-agent/internal/app"
)

// tempKeepEntries 在 data/temp 里造「不属于本次升级」的内容：分片上传目录、
// 下载的升级容器、用户自己放的文件。清理逻辑只按本次升级自己的暂存路径删，
// 这些一个都不能动（升级包是外部输入，清理绝不能顺着目录扫）。
func tempKeepEntries(t *testing.T, a *app.App) map[string]string {
	t.Helper()
	entries := map[string]string{
		"upload-keep.txt":                                      "user-file",
		"remote-upgrade-linux-amd64.jar":                       "downloaded-container",
		filepath.Join("slice", "slice-1", "items", "part.bin"): "sharding-part",
	}
	for name, content := range entries {
		path := filepath.Join(a.TempPath(), name)
		if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(path, []byte(content), 0o644); err != nil {
			t.Fatal(err)
		}
	}
	return entries
}

// assertTempKeepEntries 断言 data/temp 里与升级无关的文件原样保留。
func assertTempKeepEntries(t *testing.T, a *app.App, entries map[string]string) {
	t.Helper()
	for name, content := range entries {
		path := filepath.Join(a.TempPath(), name)
		actual, err := os.ReadFile(path)
		if err != nil {
			t.Errorf("data/temp 里与升级无关的文件被清理逻辑删掉了: %s (%v)", name, err)
			continue
		}
		if string(actual) != content {
			t.Errorf("data/temp 文件内容被改动: %s = %q", name, string(actual))
		}
	}
}

// TestUpgradeTarGzSuccessCleansStagedFiles tar.gz 升级成功后 data/temp 不留候选二进制/脚本暂存文件，
// 且同目录里非本次升级的文件一个不动（成功路径此前会把 .agent-upgrade-binary 留在 data/temp）。
func TestUpgradeTarGzSuccessCleansStagedFiles(t *testing.T) {
	a := upgradeTestApp(t)
	binDir := filepath.Dir(a.Executable)
	if err := os.MkdirAll(binDir, 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(binDir, "AgentGo.sh"), oldLauncher, 0o755); err != nil {
		t.Fatal(err)
	}
	kept := tempKeepEntries(t, a)
	packagePath := releaseTarGzPackage(t, trailerBinary("2.11.16.3", "1.0.0", "linux/amd64"),
		tarGzSpec{name: tarGzRoot + "/bin/AgentGo.sh", body: []byte("#!/bin/bash\n# new launcher\n")})
	if _, err := installTarGz(a, packagePath); err != nil {
		t.Fatalf("tar.gz 升级包应安装成功: %v", err)
	}
	assertNoUpgradeTempFiles(t, a)
	assertNoStagedScripts(t, a)
	assertTempKeepEntries(t, a, kept)
}

// TestUpgradeTarGzFailureCleansStagedFiles tar.gz 校验失败路径同样不留暂存文件：
// 候选二进制已经解到 data/temp 之后才判定平台不符，失败时必须一起清掉。
func TestUpgradeTarGzFailureCleansStagedFiles(t *testing.T) {
	a := upgradeTestApp(t)
	kept := tempKeepEntries(t, a)
	packagePath := releaseTarGzPackage(t, trailerBinary("2.11.16.3", "1.0.0", "linux/arm64"))
	_, err := installTarGz(a, packagePath)
	requireParamError(t, err, "i18n.go_upgrade_platform_mismatch")
	assertUpgradeNotApplied(t, a)
	assertNoUpgradeTempFiles(t, a)
	assertNoStagedScripts(t, a)
	assertTempKeepEntries(t, a, kept)
}

// TestUpgradeZipSuccessCleansStagedFiles 历史 zip/jar 载体走同一条清理口径：
// 安装成功后 data/temp 不留 .agent-upgrade-binary。
func TestUpgradeZipSuccessCleansStagedFiles(t *testing.T) {
	a := upgradeTestApp(t)
	kept := tempKeepEntries(t, a)
	container := goUpgradeContainer(t, "2.11.16.3", "linux/amd64", "go-agent/bin/go-agent-linux-amd64", fakeELF(elfMachineAMD64))
	if _, err := installAgentPackageFor(a, container, targzLinuxAmd64); err != nil {
		t.Fatalf("zip 升级容器应安装成功: %v", err)
	}
	assertNoUpgradeTempFiles(t, a)
	assertTempKeepEntries(t, a, kept)
}

// TestUpgradeZipFailureCleansStagedFiles zip 载体失败路径（同版本被拒绝，发生在解包之后）不留暂存文件。
func TestUpgradeZipFailureCleansStagedFiles(t *testing.T) {
	a := upgradeTestApp(t)
	kept := tempKeepEntries(t, a)
	container := goUpgradeContainer(t, a.Version, "linux/amd64", "go-agent/bin/go-agent-linux-amd64", fakeELF(elfMachineAMD64))
	_, err := installAgentPackageFor(a, container, targzLinuxAmd64)
	requireParamError(t, err, "i18n.new_package_same_as_running_package.e25a")
	assertUpgradeNotApplied(t, a)
	assertNoUpgradeTempFiles(t, a)
	assertTempKeepEntries(t, a, kept)
}

// TestCleanupStagedFileOnlyTouchesOwnStaging 清理只认「data/temp 当天目录 + 升级暂存前缀」：
// 前缀相同但在别的目录、或同目录但前缀不同的文件都不删，避免误删 data/ 下的用户数据。
func TestCleanupStagedFileOnlyTouchesOwnStaging(t *testing.T) {
	a := upgradeTestApp(t)
	outsideTemp := filepath.Join(a.BaseDir, ".agent-upgrade-binary")
	otherPrefix := filepath.Join(a.TempPath(), "agent-upgrade-binary")
	staged := filepath.Join(a.TempPath(), ".agent-upgrade-binary")
	for _, path := range []string{outsideTemp, otherPrefix, staged} {
		if err := os.WriteFile(path, []byte("x"), 0o644); err != nil {
			t.Fatal(err)
		}
	}
	cleanupStagedFile(a, outsideTemp)
	cleanupStagedFile(a, otherPrefix)
	cleanupStagedFile(a, staged)
	for _, path := range []string{outsideTemp, otherPrefix} {
		if _, err := os.Stat(path); err != nil {
			t.Errorf("不该删的文件被删了: %s (%v)", path, err)
		}
	}
	if _, err := os.Stat(staged); !os.IsNotExist(err) {
		t.Errorf("本次升级的暂存文件应被删除: %s (err=%v)", staged, err)
	}
}
