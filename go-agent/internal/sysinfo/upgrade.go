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
	"archive/zip"
	"compress/gzip"
	"context"
	"crypto/md5"
	"crypto/sha256"
	"encoding/hex"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"os"
	"os/exec"
	"path"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"time"

	"github.com/dromara/Jpom/go-agent/internal/app"
	"github.com/dromara/Jpom/go-agent/internal/netx"
)

// 升级包校验/替换说明（与 Java 端 SystemUpdateController 的分片协议一致）：
//  1. upload-jar-sharding 按 sliceId 把分片存到 data/temp/<date>/slice/<sliceId>/items/；
//  2. upload-jar-sharding-merge 按分片扩展名序号合并、校验 md5；
//  3. Go 端升级包载体：发布包 tar.gz（<root>/bin/agent + 二进制 trailer 元信息）为默认载体；
//     zip/jar 为历史载体（jar 仅作运输容器，进入弃用期）。Java 的 Agent-*.jar 插件端升级包
//     无法直接使用，会返回明确的限制说明。

// SaveJarSharding 对应 /system/upload-jar-sharding 的分片保存逻辑。
func ValidateShardingMeta(fileSumMD5, sliceID string, totalSlice, nowSlice int) error {
	// 与 Java BaseJpomController.uploadSharding 的 Assert 顺序保持一致：
	// fileSumMd5 -> sliceId -> totalSlice -> nowSlice -> 范围。
	if strings.TrimSpace(fileSumMD5) == "" {
		return paramErr(405, "i18n.file_signature_info_not_found.83bf")
	}
	if strings.TrimSpace(sliceID) == "" {
		return paramErr(405, "i18n.no_shard_id_info.30f8")
	}
	if totalSlice <= 0 {
		return paramErr(405, "i18n.incomplete_upload_info_total_slice.7e85")
	}
	if nowSlice < 0 {
		return paramErr(405, "i18n.incomplete_upload_info_now_slice.34aa")
	}
	if totalSlice < nowSlice {
		return paramErr(405, "i18n.current_upload_chunk_info_incorrect.900e")
	}
	return nil
}

func SaveJarSharding(a *app.App, originalFilename string, content io.Reader, sliceID string, totalSlice, nowSlice int, fileSumMD5 string) error {
	if err := ValidateShardingMeta(fileSumMD5, sliceID, totalSlice, nowSlice); err != nil {
		return err
	}
	if strings.TrimSpace(originalFilename) == "" {
		return paramErr(405, "i18n.no_uploaded_file.07ef")
	}
	// Java 端把最后一段分片序号去掉后校验扩展名（jar/zip）。
	realName := originalFilename
	if index := strings.LastIndex(originalFilename, "."); index > 0 {
		realName = originalFilename[:index]
	}
	extName := strings.TrimPrefix(strings.ToLower(filepath.Ext(realName)), ".")
	// 只接受升级包载体：jar/zip（历史）与 tar.gz/tgz（发布包兼升级包）。
	// 复合扩展名（.tar.gz）按载体内核识别，不能用 filepath.Ext 取到 "gz" 就放行任意 .gz。
	if upgradePackageKind(realName) == "" {
		return paramErrAppend(405, "i18n.file_type_not_supported2.d497", extName)
	}
	// Java 的分片目录使用 AgentConfig.getFixedTempPathName()（data/temp，不含日期目录）。
	sliceDir := filepath.Join(a.TempRoot(), "slice", sliceID, "items")
	if err := os.MkdirAll(sliceDir, 0o755); err != nil {
		return fmt.Errorf("create sharding directory failed: %w", err)
	}
	target := filepath.Join(sliceDir, filepath.Base(originalFilename))
	output, err := os.Create(target)
	if err != nil {
		return fmt.Errorf("save sharding piece failed: %w", err)
	}
	defer func() { _ = output.Close() }()
	if _, err := io.Copy(output, content); err != nil {
		return fmt.Errorf("save sharding piece failed: %w", err)
	}
	return nil
}

// MergeJarSharding 对应 /system/upload-jar-sharding-merge。
func MergeJarSharding(a *app.App, sliceID string, totalSlice int, fileSumMD5 string) (string, error) {
	if strings.TrimSpace(fileSumMD5) == "" {
		return "", paramErr(405, "i18n.file_signature_info_not_found.83bf")
	}
	if strings.TrimSpace(sliceID) == "" {
		return "", paramErr(405, "i18n.no_shard_id_info.30f8")
	}
	if totalSlice <= 0 {
		return "", paramErr(405, "i18n.incomplete_upload_info_total_slice.7e85")
	}
	slicePath := filepath.Join(a.TempRoot(), "slice", sliceID)
	itemsDir := filepath.Join(slicePath, "items")
	entries, err := os.ReadDir(itemsDir)
	if err != nil {
		return "", paramErr(405, "i18n.file_upload_failure_due_to_missing_chunks.1865", 0, totalSlice)
	}
	names := make([]string, 0, len(entries))
	for _, entry := range entries {
		if entry.IsDir() {
			continue
		}
		names = append(names, entry.Name())
	}
	if len(names) != totalSlice {
		return "", paramErr(405, "i18n.file_upload_failure_due_to_missing_chunks.1865", len(names), totalSlice)
	}
	sort.SliceStable(names, func(i, j int) bool {
		return sliceIndex(names[i]) < sliceIndex(names[j])
	})
	baseName := names[0]
	if index := strings.LastIndex(baseName, "."); index > 0 {
		baseName = baseName[:index]
	}
	merged := filepath.Join(slicePath, baseName)
	output, err := os.Create(merged)
	if err != nil {
		return "", fmt.Errorf("create merged file failed: %w", err)
	}
	for _, name := range names {
		input, err := os.Open(filepath.Join(itemsDir, name))
		if err != nil {
			_ = output.Close()
			return "", fmt.Errorf("read sharding piece failed: %w", err)
		}
		_, copyErr := io.Copy(output, input)
		_ = input.Close()
		if copyErr != nil {
			_ = output.Close()
			return "", fmt.Errorf("merge sharding pieces failed: %w", copyErr)
		}
	}
	if err := output.Close(); err != nil {
		return "", err
	}
	_ = os.RemoveAll(itemsDir)
	newMD5, err := fileMD5(merged)
	if err != nil {
		return "", err
	}
	if !strings.EqualFold(newMD5, fileSumMD5) {
		a.Log().Warn("file merge mismatch", "file", merged, "md5", newMD5, "expect", fileSumMD5)
		return "", paramErr(405, "i18n.file_merge_error.f32f")
	}
	return installAgentPackage(a, merged)
}

func sliceIndex(name string) int {
	index := strings.LastIndex(name, ".")
	if index < 0 {
		return 0
	}
	value, err := strconv.Atoi(name[index+1:])
	if err != nil {
		return 0
	}
	return value
}

func fileMD5(path string) (string, error) {
	file, err := os.Open(path)
	if err != nil {
		return "", err
	}
	defer func() { _ = file.Close() }()
	hash := md5.New()
	if _, err := io.Copy(hash, file); err != nil {
		return "", err
	}
	return hex.EncodeToString(hash.Sum(nil)), nil
}

// installAgentPackage 校验并安装 Go 插件端升级包，返回给服务端的提示语。

// InstallUploadedPackage 是 ws.UpgradeHandler 的实现入口（/node_update 上传完成后调用）。
func InstallUploadedPackage(a *app.App, packagePath string) (string, error) {
	return installAgentPackage(a, packagePath)
}

// goAgentPackageInfo 描述升级容器 jar 内的 go-agent 元信息（与 Server 侧约定的容器格式）。
type goAgentPackageInfo struct {
	Version    string
	TimeStamp  string
	MinVersion string
	Platform   string
	SHA256     string
	File       *zip.File
	// Scripts 容器内携带的启动脚本（相对安装目录 -> zip 条目），只包含白名单内的路径
	Scripts map[string]*zip.File
	// ScriptSHA256 容器声明的脚本摘要（相对安装目录 -> sha256），旧包为空
	ScriptSHA256 map[string]string
}

// installAgentPackage 校验并安装 Go 插件端升级包，返回给服务端的提示语。
//
// 支持的载体（按扩展名分派到各自的包读取器）：
//
//	.tar.gz / .tgz  发布包兼升级包：<root>/bin/agent（Windows 为 bin/agent.exe）+ 白名单脚本，
//	                版本/平台等元信息写在二进制尾部 trailer 里；
//	.zip / .jar     jar 仅作为运输容器（进入弃用期）：
//	                  go-agent/agent.json                {version,timeStamp,minVersion,platform,sha256}
//	                  go-agent/bin/go-agent-<os>-<arch>  真正的可执行文件
//	                没有 agent.json 时读二进制 trailer；仍兼容 zip 内直接放
//	                agent / jpom-agent 可执行文件（执行 -version 读取版本）的旧格式。
func installAgentPackage(a *app.App, packagePath string) (string, error) {
	return installAgentPackageFor(a, packagePath, currentPlatform())
}

// installAgentPackageFor 以指定目标平台校验/安装升级包；正式流程始终使用
// runtime.GOOS/runtime.GOARCH，显式平台仅用于跨架构单测。
func installAgentPackageFor(a *app.App, packagePath string, target targetPlatform) (string, error) {
	plan, err := prepareAgentUpgrade(a, packagePath, target)
	if err != nil {
		return "", err
	}
	// 暂存文件只服务于本次替换：替换完成后立即清理，替换中途失败也必须清。
	// 候选二进制是整份安装包大小（约 10MB），留在 data/temp/<date>/ 会一直占着用户数据目录，
	// 升级次数多了就是持续增长（用户数据目录里只应留用户自己的东西）。
	defer cleanupStagedPackage(a, plan.binaryPath, plan.scripts)
	if err := replaceAgentBinary(a, plan.binaryPath, plan.version); err != nil {
		return "", err
	}
	// 二进制换完再换启动脚本：新版本的启停行为（脚本执行环境守卫、cgroup 自检）必须随升级生效，
	// 否则「升级了插件端但启动方式还是旧的」，下一次连带终止照样发生。
	if err := replaceUpgradeScripts(a, plan.scripts); err != nil {
		return "", err
	}
	recordUpgradedScripts(a, plan.scripts)
	restartAfterUpgrade(a, 2*time.Second)
	return UpgradeMessage, nil
}

// restartAfterUpgrade 是重启的注入点，便于单测完整验证“校验-替换-重启”链路
// 而不真的重启测试进程；正式流程固定调用 App.RestartAfter。
var restartAfterUpgrade = func(a *app.App, delay time.Duration) { a.RestartAfter(delay) }

// agentUpgradePlan 是已通过全部校验、等待替换的升级包。
type agentUpgradePlan struct {
	binaryPath string
	version    string
	// scripts 容器内携带的启动脚本（已解压到临时目录并校验），替换二进制后一起落盘
	scripts []upgradeScript
}

// upgradeScript 是一个待替换的启动脚本：安装目录内的固定相对路径 + 已校验的临时文件。
type upgradeScript struct {
	// target 相对插件端安装目录的固定路径（只可能是 upgradeScriptAllowlist 里的值）
	target string
	staged string
}

// upgradeScriptAllowlist 允许跟随升级包更新的启动脚本。
//
// 只认这张固定清单：升级包来自下载中心或用户上传，属于外部输入，不能让包内容决定写到磁盘的路径。
// 名单之外的文件一律忽略（不落盘、不报错，保证旧包/新包都能升级）。
var upgradeScriptAllowlist = []string{"bin/AgentGo.sh", "bin/install-service.sh", "bin/AgentGo.bat"}

// upgradePackageKind 返回升级包载体的归一化类型：targz / zip / jar，其它载体返回空串。
//
// 载体是升级链路上的唯一变点：tar.gz 是「发布包兼作升级包」的新载体，
// zip/jar 是历史载体（jar 仅作运输容器，进入弃用期）。业务流程只按类型分派，
// 不在校验逻辑里按扩展名分叉。
func upgradePackageKind(packagePath string) string {
	lower := strings.ToLower(strings.TrimSpace(packagePath))
	switch {
	case strings.HasSuffix(lower, ".tar.gz"), strings.HasSuffix(lower, ".tgz"):
		return "targz"
	case strings.HasSuffix(lower, ".zip"):
		return "zip"
	case strings.HasSuffix(lower, ".jar"):
		return "jar"
	}
	return ""
}

// prepareAgentUpgrade 执行升级包的全部校验（平台/版本/容器内文件精确定位/
// sha256/可执行文件 machine），只有全部通过才返回待替换二进制。
// 任何失败都不会改动当前二进制，也不会写 upgrade-pending.json（CONTRACT §3.4）。
func prepareAgentUpgrade(a *app.App, packagePath string, target targetPlatform) (*agentUpgradePlan, error) {
	switch upgradePackageKind(packagePath) {
	case "targz":
		return prepareTarGzUpgrade(a, packagePath, target)
	case "zip", "jar":
		return prepareZipUpgrade(a, packagePath, target)
	default:
		return nil, paramErr(405, "i18n.not_jpom_install_package.2cca")
	}
}

// prepareZipUpgrade 处理 zip/jar 载体：带 go-agent/agent.json 的历史容器，
// 或不带清单的容器（元信息在二进制 trailer 里，旧包是裸 agent/jpom-agent 二进制）。
func prepareZipUpgrade(a *app.App, packagePath string, target targetPlatform) (_ *agentUpgradePlan, err error) {
	ext := strings.ToLower(filepath.Ext(packagePath))
	reader, err := zip.OpenReader(packagePath)
	if err != nil {
		return nil, paramErr(405, "i18n.not_jpom_install_package.2cca")
	}
	defer func() { _ = reader.Close() }()
	var (
		entry      *zip.File
		version    string
		sha256     string
		binaryPath string
		pkgInfo    *goAgentPackageInfo
		scripts    []upgradeScript
	)
	// 校验没全部通过前绝不改动安装目录；失败时清掉临时文件（与 tar.gz 分支同口径）
	defer func() {
		if err != nil {
			cleanupStagedPackage(a, binaryPath, scripts)
		}
	}()
	if info := inspectGoAgentPackage(reader, target); info != nil {
		pkgInfo = info
		if err := checkPackageMetadata(a, info.Platform, info.MinVersion, target); err != nil {
			return nil, err
		}
		if info.File == nil {
			// CONTRACT §3.2：容器内必须精确存在当前平台可执行文件，禁止 fallback。
			return nil, paramErrAppend(405, "i18n.go_upgrade_missing_binary", " "+target.containerBinaryPath())
		}
		entry = info.File
		version = info.Version
		sha256 = info.SHA256
	} else {
		// 没有 agent.json：新版容器把元信息写在二进制 trailer 里（不再产出旁挂清单），
		// 历史包仍是裸 agent/jpom-agent 二进制，一并兼容。
		entry = findPlatformBinaryEntry(reader, target)
		if entry == nil {
			if ext == ".jar" {
				return nil, paramErr(405, javaPackageLimitMessage)
			}
			entry = findLegacyBinary(reader)
			if entry == nil {
				return nil, paramErr(405, javaPackageLimitMessage)
			}
		}
	}
	binaryPath, err = extractEntry(a, entry, target)
	if err != nil {
		return nil, err
	}
	if sha256 != "" {
		actual, err := fileSHA256(binaryPath)
		if err != nil {
			return nil, err
		}
		if !strings.EqualFold(actual, sha256) {
			return nil, paramErr(405, "i18n.go_upgrade_sha256_mismatch")
		}
	}
	if version == "" {
		// 优先用二进制 trailer 的版本（不执行候选程序），没有 trailer 才回退执行 -version。
		if trailer := binaryPackageMetadata(binaryPath); trailer != nil {
			version, err = trailerPackageVersion(a, binaryPath, trailer, target)
		} else {
			version, err = binaryVersion(a, binaryPath)
		}
		if err != nil {
			return nil, err
		}
	}
	if err := checkUpgradeVersion(a, version); err != nil {
		return nil, err
	}
	// 启动脚本随升级更新：只处理白名单内的条目，摘要不一致时整包拒绝（不做任何替换）
	scripts, err = extractUpgradeScripts(a, pkgInfo)
	if err != nil {
		return nil, err
	}
	return &agentUpgradePlan{binaryPath: binaryPath, version: version, scripts: scripts}, nil
}

// checkPackagePlatform 校验 agent.json.platform 与目标平台完全一致（大小写归一化）。
// platform 为空视为旧格式：仅允许 linux/amd64 节点（CONTRACT §3.1/§3.2）。
func checkPackagePlatform(packagePlatform string, target targetPlatform) error {
	if strings.TrimSpace(packagePlatform) == "" {
		if target.isLegacyLinuxAmd64() {
			return nil
		}
		// 旧格式容器缺少 platform：仅 linux/amd64 允许，其余平台给出明确提示。
		return paramErr(405, "i18n.go_upgrade_platform_mismatch", fmt.Sprintf("missing platform (expected %s)", target.String()))
	}
	if !platformEqual(packagePlatform, target.String()) {
		return paramErr(405, "i18n.go_upgrade_platform_mismatch", fmt.Sprintf("%s (expected %s)", packagePlatform, target.String()))
	}
	return nil
}

// checkPackageMetadata 校验升级包声明的平台与最低版本要求。
//
// agent.json（历史容器）与二进制 trailer（tar.gz / 新版容器）走同一口径：
// 平台必须与节点运行平台一致；当前版本低于包要求的 minVersion 时拒绝升级。
func checkPackageMetadata(a *app.App, packagePlatform, minVersion string, target targetPlatform) error {
	if err := checkPackagePlatform(packagePlatform, target); err != nil {
		return err
	}
	if minVersion != "" && compareVersion(a.Version, minVersion) < 0 {
		return paramErr(405, "i18n.incompatible_program_versions.5291", a.Version, minVersion)
	}
	return nil
}

// binaryPackageMetadata 读取已解压二进制的 trailer 元信息；没有合法 trailer 时返回 nil。
//
// 返回 nil 表示这是旧发布包（或 trailer 被篡改），调用方回退执行 "-version"。
func binaryPackageMetadata(binaryPath string) *AgentTrailer {
	trailer, err := ReadTrailer(binaryPath)
	if err != nil {
		return nil
	}
	return trailer
}

// trailerPackageVersion 校验 trailer 元信息并解析版本号：trailer 未写版本时回退执行 -version。
func trailerPackageVersion(a *app.App, binaryPath string, trailer *AgentTrailer, target targetPlatform) (string, error) {
	if err := checkPackageMetadata(a, trailer.Platform, trailer.MinVersion, target); err != nil {
		return "", err
	}
	if trailer.Version != "" {
		return trailer.Version, nil
	}
	return binaryVersion(a, binaryPath)
}

const javaPackageLimitMessage = "i18n.go_java_package_not_supported"

// prepareTarGzUpgrade 处理 .tar.gz/.tgz 载体：发布包同时就是在线升级包。
//
// 布局（与服务端校验口径一致）：
//
//	<root>/bin/agent                        必须且只有一个（Windows 为 bin/agent.exe）
//	<root>/bin/AgentGo.sh                   可选，白名单脚本
//	<root>/bin/install-service.sh           可选，白名单脚本
//	<root>/bin/AgentGo.bat                  可选，白名单脚本
//
// 其余条目（conf/data/logs 等）一律忽略：升级包是外部输入，绝不允许它决定写入磁盘的路径。
// 元信息取二进制 trailer（不执行候选程序），没有 trailer 的旧发布包回退执行 -version。
func prepareTarGzUpgrade(a *app.App, packagePath string, target targetPlatform) (plan *agentUpgradePlan, err error) {
	extracted, err := extractTarGzEntries(a, packagePath, target)
	if err != nil {
		return nil, err
	}
	// 校验没全部通过前绝不改动安装目录；失败时清掉临时文件，避免 data/temp 留残骸。
	defer func() {
		if err != nil {
			cleanupStagedPackage(a, extracted.binaryPath, extracted.scripts)
		}
	}()
	var version string
	if trailer := binaryPackageMetadata(extracted.binaryPath); trailer != nil {
		version, err = trailerPackageVersion(a, extracted.binaryPath, trailer, target)
	} else {
		// 没有 trailer（旧发布包或被篡改）：拿不到平台信息，按「无 platform」的既有口径
		// 只允许 linux/amd64，再回退执行 -version 读版本。
		if platformErr := checkPackagePlatform("", target); platformErr != nil {
			return nil, platformErr
		}
		version, err = binaryVersion(a, extracted.binaryPath)
	}
	if err != nil {
		return nil, err
	}
	if err := checkUpgradeVersion(a, version); err != nil {
		return nil, err
	}
	return &agentUpgradePlan{binaryPath: extracted.binaryPath, version: version, scripts: extracted.scripts}, nil
}

// tar.gz 升级包的解包体积上限：与服务端读取器（tar.gz 分支）保持一致，
// 避免被构造的超大条目当成「解压炸弹」把节点磁盘写满。变量形式便于单测注入小阈值。
var (
	maxUpgradeBinarySize int64 = 512 << 20
	maxUpgradeTotalSize  int64 = 2 << 30
)

// tarGzExtraction 是 tar.gz 升级包的解包结果：全部落在 data/temp，校验通过后才替换安装目录。
type tarGzExtraction struct {
	// binaryPath 是解压出来并已通过 machine 校验的候选可执行文件
	binaryPath string
	// scripts 是解压到临时目录的白名单启动脚本（替换二进制后一起落盘）
	scripts []upgradeScript
}

// extractTarGzEntries 流式解包 tar.gz 升级包，只把白名单条目写到临时目录。
//
// 安全约束（升级包来自下载中心或用户上传，属外部输入）：
//   - 条目名禁止绝对路径与 .. 组件；符号链接/硬链接/设备文件/命名管道直接拒绝；
//   - 只有 <root>/bin/agent（Windows 为 .exe）与三个白名单脚本会落盘；
//   - 顶层目录必须唯一，可执行文件必须恰好一个；其它条目（conf/data/logs 等）忽略。
func extractTarGzEntries(a *app.App, packagePath string, target targetPlatform) (result *tarGzExtraction, err error) {
	file, err := os.Open(packagePath)
	if err != nil {
		return nil, paramErr(405, "i18n.not_jpom_install_package.2cca")
	}
	defer func() { _ = file.Close() }()
	gzipReader, err := gzip.NewReader(file)
	if err != nil {
		return nil, paramErr(405, "i18n.not_jpom_install_package.2cca")
	}
	defer func() { _ = gzipReader.Close() }()
	if err = os.MkdirAll(a.TempPath(), 0o755); err != nil {
		return nil, err
	}
	result = &tarGzExtraction{binaryPath: filepath.Join(a.TempPath(), ".agent-upgrade-binary")}
	// 失败路径上 named result 会被置为 nil，清理用的路径必须先取出
	binaryPath := result.binaryPath
	staged := make([]string, 0, len(upgradeScriptAllowlist))
	defer func() {
		if err == nil {
			return
		}
		// 失败时清掉本次落盘的临时文件：失败包不能留下任何可被误用的半成品
		cleanupStagedFile(a, binaryPath)
		for _, stagedPath := range staged {
			cleanupStagedFile(a, stagedPath)
		}
	}()
	binaryRelative := "bin/" + target.packageBinaryName()
	scriptFiles := make(map[string]string, len(upgradeScriptAllowlist))
	root := ""
	binaryFound := false
	totalSize := int64(0)
	reader := tar.NewReader(gzipReader)
	for {
		header, nextErr := reader.Next()
		if nextErr == io.EOF {
			break
		}
		if nextErr != nil {
			return nil, paramErr(405, "i18n.not_jpom_install_package.2cca")
		}
		// 体积上限：先按头部声明的长度断言再落盘（与服务端读取器同口径）
		if header.Typeflag == tar.TypeReg || header.Typeflag == tar.TypeRegA {
			totalSize += header.Size
			if totalSize > maxUpgradeTotalSize {
				return nil, paramErr(405, "i18n.go_upgrade_package_too_large", header.Name)
			}
		}
		relative, entryRoot, classifyErr := classifyTarGzEntry(header, target)
		if classifyErr != nil {
			return nil, classifyErr
		}
		if relative == "" {
			// 白名单之外：忽略且绝不落盘
			continue
		}
		if root == "" {
			root = entryRoot
		} else if entryRoot != root {
			// 一个升级包只有一个顶层目录，出现第二个说明包结构不合法
			return nil, paramErr(405, "i18n.go_upgrade_invalid_layout", header.Name)
		}
		if relative == binaryRelative {
			if binaryFound {
				return nil, paramErr(405, "i18n.go_upgrade_multiple_binaries", header.Name)
			}
			if header.Size > maxUpgradeBinarySize {
				return nil, paramErr(405, "i18n.go_upgrade_package_too_large", header.Name)
			}
			if writeErr := writeTarEntryTo(reader, result.binaryPath); writeErr != nil {
				return nil, writeErr
			}
			if chmodErr := os.Chmod(result.binaryPath, 0o755); chmodErr != nil {
				return nil, chmodErr
			}
			binaryFound = true
			continue
		}
		stagedPath := filepath.Join(a.TempPath(), ".agent-upgrade-script-"+strings.ReplaceAll(relative, "/", "_"))
		if writeErr := writeTarEntryTo(reader, stagedPath); writeErr != nil {
			return nil, writeErr
		}
		staged = append(staged, stagedPath)
		scriptFiles[relative] = stagedPath
	}
	if !binaryFound {
		return nil, paramErrAppend(405, "i18n.go_upgrade_missing_binary", " <root>/"+binaryRelative)
	}
	if err = verifyExecutableFor(result.binaryPath, target); err != nil {
		return nil, err
	}
	// 按白名单顺序组装脚本，顺序与原 zip 分支一致
	for _, name := range upgradeScriptAllowlist {
		stagedPath, ok := scriptFiles[name]
		if !ok {
			continue
		}
		result.scripts = append(result.scripts, upgradeScript{target: name, staged: stagedPath})
	}
	return result, nil
}

// classifyTarGzEntry 校验条目安全性并归类：返回相对 <root> 的白名单路径（空表示忽略）与顶层目录名。
//
// 绝对路径、.. 组件、符号链接/硬链接/设备文件一律拒绝（路径穿越的常见载体）；
// 目录条目只校验名字，不落盘。
func classifyTarGzEntry(header *tar.Header, target targetPlatform) (relative, root string, err error) {
	name := normalizeArchivePath(header.Name)
	if name == "" {
		return "", "", nil
	}
	if !isSafeArchivePath(name) {
		return "", "", paramErr(405, "i18n.go_upgrade_unsafe_entry", header.Name)
	}
	switch header.Typeflag {
	case tar.TypeReg, tar.TypeRegA:
	case tar.TypeDir:
		return "", "", nil
	default:
		// 符号链接/硬链接/设备文件/FIFO：升级包不需要，直接拒绝
		return "", "", paramErr(405, "i18n.go_upgrade_unsafe_entry", header.Name)
	}
	parts := strings.Split(name, "/")
	if len(parts) != 3 || parts[1] != "bin" {
		// 白名单之外的结构（conf/data/logs、更深目录等）一律忽略
		return "", "", nil
	}
	relative = "bin/" + parts[2]
	if parts[2] != target.packageBinaryName() && !isUpgradeScriptPath(relative) {
		return "", "", nil
	}
	return relative, parts[0], nil
}

// normalizeArchivePath 归一化归档条目名：统一分隔符、去掉 ./ 前缀与结尾的 /。
func normalizeArchivePath(name string) string {
	name = strings.ReplaceAll(name, "\\", "/")
	for strings.HasPrefix(name, "./") {
		name = name[2:]
	}
	return strings.TrimSuffix(name, "/")
}

// isSafeArchivePath 拒绝绝对路径（POSIX 或 Windows 盘符）与包含 .. 组件的条目名。
func isSafeArchivePath(name string) bool {
	if strings.HasPrefix(name, "/") {
		return false
	}
	if len(name) >= 2 && name[1] == ':' {
		return false
	}
	for _, part := range strings.Split(name, "/") {
		if part == ".." {
			return false
		}
	}
	return true
}

// writeTarEntryTo 把 tar 条目内容流式写成文件。
func writeTarEntryTo(reader io.Reader, path string) error {
	output, err := os.Create(path)
	if err != nil {
		return err
	}
	if _, err := io.Copy(output, reader); err != nil {
		_ = output.Close()
		return err
	}
	if err := output.Sync(); err != nil {
		_ = output.Close()
		return err
	}
	return output.Close()
}

// findPlatformBinaryEntry 在 zip 内精确定位当前平台可执行文件（go-agent/bin/go-agent-<os>-<arch>）。
//
// 没有 agent.json 的新版容器仍按同一路径约定携带可执行文件，绝不 fallback 到任意其它文件。
func findPlatformBinaryEntry(reader *zip.ReadCloser, target targetPlatform) *zip.File {
	expected := strings.ToLower(target.containerBinaryPath())
	for _, file := range reader.File {
		name := strings.ToLower(strings.TrimPrefix(file.Name, "./"))
		if file.FileInfo().IsDir() || strings.Contains(name, "..") {
			continue
		}
		if name == expected {
			return file
		}
	}
	return nil
}

// inspectGoAgentPackage 读取 go-agent/agent.json 并精确定位目标平台的可执行文件。
//
// CONTRACT §3.2：容器内必须存在 go-agent/bin/go-agent-<os>-<arch>
// （windows 为 go-agent-<os>-<arch>.exe），不存在时 File 为 nil，由调用方返回 405；
// 这里绝不 fallback 到 go-agent/ 下的任意其他文件。
func inspectGoAgentPackage(reader *zip.ReadCloser, target targetPlatform) *goAgentPackageInfo {
	var manifestFile *zip.File
	for _, file := range reader.File {
		name := strings.ToLower(strings.TrimPrefix(file.Name, "./"))
		if file.FileInfo().IsDir() || strings.Contains(name, "..") {
			continue
		}
		if name == "go-agent/agent.json" {
			manifestFile = file
		}
	}
	if manifestFile == nil {
		return nil
	}
	source, err := manifestFile.Open()
	if err != nil {
		return nil
	}
	data, err := io.ReadAll(source)
	_ = source.Close()
	if err != nil {
		return nil
	}
	var meta map[string]any
	if jsonUnmarshal(data, &meta) != nil {
		return nil
	}
	info := &goAgentPackageInfo{
		Version:      strings.TrimSpace(toString(meta["version"])),
		TimeStamp:    strings.TrimSpace(toString(meta["timeStamp"])),
		MinVersion:   strings.TrimSpace(toString(meta["minVersion"])),
		Platform:     strings.TrimSpace(toString(meta["platform"])),
		SHA256:       strings.ToLower(strings.TrimSpace(toString(meta["sha256"]))),
		Scripts:      map[string]*zip.File{},
		ScriptSHA256: map[string]string{},
	}
	// files 声明容器内附带的启动脚本摘要（只增字段：旧包没有该键时按「不校验摘要」处理）
	if files, ok := meta["files"].(map[string]any); ok {
		for name, value := range files {
			key := strings.TrimSpace(name)
			if !isUpgradeScriptPath(key) {
				continue
			}
			info.ScriptSHA256[key] = strings.ToLower(strings.TrimSpace(toString(value)))
		}
	}
	expected := strings.ToLower(target.containerBinaryPath())
	for _, file := range reader.File {
		name := strings.ToLower(strings.TrimPrefix(file.Name, "./"))
		if file.FileInfo().IsDir() || strings.Contains(name, "..") {
			continue
		}
		if name == expected {
			info.File = file
			break
		}
	}
	// 启动脚本：只认白名单内的固定相对路径（go-agent/bin/<name>），其余条目一律忽略
	for _, file := range reader.File {
		name := strings.TrimPrefix(file.Name, "./")
		if file.FileInfo().IsDir() || strings.Contains(name, "..") {
			continue
		}
		relative := strings.TrimPrefix(name, "go-agent/")
		if relative == name || !isUpgradeScriptPath(relative) {
			continue
		}
		info.Scripts[relative] = file
	}
	return info
}

// isUpgradeScriptPath 判断相对路径是否在白名单内（大小写敏感，避免 bin/agentgo.sh 之类绕过）。
func isUpgradeScriptPath(relative string) bool {
	for _, allowed := range upgradeScriptAllowlist {
		if relative == allowed {
			return true
		}
	}
	return false
}

// findLegacyBinary 兼容旧 zip：直接查找 agent / jpom-agent 可执行文件。
func findLegacyBinary(reader *zip.ReadCloser) *zip.File {
	for _, file := range reader.File {
		if file.FileInfo().IsDir() {
			continue
		}
		name := strings.ToLower(strings.TrimPrefix(file.Name, "./"))
		if strings.Contains(name, "..") {
			continue
		}
		base := strings.ToLower(filepath.Base(name))
		if base == "agent" || base == "jpom-agent" || strings.HasPrefix(base, "jpom-agent-") {
			return file
		}
	}
	return nil
}

// extractEntry 把 zip 条目解压到临时目录并校验可执行文件头（OS magic + 架构 machine）。
func extractEntry(a *app.App, entry *zip.File, target targetPlatform) (string, error) {
	if entry == nil {
		return "", paramErr(405, javaPackageLimitMessage)
	}
	if err := os.MkdirAll(a.TempPath(), 0o755); err != nil {
		return "", err
	}
	binaryPath := filepath.Join(a.TempPath(), ".agent-upgrade-binary")
	output, err := os.Create(binaryPath)
	if err != nil {
		return "", err
	}
	source, err := entry.Open()
	if err != nil {
		_ = output.Close()
		return "", err
	}
	_, copyErr := io.Copy(output, source)
	_ = source.Close()
	if copyErr != nil {
		_ = output.Close()
		return "", copyErr
	}
	if err := output.Sync(); err != nil {
		_ = output.Close()
		return "", err
	}
	if err := output.Close(); err != nil {
		return "", err
	}
	if err := os.Chmod(binaryPath, 0o755); err != nil {
		return "", err
	}
	if err := verifyExecutableFor(binaryPath, target); err != nil {
		return "", err
	}
	return binaryPath, nil
}

// extractUpgradeScripts 把容器内白名单脚本解压到临时目录，并按容器声明的摘要校验。
//
// 摘要校验失败直接返回错误：升级包要么整体可信、要么整体不可信，不能出现「二进制换了、脚本没换」的半升级。
func extractUpgradeScripts(a *app.App, info *goAgentPackageInfo) ([]upgradeScript, error) {
	if info == nil || len(info.Scripts) == 0 {
		return nil, nil
	}
	if err := os.MkdirAll(a.TempPath(), 0o755); err != nil {
		return nil, err
	}
	var scripts []upgradeScript
	for _, name := range upgradeScriptAllowlist {
		entry := info.Scripts[name]
		if entry == nil {
			continue
		}
		staged := filepath.Join(a.TempPath(), ".agent-upgrade-script-"+strings.ReplaceAll(name, "/", "_"))
		if err := writeZipEntryTo(entry, staged); err != nil {
			return nil, err
		}
		if expected := info.ScriptSHA256[name]; expected != "" {
			actual, err := fileSHA256(staged)
			if err != nil {
				return nil, err
			}
			if !strings.EqualFold(actual, expected) {
				return nil, paramErr(405, "i18n.go_upgrade_script_sha256_mismatch.6d0a", name)
			}
		}
		scripts = append(scripts, upgradeScript{target: name, staged: staged})
	}
	return scripts, nil
}

// writeZipEntryTo 把 zip 条目写成文件（不带可执行校验，脚本用途）。
func writeZipEntryTo(entry *zip.File, path string) error {
	source, err := entry.Open()
	if err != nil {
		return err
	}
	defer func() { _ = source.Close() }()
	output, err := os.Create(path)
	if err != nil {
		return err
	}
	if _, err := io.Copy(output, source); err != nil {
		_ = output.Close()
		return err
	}
	if err := output.Sync(); err != nil {
		_ = output.Close()
		return err
	}
	return output.Close()
}

// appliedUpgradeScript 记录一个已经原子替换成功的脚本：target 的旧内容在 backup（空表示原本不存在）。
type appliedUpgradeScript struct {
	target string
	backup string
}

// replaceUpgradeScripts 替换安装目录内的启动脚本，旧脚本按时间戳备份到 oldJars。
//
// 原子性：每个脚本先写到目标同目录的 <name>.tmp-<stamp>、落盘后 Sync，再 os.Rename 覆盖正式文件名。
// 于是进程（或整机）在写到一半时中断，正式脚本仍是完整的旧内容，不会出现「二进制已换、脚本截断」。
// 任一脚本替换失败时，把本次已经替换的脚本按备份恢复（原本不存在的直接删除）并返回错误：
// 要么整套脚本都换，要么一个都不换。
func replaceUpgradeScripts(a *app.App, scripts []upgradeScript) error {
	if len(scripts) == 0 {
		return nil
	}
	binDir := filepath.Dir(a.Executable)
	oldJars := a.OldJarsPath()
	if err := os.MkdirAll(oldJars, 0o755); err != nil {
		return err
	}
	stamp := time.Now().Format("20060102150405")
	applied := make([]appliedUpgradeScript, 0, len(scripts))
	for _, script := range scripts {
		target := filepath.Join(binDir, filepath.Base(script.target))
		backup := ""
		if existing, err := os.Stat(target); err == nil && !existing.IsDir() {
			backup = filepath.Join(oldJars, fmt.Sprintf("%s-%s", filepath.Base(script.target), stamp))
			if err := copyFile(target, backup); err != nil {
				a.Log().Warn("backup launch script failed", "script", target, "error", err)
				backup = ""
			} else {
				_ = syncFile(backup)
			}
		}
		if err := replaceFileAtomic(script.staged, target, stamp, scriptFileMode(target)); err != nil {
			// 回滚已经替换过的脚本，避免「第一个换了、第二个失败」留下半套启动脚本
			rollbackErr := restoreUpgradeScripts(applied)
			cleanupStagedScripts(a, scripts)
			if rollbackErr != nil {
				return fmt.Errorf("replace launch script failed: %w (rollback replaced scripts failed: %v)", err, rollbackErr)
			}
			return fmt.Errorf("replace launch script failed: %w", err)
		}
		applied = append(applied, appliedUpgradeScript{target: target, backup: backup})
		a.Log().Info("agent launch script updated by upgrade package", "script", target)
	}
	cleanupStagedScripts(a, scripts)
	return nil
}

// scriptFileMode 启动脚本的目标权限：Windows 批处理 0644，其余 0755。
func scriptFileMode(target string) os.FileMode {
	if strings.HasSuffix(strings.ToLower(target), ".bat") {
		return 0o644
	}
	return 0o755
}

// replaceFileAtomic 把 source 原子地替换到 target：同目录暂存 + Sync + chmod + os.Rename。
//
// 暂存文件必须落在 target 同目录（同一文件系统），os.Rename 才是原子的；
// 失败时清理暂存文件，正式文件保持原样。
func replaceFileAtomic(source, target, stamp string, mode os.FileMode) (err error) {
	staged := fmt.Sprintf("%s.tmp-%s", target, stamp)
	_ = os.Remove(staged)
	defer func() {
		if err != nil {
			_ = os.Remove(staged)
		}
	}()
	if err = copyFile(source, staged); err != nil {
		return err
	}
	if err = syncFile(staged); err != nil {
		return err
	}
	if err = os.Chmod(staged, mode); err != nil {
		return err
	}
	if err = os.Rename(staged, target); err != nil {
		return err
	}
	syncDir(filepath.Dir(target))
	return nil
}

// restoreUpgradeScripts 按备份逆序恢复已经替换的脚本（没有备份的直接删除）。
func restoreUpgradeScripts(applied []appliedUpgradeScript) error {
	var firstErr error
	record := func(err error) {
		if err != nil && firstErr == nil {
			firstErr = err
		}
	}
	for index := len(applied) - 1; index >= 0; index-- {
		item := applied[index]
		if item.backup == "" {
			if err := os.Remove(item.target); err != nil && !os.IsNotExist(err) {
				record(err)
			}
			continue
		}
		record(replaceFileAtomic(item.backup, item.target, "rollback", scriptFileMode(item.target)))
	}
	return firstErr
}

// stagedUpgradePrefix 是本次升级在 data/temp 下的暂存文件名前缀（候选二进制与启动脚本）。
const stagedUpgradePrefix = ".agent-upgrade-"

// cleanupStagedPackage 删除本次升级落在 data/temp 的暂存文件（候选二进制 + 白名单启动脚本）。
//
// 成功与失败路径都要调用：暂存文件只服务于本次替换，留在 data/temp/<date>/ 会一直占着
// 用户数据目录（候选二进制约 10MB），升级次数多了就是持续增长。
func cleanupStagedPackage(a *app.App, binaryPath string, scripts []upgradeScript) {
	cleanupStagedFile(a, binaryPath)
	cleanupStagedScripts(a, scripts)
}

// cleanupStagedScripts 删除 data/temp 下本次升级的 .agent-upgrade-script-* 暂存文件。
func cleanupStagedScripts(a *app.App, scripts []upgradeScript) {
	for _, script := range scripts {
		cleanupStagedFile(a, script.staged)
	}
}

// cleanupStagedFile 只删除 data/temp 当天目录内、文件名带升级暂存前缀的文件。
//
// 升级包来自外部输入，清理动作不能因为任何路径异常删到 data/ 下的用户数据：
// 前缀之外的东西（分片上传目录 slice/、下载的升级包、用户自己的文件）一律不动。
func cleanupStagedFile(a *app.App, path string) {
	if strings.TrimSpace(path) == "" {
		return
	}
	if filepath.Dir(path) != filepath.Clean(a.TempPath()) {
		return
	}
	if !strings.HasPrefix(filepath.Base(path), stagedUpgradePrefix) {
		return
	}
	_ = os.Remove(path)
}

// syncFile 把文件内容刷到磁盘（替换脚本前必须落盘，否则掉电后 rename 出来的可能是空文件）。
func syncFile(path string) error {
	file, err := os.OpenFile(path, os.O_RDWR, 0)
	if err != nil {
		return err
	}
	defer func() { _ = file.Close() }()
	return file.Sync()
}

// syncDir 同步目录项，确保 rename 结果本身落盘。
// 部分文件系统/平台不允许对目录 fsync，失败时忽略（此时 rename 已成功，最坏只影响掉电一致性）。
func syncDir(dir string) {
	handle, err := os.Open(dir)
	if err != nil {
		return
	}
	defer func() { _ = handle.Close() }()
	_ = handle.Sync()
}

// recordUpgradedScripts 把本次随包更新的脚本记进 upgrade.json，便于事后核对「升级到底改了什么」。
func recordUpgradedScripts(a *app.App, scripts []upgradeScript) {
	if len(scripts) == 0 {
		return
	}
	upgradeFile := filepath.Join(a.RunDir, "upgrade.json")
	content, err := os.ReadFile(upgradeFile)
	if err != nil {
		return
	}
	var info map[string]any
	if jsonUnmarshal(content, &info) != nil {
		return
	}
	names := make([]string, 0, len(scripts))
	for _, script := range scripts {
		names = append(names, script.target)
	}
	info["scripts"] = names
	_ = writeJSONAtomic(upgradeFile, info)
}

// fileSHA256 计算文件 sha256（小写 hex）。
func fileSHA256(path string) (string, error) {
	file, err := os.Open(path)
	if err != nil {
		return "", err
	}
	defer func() { _ = file.Close() }()
	hash := sha256.New()
	if _, err := io.Copy(hash, file); err != nil {
		return "", err
	}
	return hex.EncodeToString(hash.Sum(nil)), nil
}

// binaryVersion 执行可执行文件的 -version 参数读取版本号。
func binaryVersion(a *app.App, path string) (string, error) {
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	output, err := exec.CommandContext(ctx, path, "-version").Output()
	if err != nil {
		return "", paramErr(405, "i18n.go_upgrade_read_version_failed", err.Error())
	}
	version := strings.TrimSpace(strings.SplitN(strings.TrimSpace(string(output)), "\n", 2)[0])
	if version == "" || len(version) > 64 {
		return "", paramErr(405, "i18n.go_upgrade_invalid_version")
	}
	a.Log().Info("parse upgrade package version", "version", version)
	return version, nil
}

// checkUpgradeVersion 与 Java checkJpomJar 的版本检查语义保持一致。
func checkUpgradeVersion(a *app.App, version string) error {
	if version == a.Version {
		return paramErr(405, "i18n.new_package_same_as_running_package.e25a")
	}
	if !a.Config.Jpom.System.AllowedDowngrade && compareVersion(version, a.Version) < 0 {
		return paramErr(405, "i18n.online_upgrade_cannot_downgrade.d419")
	}
	return nil
}

// replaceAgentBinary 备份旧二进制并用新二进制替换自身，同时写入 upgrade.json/run.bin。
func replaceAgentBinary(a *app.App, newBinary, version string) error {
	runDir := a.RunDir
	if err := os.MkdirAll(runDir, 0o755); err != nil {
		return err
	}
	oldJars := a.OldJarsPath()
	if err := os.MkdirAll(oldJars, 0o755); err != nil {
		return err
	}
	backupName := fmt.Sprintf("%s-%s-%s", filepath.Base(a.Executable), a.Version,
		time.Now().Format("20060102150405"))
	backupPath := filepath.Join(oldJars, backupName)
	if err := copyFile(a.Executable, backupPath); err != nil {
		a.Log().Warn("backup current executable failed", "error", err)
	}
	staged := a.Executable + ".upgrade"
	if err := copyFile(newBinary, staged); err != nil {
		return fmt.Errorf("write new version file failed: %w", err)
	}
	if err := os.Chmod(staged, 0o755); err != nil {
		return err
	}
	if err := replaceExecutable(staged, a.Executable); err != nil {
		return fmt.Errorf("replace executable failed: %w", err)
	}
	upgradeCount := 0
	upgradeFile := filepath.Join(runDir, "upgrade.json")
	if content, err := os.ReadFile(upgradeFile); err == nil {
		var existing map[string]any
		if jsonUnmarshal(content, &existing) == nil {
			if count, ok := existing["upgradeCount"]; ok {
				upgradeCount = int(toInt64(count))
			}
		}
	}
	upgradeCount++
	upgradeInfo := map[string]any{
		"beforeJar":     backupName,
		"newJar":        filepath.Base(a.Executable),
		"beforeVersion": a.Version,
		"newVersion":    version,
		"updateTime":    time.Now().Format("2006-01-02 15:04:05"),
		"upgradeCount":  upgradeCount,
		"status":        "installed",
	}
	_ = writeJSONAtomic(upgradeFile, upgradeInfo)
	_ = os.WriteFile(filepath.Join(runDir, "run.bin"), []byte(filepath.Base(a.Executable)), 0o644)
	// G7：写升级待确认标记；重启后健康检查通过才删除，启动失败则自动回滚。
	pending := &upgradePending{
		BeforeJar:     backupName,
		BeforeVersion: a.Version,
		NewVersion:    version,
		UpdateTime:    time.Now().Format("2006-01-02 15:04:05"),
	}
	if err := writeUpgradePending(a, pending); err != nil {
		a.Log().Warn("write upgrade pending marker failed; automatic rollback is unavailable", "error", err)
	}
	cleanOldJars(oldJars, a.Config.Jpom.System.OldJarsCount)
	a.Log().Info("agent upgrade package installed", "version", version, "backup", backupPath)
	return nil
}

// cleanOldJars 按 jpom.system.old-jars-count 保留旧版本文件个数。
func cleanOldJars(dir string, keep int) {
	if keep <= 0 {
		return
	}
	entries, err := os.ReadDir(dir)
	if err != nil {
		return
	}
	type fileInfo struct {
		name    string
		modTime time.Time
	}
	files := make([]fileInfo, 0, len(entries))
	for _, entry := range entries {
		info, err := entry.Info()
		if err != nil || info.IsDir() {
			continue
		}
		files = append(files, fileInfo{name: entry.Name(), modTime: info.ModTime()})
	}
	sort.SliceStable(files, func(i, j int) bool { return files[i].modTime.After(files[j].modTime) })
	for index, file := range files {
		if index < keep {
			continue
		}
		_ = os.Remove(filepath.Join(dir, file.name))
	}
}

// RemoteUpgrade 对应 /system/remote_upgrade.json（节点“远程升级”）。
//
// 从 RemoteVersion.agentUrl 推导“同版本 + 当前平台”的 Go 升级容器 URL：
//
//	<agentUrl 所在目录>/agent-go-<version>-upgrade-<os>-<arch>.jar
//
// linux/amd64 额外回退兼容别名 agent-go-<version>-upgrade.jar（旧命名）。
// 不再直接下载 agentUrl：那是 Java Agent 包，Go 插件端无法使用（CONTRACT §5.15）。
func RemoteUpgrade(a *app.App) (string, error) {
	// 远端版本信息带刷新语义：在线刷新失败自动重试，仍失败回退本机缓存（与 Java 端同口径）
	remote, err := ResolveRemoteInfo(a)
	if err != nil || remote == nil {
		if err != nil {
			a.Log().Warn("resolve remote version info failed", "error", err)
		}
		return "", paramErr(405, "i18n.remote_version_unavailable.b7e1")
	}
	agentURL := strings.TrimSpace(toString(remote["agentUrl"]))
	if agentURL == "" {
		return "", paramErr(405, "i18n.new_version_exists_download_unavailable.4ba7")
	}
	platform := currentPlatform()
	urls, err := goUpgradeContainerURLs(agentURL, toString(remote["tagName"]), platform)
	if err != nil {
		return "", err
	}
	targetFile := filepath.Join(a.TempPath(), "remote-upgrade-"+platform.GOOS+"-"+platform.GOARCH+".jar")
	// 下载的升级容器只服务于本次安装：下载失败（可能是半截文件）与安装结束后都清掉，
	// 避免在 data/temp/<date>/ 留下几 MB 的运输容器。
	defer func() { _ = os.Remove(targetFile) }()
	var lastErr error
	for _, upgradeURL := range urls {
		a.Log().Info("download go agent upgrade container", "url", upgradeURL)
		status, downloadErr := downloadPackageFile(a.UserAgent(), upgradeURL, targetFile)
		if downloadErr == nil {
			return installAgentPackage(a, targetFile)
		}
		lastErr = downloadErr
		// 仅“文件不存在/被拒绝”时尝试兼容别名；其他错误（网络/写盘）直接返回。
		if status != http.StatusNotFound && status != http.StatusForbidden {
			return "", downloadErr
		}
	}
	if lastErr == nil {
		lastErr = paramErr(405, "i18n.new_version_exists_download_unavailable.4ba7")
	}
	return "", lastErr
}

// goUpgradeContainerURLs 按 RemoteVersion.agentUrl 推导当前平台的 Go 升级容器 URL。
// 返回顺序：精确平台容器 -> linux/amd64 兼容别名（仅 linux/amd64）。
func goUpgradeContainerURLs(agentURL, tagName string, target targetPlatform) ([]string, error) {
	parsed, err := url.Parse(strings.TrimSpace(agentURL))
	if err != nil || parsed.Scheme == "" || parsed.Host == "" {
		return nil, paramErr(405, "i18n.new_version_exists_download_unavailable.4ba7")
	}
	version := agentVersionFromURL(parsed.Path)
	if version == "" {
		version = strings.TrimPrefix(strings.TrimSpace(tagName), "v")
	}
	if version == "" {
		return nil, paramErr(405, "i18n.new_version_exists_download_unavailable.4ba7")
	}
	base := *parsed
	base.Path = path.Dir(parsed.Path)
	base.RawPath = ""
	base.RawQuery = ""
	base.Fragment = ""
	baseURL := strings.TrimSuffix(base.String(), "/")
	urls := []string{baseURL + "/agent-go-" + version + "-upgrade-" + target.GOOS + "-" + target.GOARCH + ".jar"}
	if target.isLegacyLinuxAmd64() {
		urls = append(urls, baseURL+"/agent-go-"+version+"-upgrade.jar")
	}
	return urls, nil
}

// agentVersionFromURL 从 agent-<version>-release.zip 之类的文件名解析版本号。
func agentVersionFromURL(urlPath string) string {
	name := path.Base(urlPath)
	name = strings.TrimPrefix(name, "agent-")
	index := strings.Index(name, "-release.")
	if index <= 0 {
		return ""
	}
	return name[:index]
}

// downloadPackageFile 下载升级包并返回 HTTP 状态码（0 表示未收到响应）。
func downloadPackageFile(userAgent, url, target string) (int, error) {
	client := netx.Client(userAgent, 10*time.Minute)
	response, err := client.Get(url)
	if err != nil {
		return 0, paramErr(405, "i18n.go_upgrade_download_failed", err.Error())
	}
	defer func() { _ = response.Body.Close() }()
	if response.StatusCode != http.StatusOK {
		if response.StatusCode == http.StatusForbidden {
			return response.StatusCode, paramErr(405, "i18n.go_upgrade_download_forbidden")
		}
		return response.StatusCode, paramErr(405, "i18n.go_upgrade_download_failed", fmt.Sprintf("HTTP %d", response.StatusCode))
	}
	if err := os.MkdirAll(filepath.Dir(target), 0o755); err != nil {
		return response.StatusCode, err
	}
	output, err := os.Create(target)
	if err != nil {
		return response.StatusCode, err
	}
	defer func() { _ = output.Close() }()
	if _, err := io.Copy(output, response.Body); err != nil {
		return response.StatusCode, err
	}
	return response.StatusCode, output.Sync()
}
