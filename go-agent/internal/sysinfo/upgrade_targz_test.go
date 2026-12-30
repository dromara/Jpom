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
	"archive/tar"
	"bytes"
	"compress/gzip"
	"errors"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"github.com/dromara/Jpom/go-agent/internal/app"
)

// tar.gz 升级包测试固定使用 linux/amd64 目标平台（与 runtime.GOOS/GOARCH 解耦）：
// 容器内的可执行文件是构造出来的最小 ELF 头，跨平台可复现。
var targzLinuxAmd64 = targetPlatform{GOOS: "linux", GOARCH: "amd64"}

// tarGzRoot 是发布包的顶层目录名（与 package.sh 的 agent-go-<版本>-release-<os>-<arch> 一致）。
const tarGzRoot = "agent-go-2.11.16.3-release-linux-amd64"

// tarGzSpec 描述 tar.gz 升级包内的一个条目。
type tarGzSpec struct {
	name     string
	body     []byte
	typeflag byte
	linkname string
}

// buildTarGzPackage 用标准库（archive/tar + compress/gzip）构造升级包。
func buildTarGzPackage(t *testing.T, entries ...tarGzSpec) string {
	t.Helper()
	path := filepath.Join(t.TempDir(), tarGzRoot+".tar.gz")
	file, err := os.Create(path)
	if err != nil {
		t.Fatal(err)
	}
	gzipWriter := gzip.NewWriter(file)
	tarWriter := tar.NewWriter(gzipWriter)
	for _, entry := range entries {
		typeflag := entry.typeflag
		if typeflag == 0 {
			typeflag = tar.TypeReg
		}
		header := &tar.Header{
			Name:     entry.name,
			Mode:     0o755,
			Typeflag: typeflag,
			Linkname: entry.linkname,
		}
		if typeflag == tar.TypeReg || typeflag == tar.TypeRegA {
			header.Size = int64(len(entry.body))
		}
		if err := tarWriter.WriteHeader(header); err != nil {
			t.Fatal(err)
		}
		if header.Size > 0 {
			if _, err := tarWriter.Write(entry.body); err != nil {
				t.Fatal(err)
			}
		}
	}
	if err := tarWriter.Close(); err != nil {
		t.Fatal(err)
	}
	if err := gzipWriter.Close(); err != nil {
		t.Fatal(err)
	}
	if err := file.Close(); err != nil {
		t.Fatal(err)
	}
	return path
}

// releaseTarGzPackage 构造与发布包布局一致的升级包：<root>/bin/agent + 额外条目。
func releaseTarGzPackage(t *testing.T, binary []byte, extra ...tarGzSpec) string {
	t.Helper()
	entries := []tarGzSpec{
		{name: tarGzRoot + "/", typeflag: tar.TypeDir},
		{name: tarGzRoot + "/bin/", typeflag: tar.TypeDir},
		{name: tarGzRoot + "/bin/agent", body: binary},
	}
	entries = append(entries, extra...)
	return buildTarGzPackage(t, entries...)
}

// fileDigest 返回文件内容的 sha256（文件不存在返回空串），用于「失败前后完全一致」断言。
func fileDigest(t *testing.T, path string) string {
	t.Helper()
	content, err := os.ReadFile(path)
	if err != nil {
		if os.IsNotExist(err) {
			return ""
		}
		t.Fatal(err)
	}
	return sha256Hex(content)
}

// assertNoUpgradeTempFiles 断言 data/temp 里没有本次升级留下的任何暂存文件
// （候选二进制与启动脚本）：成功与失败路径都必须为空，暂存文件只服务于本次替换。
func assertNoUpgradeTempFiles(t *testing.T, a *app.App) {
	t.Helper()
	for _, name := range dirNames(t, a.TempPath()) {
		if strings.HasPrefix(name, ".agent-upgrade-") {
			t.Errorf("data/temp 残留升级暂存文件: %s", name)
		}
	}
}

// assertNoStagedScripts 断言 data/temp 里没有本次升级的脚本暂存文件（成功/失败路径都适用）。
func assertNoStagedScripts(t *testing.T, a *app.App) {
	t.Helper()
	for _, name := range dirNames(t, a.TempPath()) {
		if strings.HasPrefix(name, ".agent-upgrade-script-") {
			t.Errorf("data/temp 残留脚本暂存文件: %s", name)
		}
	}
}

// installTarGz 以 linux/amd64 目标平台安装 tar.gz 升级包。
func installTarGz(a *app.App, packagePath string) (string, error) {
	return installAgentPackageFor(a, packagePath, targzLinuxAmd64)
}

// oldLauncher 是升级前安装目录里的启动脚本内容。
var oldLauncher = []byte("#!/bin/bash\n# old launcher\n")

// TestUpgradeTarGzSuccess tar.gz 正常升级：读取二进制 trailer 的版本/平台，
// 替换 bin/agent 与白名单脚本，conf/data/logs 与白名单之外的条目一律不动。
func TestUpgradeTarGzSuccess(t *testing.T) {
	a := upgradeTestApp(t)
	binDir := filepath.Dir(a.Executable)
	if err := os.MkdirAll(binDir, 0o755); err != nil {
		t.Fatal(err)
	}
	scriptPath := filepath.Join(binDir, "AgentGo.sh")
	if err := os.WriteFile(scriptPath, oldLauncher, 0o755); err != nil {
		t.Fatal(err)
	}
	confPath := filepath.Join(a.BaseDir, "conf", "application.yml")
	if err := os.MkdirAll(filepath.Dir(confPath), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(confPath, []byte("old-conf"), 0o644); err != nil {
		t.Fatal(err)
	}
	dataPath := filepath.Join(a.DataDir, "agent.db")
	if err := os.WriteFile(dataPath, []byte("old-data"), 0o644); err != nil {
		t.Fatal(err)
	}

	binary := trailerBinary("2.11.16.3", "1.0.0", "linux/amd64")
	newAgentGo := []byte("#!/bin/bash\n# new launcher with guard\n")
	newInstaller := []byte("#!/bin/bash\n# systemd installer\n")
	packagePath := releaseTarGzPackage(t, binary,
		tarGzSpec{name: tarGzRoot + "/bin/AgentGo.sh", body: newAgentGo},
		tarGzSpec{name: tarGzRoot + "/bin/install-service.sh", body: newInstaller},
		// 白名单之外的条目：不得落盘，更不得覆盖 conf/data/logs
		tarGzSpec{name: tarGzRoot + "/conf/application.yml", body: []byte("evil-conf")},
		tarGzSpec{name: tarGzRoot + "/data/agent.db", body: []byte("evil-data")},
		tarGzSpec{name: tarGzRoot + "/logs/agent.log", body: []byte("evil-log")},
		tarGzSpec{name: tarGzRoot + "/bin/evil.sh", body: []byte("#!/bin/sh\n# evil\n")},
		tarGzSpec{name: tarGzRoot + "/README-GO.md", body: []byte("evil-readme")},
	)
	message, err := installTarGz(a, packagePath)
	if err != nil {
		t.Fatalf("tar.gz 升级包应安装成功: %v", err)
	}
	if message != UpgradeMessage {
		t.Errorf("message = %q", message)
	}
	installed, err := os.ReadFile(a.Executable)
	if err != nil {
		t.Fatal(err)
	}
	if !bytes.Equal(installed, binary) {
		t.Error("安装后的 bin/agent 应与包内可执行文件逐字节一致（trailer 一并保留）")
	}
	// 安装后的二进制仍可读出 trailer：事后核对版本/平台不依赖 agent.json
	trailer, err := ReadTrailer(a.Executable)
	if err != nil || trailer.Version != "2.11.16.3" || trailer.Platform != "linux/amd64" {
		t.Errorf("安装后二进制 trailer = %+v, err = %v", trailer, err)
	}
	actualScript, err := os.ReadFile(scriptPath)
	if err != nil {
		t.Fatal(err)
	}
	if string(actualScript) != string(newAgentGo) {
		t.Errorf("AgentGo.sh 未随升级更新: %q", string(actualScript))
	}
	if info, statErr := os.Stat(scriptPath); statErr != nil || info.Mode().Perm()&0o100 == 0 {
		t.Errorf("AgentGo.sh 应可执行: %v", statErr)
	}
	if info, statErr := os.Stat(filepath.Join(binDir, "install-service.sh")); statErr != nil || info.Mode().Perm()&0o100 == 0 {
		t.Errorf("install-service.sh 应落盘且可执行: %v", statErr)
	}
	// conf/data/logs 绝不被包内条目覆盖
	if content, readErr := os.ReadFile(confPath); readErr != nil || string(content) != "old-conf" {
		t.Errorf("conf/application.yml 被覆盖: %q, err = %v", string(content), readErr)
	}
	if content, readErr := os.ReadFile(dataPath); readErr != nil || string(content) != "old-data" {
		t.Errorf("data/agent.db 被覆盖: %q, err = %v", string(content), readErr)
	}
	for _, path := range []string{
		filepath.Join(a.LogsDir, "agent.log"),
		filepath.Join(binDir, "evil.sh"),
		filepath.Join(a.BaseDir, "README-GO.md"),
	} {
		if _, statErr := os.Stat(path); !os.IsNotExist(statErr) {
			t.Errorf("白名单之外的条目不应落盘: %s", path)
		}
	}
	state := readUpgradeState(t, a)
	if state["status"] != "installed" || state["newVersion"] != "2.11.16.3" {
		t.Errorf("upgrade.json = %v", state)
	}
	if _, statErr := os.Stat(upgradePendingPath(a)); statErr != nil {
		t.Errorf("替换后应写 upgrade-pending.json: %v", statErr)
	}
	assertNoUpgradeTempFiles(t, a)
	assertNoStagedScripts(t, a)
}

// TestUpgradeTarGzPlatformMismatch 平台取自 trailer 且必须等于节点平台；
// 包内可执行文件的 machine 也必须匹配（tar.gz 里文件名固定，只能靠 machine 判断）。
func TestUpgradeTarGzPlatformMismatch(t *testing.T) {
	cases := []struct {
		name   string
		binary []byte
	}{
		{
			name:   "trailer 声明 linux/arm64",
			binary: trailerBinary("2.11.16.3", "1.0.0", "linux/arm64"),
		},
		{
			name: "可执行文件 machine 是 arm64",
			binary: appendTrailerBytes(fakeELF(elfMachineARM64),
				trailerJSONBytes("2.11.16.3", "2026-12-13T02:00:00Z", "1.0.0", "linux/amd64")),
		},
	}
	for _, testCase := range cases {
		t.Run(testCase.name, func(t *testing.T) {
			a := upgradeTestApp(t)
			binDir := filepath.Dir(a.Executable)
			if err := os.MkdirAll(binDir, 0o755); err != nil {
				t.Fatal(err)
			}
			scriptPath := filepath.Join(binDir, "AgentGo.sh")
			if err := os.WriteFile(scriptPath, oldLauncher, 0o755); err != nil {
				t.Fatal(err)
			}
			binaryBefore := fileDigest(t, a.Executable)
			scriptBefore := fileDigest(t, scriptPath)
			packagePath := releaseTarGzPackage(t, testCase.binary,
				tarGzSpec{name: tarGzRoot + "/bin/AgentGo.sh", body: []byte("#!/bin/bash\n# evil\n")})
			_, err := installTarGz(a, packagePath)
			requireParamError(t, err, "i18n.go_upgrade_platform_mismatch")
			assertUpgradeNotApplied(t, a)
			if after := fileDigest(t, a.Executable); after != binaryBefore {
				t.Errorf("失败后原二进制 sha256 变化: %s -> %s", binaryBefore, after)
			}
			if after := fileDigest(t, scriptPath); after != scriptBefore {
				t.Errorf("失败后启动脚本 sha256 变化: %s -> %s", scriptBefore, after)
			}
			assertNoUpgradeTempFiles(t, a)
		})
	}
}

// TestUpgradeTarGzRejectsMissingOrMultipleBinary 包内必须恰好一个 <root>/bin/agent，且顶层目录唯一。
func TestUpgradeTarGzRejectsMissingOrMultipleBinary(t *testing.T) {
	cases := []struct {
		name    string
		entries []tarGzSpec
		key     string
	}{
		{
			name: "缺少 bin/agent",
			entries: []tarGzSpec{
				{name: tarGzRoot + "/bin/", typeflag: tar.TypeDir},
				{name: tarGzRoot + "/bin/AgentGo.sh", body: []byte("#!/bin/bash\n# launcher\n")},
				{name: tarGzRoot + "/conf/application.yml", body: []byte("conf")},
			},
			key: "i18n.go_upgrade_missing_binary",
		},
		{
			name: "同名可执行文件出现两次",
			entries: []tarGzSpec{
				{name: tarGzRoot + "/bin/agent", body: trailerBinary("2.11.16.3", "1.0.0", "linux/amd64")},
				{name: tarGzRoot + "/bin/agent", body: trailerBinary("2.11.16.4", "1.0.0", "linux/amd64")},
			},
			key: "i18n.go_upgrade_multiple_binaries",
		},
		{
			name: "两个顶层目录",
			entries: []tarGzSpec{
				{name: "root-a/bin/agent", body: trailerBinary("2.11.16.3", "1.0.0", "linux/amd64")},
				{name: "root-b/bin/agent", body: trailerBinary("2.11.16.3", "1.0.0", "linux/amd64")},
			},
			key: "i18n.go_upgrade_invalid_layout",
		},
	}
	for _, testCase := range cases {
		t.Run(testCase.name, func(t *testing.T) {
			a := upgradeTestApp(t)
			binaryBefore := fileDigest(t, a.Executable)
			packagePath := buildTarGzPackage(t, testCase.entries...)
			_, err := installTarGz(a, packagePath)
			requireParamError(t, err, testCase.key)
			assertUpgradeNotApplied(t, a)
			if after := fileDigest(t, a.Executable); after != binaryBefore {
				t.Errorf("失败后原二进制 sha256 变化: %s -> %s", binaryBefore, after)
			}
			assertNoUpgradeTempFiles(t, a)
		})
	}
}

// TestUpgradeTarGzRejectsBrokenTrailer trailer 损坏（magic/sha256）按「无 trailer」处理：
// 不再信任包内声明，回退执行 -version；构造的假 ELF 无法执行，因此升级被拒绝且不落盘。
func TestUpgradeTarGzRejectsBrokenTrailer(t *testing.T) {
	good := trailerBinary("2.11.16.3", "1.0.0", "linux/amd64")
	cases := []struct {
		name   string
		binary []byte
	}{
		{name: "magic 损坏", binary: withFlippedMagic(good)},
		{name: "body sha256 不符", binary: withFlippedDigest(good)},
	}
	for _, testCase := range cases {
		t.Run(testCase.name, func(t *testing.T) {
			// 读取层必须明确判定为「无 trailer」
			staged := filepath.Join(t.TempDir(), "agent")
			if err := os.WriteFile(staged, testCase.binary, 0o755); err != nil {
				t.Fatal(err)
			}
			if _, readErr := ReadTrailer(staged); !errors.Is(readErr, ErrNoTrailer) {
				t.Fatalf("损坏的 trailer 应返回 ErrNoTrailer, got %v", readErr)
			}
			a := upgradeTestApp(t)
			binaryBefore := fileDigest(t, a.Executable)
			packagePath := releaseTarGzPackage(t, testCase.binary)
			_, err := installTarGz(a, packagePath)
			// 无 trailer -> 回退执行 -version -> 假 ELF 执行失败，升级必须被拒绝
			requireParamError(t, err, "i18n.go_upgrade_read_version_failed")
			assertUpgradeNotApplied(t, a)
			if after := fileDigest(t, a.Executable); after != binaryBefore {
				t.Errorf("失败后原二进制 sha256 变化: %s -> %s", binaryBefore, after)
			}
			assertNoUpgradeTempFiles(t, a)
		})
	}
}

// TestUpgradeTarGzVersionRules 版本规则与 zip/jar 一致：禁止降级（除非 allowed-downgrade）、
// 禁止同版本、当前版本低于 minVersion 时拒绝。
func TestUpgradeTarGzVersionRules(t *testing.T) {
	t.Run("降级被拒绝", func(t *testing.T) {
		a := upgradeTestApp(t)
		binaryBefore := fileDigest(t, a.Executable)
		_, err := installTarGz(a, releaseTarGzPackage(t, trailerBinary("2.11.10", "1.0.0", "linux/amd64")))
		requireParamError(t, err, "i18n.online_upgrade_cannot_downgrade.d419")
		assertUpgradeNotApplied(t, a)
		if after := fileDigest(t, a.Executable); after != binaryBefore {
			t.Errorf("失败后原二进制 sha256 变化: %s -> %s", binaryBefore, after)
		}
	})
	t.Run("allowed-downgrade 打开后允许降级", func(t *testing.T) {
		a := upgradeTestApp(t)
		a.Config.Jpom.System.AllowedDowngrade = true
		binary := trailerBinary("2.11.10", "1.0.0", "linux/amd64")
		if _, err := installTarGz(a, releaseTarGzPackage(t, binary)); err != nil {
			t.Fatalf("允许降级时应安装成功: %v", err)
		}
		if content, readErr := os.ReadFile(a.Executable); readErr != nil || !bytes.Equal(content, binary) {
			t.Errorf("降级安装后的二进制不一致: %v", readErr)
		}
	})
	t.Run("同版本被拒绝", func(t *testing.T) {
		a := upgradeTestApp(t)
		_, err := installTarGz(a, releaseTarGzPackage(t, trailerBinary(a.Version, "1.0.0", "linux/amd64")))
		requireParamError(t, err, "i18n.new_package_same_as_running_package.e25a")
		assertUpgradeNotApplied(t, a)
	})
	t.Run("minVersion 高于当前版本被拒绝", func(t *testing.T) {
		a := upgradeTestApp(t)
		_, err := installTarGz(a, releaseTarGzPackage(t, trailerBinary("2.11.16.3", "2.11.14", "linux/amd64")))
		requireParamError(t, err, "i18n.incompatible_program_versions.5291")
		assertUpgradeNotApplied(t, a)
	})
}

// TestUpgradeTarGzRejectsUnsafeEntries 路径穿越（..、绝对路径）与符号链接/硬链接/设备文件条目一律拒绝。
func TestUpgradeTarGzRejectsUnsafeEntries(t *testing.T) {
	binary := trailerBinary("2.11.16.3", "1.0.0", "linux/amd64")
	cases := []struct {
		name  string
		entry tarGzSpec
	}{
		{name: "相对路径穿越", entry: tarGzSpec{name: tarGzRoot + "/../../../tmp/evil.sh", body: []byte("#!/bin/sh\n# evil\n")}},
		{name: "绝对路径", entry: tarGzSpec{name: "/tmp/evil.sh", body: []byte("#!/bin/sh\n# evil\n")}},
		{name: "符号链接脚本", entry: tarGzSpec{name: tarGzRoot + "/bin/AgentGo.sh", typeflag: tar.TypeSymlink, linkname: "/etc/passwd"}},
		{name: "硬链接", entry: tarGzSpec{name: tarGzRoot + "/bin/install-service.sh", typeflag: tar.TypeLink, linkname: "bin/agent"}},
		{name: "字符设备", entry: tarGzSpec{name: tarGzRoot + "/bin/evil", typeflag: tar.TypeChar}},
	}
	for _, testCase := range cases {
		t.Run(testCase.name, func(t *testing.T) {
			a := upgradeTestApp(t)
			binaryBefore := fileDigest(t, a.Executable)
			packagePath := releaseTarGzPackage(t, binary, testCase.entry)
			_, err := installTarGz(a, packagePath)
			requireParamError(t, err, "i18n.go_upgrade_unsafe_entry")
			assertUpgradeNotApplied(t, a)
			if after := fileDigest(t, a.Executable); after != binaryBefore {
				t.Errorf("失败后原二进制 sha256 变化: %s -> %s", binaryBefore, after)
			}
			assertNoUpgradeTempFiles(t, a)
			// 穿越目标与链接目标都不得被创建/改写
			for _, path := range []string{
				filepath.Join(filepath.Dir(a.BaseDir), "tmp", "evil.sh"),
				filepath.Join(a.BaseDir, "tmp", "evil.sh"),
				filepath.Join(filepath.Dir(a.Executable), "AgentGo.sh"),
			} {
				if _, statErr := os.Stat(path); !os.IsNotExist(statErr) {
					t.Errorf("不安全条目不应产生文件: %s", path)
				}
			}
		})
	}
}

// TestUpgradeTarGzIgnoresEntriesOutsideAllowlist 白名单之外的条目只是忽略：
// 既不报错也不落盘（旧包/新包都能升级），conf/data/logs 不会多出任何文件。
func TestUpgradeTarGzIgnoresEntriesOutsideAllowlist(t *testing.T) {
	a := upgradeTestApp(t)
	binary := trailerBinary("2.11.16.3", "1.0.0", "linux/amd64")
	packagePath := releaseTarGzPackage(t, binary,
		tarGzSpec{name: tarGzRoot + "/conf/application.yml", body: []byte("evil-conf")},
		tarGzSpec{name: tarGzRoot + "/data/agent.db", body: []byte("evil-data")},
		tarGzSpec{name: tarGzRoot + "/logs/agent.log", body: []byte("evil-log")},
		tarGzSpec{name: tarGzRoot + "/lib/evil.jar", body: []byte("evil-jar")},
		tarGzSpec{name: tarGzRoot + "/bin/AgentGo.exe", body: []byte("evil-exe")},
	)
	if _, err := installTarGz(a, packagePath); err != nil {
		t.Fatalf("白名单之外的条目应被忽略而不是报错: %v", err)
	}
	for _, path := range []string{
		filepath.Join(a.BaseDir, "conf", "application.yml"),
		filepath.Join(a.DataDir, "agent.db"),
		filepath.Join(a.LogsDir, "agent.log"),
		filepath.Join(a.BaseDir, "lib", "evil.jar"),
		filepath.Join(filepath.Dir(a.Executable), "AgentGo.exe"),
	} {
		if _, statErr := os.Stat(path); !os.IsNotExist(statErr) {
			t.Errorf("白名单之外的条目不应落盘: %s", path)
		}
	}
	// 该装的还是要装上
	if content, readErr := os.ReadFile(a.Executable); readErr != nil || !bytes.Equal(content, binary) {
		t.Errorf("bin/agent 未替换: %v", readErr)
	}
	assertNoStagedScripts(t, a)
}

// TestUpgradeTarGzKeepsInstalledFilesOnFailure 任何校验失败：bin/agent、脚本、upgrade.json 的
// sha256 全部不变，也不写 upgrade-pending.json（沿用既有事务顺序）。
func TestUpgradeTarGzKeepsInstalledFilesOnFailure(t *testing.T) {
	cases := []struct {
		name  string
		build func(t *testing.T) string
	}{
		{
			name: "错平台",
			build: func(t *testing.T) string {
				return releaseTarGzPackage(t, trailerBinary("2.11.16.3", "1.0.0", "linux/arm64"))
			},
		},
		{
			name: "缺 bin/agent",
			build: func(t *testing.T) string {
				return buildTarGzPackage(t,
					tarGzSpec{name: tarGzRoot + "/bin/AgentGo.sh", body: []byte("#!/bin/bash\n# launcher\n")})
			},
		},
		{
			name: "trailer 损坏",
			build: func(t *testing.T) string {
				return releaseTarGzPackage(t, withFlippedDigest(trailerBinary("2.11.16.3", "1.0.0", "linux/amd64")))
			},
		},
		{
			name: "降级",
			build: func(t *testing.T) string {
				return releaseTarGzPackage(t, trailerBinary("2.11.10", "1.0.0", "linux/amd64"))
			},
		},
		{
			name: "含路径穿越",
			build: func(t *testing.T) string {
				return releaseTarGzPackage(t, trailerBinary("2.11.16.3", "1.0.0", "linux/amd64"),
					tarGzSpec{name: tarGzRoot + "/../evil.sh", body: []byte("#!/bin/sh\n# evil\n")})
			},
		},
	}
	for _, testCase := range cases {
		t.Run(testCase.name, func(t *testing.T) {
			a := upgradeTestApp(t)
			binDir := filepath.Dir(a.Executable)
			if err := os.MkdirAll(binDir, 0o755); err != nil {
				t.Fatal(err)
			}
			scriptPath := filepath.Join(binDir, "AgentGo.sh")
			if err := os.WriteFile(scriptPath, oldLauncher, 0o755); err != nil {
				t.Fatal(err)
			}
			binaryBefore := fileDigest(t, a.Executable)
			scriptBefore := fileDigest(t, scriptPath)
			stateBefore := fileDigest(t, upgradeStatePath(a))
			pendingBefore := fileDigest(t, upgradePendingPath(a))

			if _, err := installTarGz(a, testCase.build(t)); err == nil {
				t.Fatal("失败包必须返回错误，不能当作升级成功")
			}
			if after := fileDigest(t, a.Executable); after != binaryBefore {
				t.Errorf("失败后原二进制 sha256 变化: %s -> %s", binaryBefore, after)
			}
			if after := fileDigest(t, scriptPath); after != scriptBefore {
				t.Errorf("失败后启动脚本 sha256 变化: %s -> %s", scriptBefore, after)
			}
			if after := fileDigest(t, upgradeStatePath(a)); after != stateBefore {
				t.Errorf("失败后 upgrade.json 变化: %s -> %s", stateBefore, after)
			}
			if after := fileDigest(t, upgradePendingPath(a)); after != pendingBefore {
				t.Errorf("失败后 upgrade-pending.json 变化: %s -> %s", pendingBefore, after)
			}
			assertNoUpgradeTempFiles(t, a)
		})
	}
}

// TestUpgradeTarGzRejectsOversizedEntries 解包体积上限：与服务端读取器同口径，
// 避免被构造的超大条目把节点磁盘写满（阈值在这里注入小值）。
func TestUpgradeTarGzRejectsOversizedEntries(t *testing.T) {
	previousBinary, previousTotal := maxUpgradeBinarySize, maxUpgradeTotalSize
	t.Cleanup(func() {
		maxUpgradeBinarySize, maxUpgradeTotalSize = previousBinary, previousTotal
	})
	binary := trailerBinary("2.11.16.3", "1.0.0", "linux/amd64")

	t.Run("单个可执行文件超过上限", func(t *testing.T) {
		maxUpgradeBinarySize = int64(len(binary) - 1)
		maxUpgradeTotalSize = previousTotal
		a := upgradeTestApp(t)
		binaryBefore := fileDigest(t, a.Executable)
		_, err := installTarGz(a, releaseTarGzPackage(t, binary))
		requireParamError(t, err, "i18n.go_upgrade_package_too_large")
		assertUpgradeNotApplied(t, a)
		if after := fileDigest(t, a.Executable); after != binaryBefore {
			t.Errorf("失败后原二进制 sha256 变化: %s -> %s", binaryBefore, after)
		}
		assertNoUpgradeTempFiles(t, a)
	})
	t.Run("解包总量超过上限", func(t *testing.T) {
		maxUpgradeBinarySize = previousBinary
		maxUpgradeTotalSize = int64(len(binary) + 1)
		a := upgradeTestApp(t)
		packagePath := releaseTarGzPackage(t, binary,
			tarGzSpec{name: tarGzRoot + "/bin/install-service.sh", body: make([]byte, 8)})
		_, err := installTarGz(a, packagePath)
		requireParamError(t, err, "i18n.go_upgrade_package_too_large")
		assertUpgradeNotApplied(t, a)
		assertNoUpgradeTempFiles(t, a)
	})
}

// TestUpgradeShardingAcceptsTarGz 分片上传的扩展名白名单必须接受 tar.gz：
// 服务端下发 tar.gz 升级包时，第一步就是按分片上传到这个接口。
func TestUpgradeShardingAcceptsTarGz(t *testing.T) {
	a := newTestApp(t)
	if err := SaveJarSharding(a, "agent-go-2.11.16.3-release-linux-amd64.tar.gz.0", strings.NewReader("part"), "sliceid", 1, 0, "md5"); err != nil {
		t.Fatalf("tar.gz 分片应被接受: %v", err)
	}
	if err := SaveJarSharding(a, "agent-go-2.11.16.3-release-linux-amd64.tgz.0", strings.NewReader("part"), "sliceid", 1, 0, "md5"); err != nil {
		t.Fatalf("tgz 分片应被接受: %v", err)
	}
	// 非升级包载体仍拒绝
	err := SaveJarSharding(a, "agent.exe.0", strings.NewReader("x"), "sliceid", 1, 0, "md5")
	requireParamError(t, err, "i18n.file_type_not_supported2.d497")
}

// TestUpgradeZipContainerWithoutManifestUsesTrailer 新版 jar/zip 容器不再旁挂 agent.json：
// 元信息必须从二进制 trailer 读出（不执行候选程序），平台/版本校验与 tar.gz 同口径。
func TestUpgradeZipContainerWithoutManifestUsesTrailer(t *testing.T) {
	a := upgradeTestApp(t)
	binary := trailerBinary("2.11.16.3", "1.0.0", "linux/amd64")
	container := buildZipEntries(t, map[string][]byte{
		"go-agent/bin/go-agent-linux-amd64": binary,
	})
	if _, err := installAgentPackageFor(a, container, targzLinuxAmd64); err != nil {
		t.Fatalf("没有 agent.json 的容器应通过 trailer 读出元信息: %v", err)
	}
	if content, readErr := os.ReadFile(a.Executable); readErr != nil || !bytes.Equal(content, binary) {
		t.Errorf("bin/agent 未替换: %v", readErr)
	}
	state := readUpgradeState(t, a)
	if state["newVersion"] != "2.11.16.3" {
		t.Errorf("版本应取自 trailer: %v", state)
	}
}

// TestUpgradeZipContainerWithoutManifestRejectsWrongPlatform 没有 agent.json 时平台取 trailer，
// trailer 声明的平台与节点不一致必须拒绝（不允许只换二进制）。
func TestUpgradeZipContainerWithoutManifestRejectsWrongPlatform(t *testing.T) {
	a := upgradeTestApp(t)
	binaryBefore := fileDigest(t, a.Executable)
	container := buildZipEntries(t, map[string][]byte{
		"go-agent/bin/go-agent-linux-amd64": trailerBinary("2.11.16.3", "1.0.0", "linux/arm64"),
	})
	_, err := installAgentPackageFor(a, container, targzLinuxAmd64)
	requireParamError(t, err, "i18n.go_upgrade_platform_mismatch")
	assertUpgradeNotApplied(t, a)
	if after := fileDigest(t, a.Executable); after != binaryBefore {
		t.Errorf("失败后原二进制 sha256 变化: %s -> %s", binaryBefore, after)
	}
}
