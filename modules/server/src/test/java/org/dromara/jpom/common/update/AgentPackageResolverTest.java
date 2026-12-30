/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.common.update;

import com.alibaba.fastjson2.JSONObject;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 节点在线升级：引擎判定、升级包解析、下载地址推导与版本/降级/最低兼容校验的回归用例。
 *
 * @author jpom
 */
public class AgentPackageResolverTest {

    /**
     * 测试用 trailer magic（与三端契约一致，16 字节 ASCII）
     */
    private static final String TRAILER_MAGIC = "JPOMAGENTMETA001";
    /**
     * 测试用构建时间（trailer buildTime）
     */
    private static final String BUILD_TIME = "2026-12-13T02:00:00Z";

    @TempDir
    Path tempDir;

    // ------------------------------------------------------------------
    // 1. 引擎判定（manifest.engine 优先，旧版 Go 端 jarFile 兜底）
    // ------------------------------------------------------------------

    @Test
    public void resolveEngineByManifestEngine() {
        JSONObject goInfo = info(new JSONObject(), "go", "/opt/jpom/lib/agent");
        assertEquals(AgentEngine.GO, AgentPackageResolver.resolveEngine(goInfo));

        JSONObject javaInfo = info(new JSONObject(), "java", "/opt/jpom/lib/Agent-2.11.13.jar");
        assertEquals(AgentEngine.JAVA, AgentPackageResolver.resolveEngine(javaInfo));

        // 大小写不敏感，未知值按 Java 处理（保持旧行为）
        assertEquals(AgentEngine.GO, AgentPackageResolver.resolveEngine(info(new JSONObject(), "GO", "/opt/agent")));
        assertEquals(AgentEngine.JAVA, AgentPackageResolver.resolveEngine(info(new JSONObject(), "python", "/opt/agent")));
    }

    @Test
    public void resolveEngineFallbackByJarFile() {
        // 旧版 Go 插件端没有 engine 字段：运行文件不是 jar
        JSONObject legacyGo = new JSONObject();
        JSONObject manifest = new JSONObject();
        manifest.put("version", "2.11.13");
        manifest.put("jarFile", "/home/jpom/agent/lib/agent");
        legacyGo.put("manifest", manifest);
        assertEquals(AgentEngine.GO, AgentPackageResolver.resolveEngine(legacyGo));

        // Java 插件端运行文件一定是 .jar
        manifest.put("jarFile", "/home/jpom/agent/lib/Agent-2.11.13.jar");
        assertEquals(AgentEngine.JAVA, AgentPackageResolver.resolveEngine(legacyGo));

        // 没有 manifest 时 data 直接按 manifest 处理；引擎保持旧行为（Java）
        assertNull(AgentPackageResolver.manifest(null));
        assertEquals(AgentEngine.JAVA, AgentPackageResolver.resolveEngine(new JSONObject()));
        assertEquals(AgentEngine.JAVA, AgentPackageResolver.resolveEngine(null));
    }

    @Test
    public void resolveEngineSupportsManifestAtRoot() {
        // 兼容 data 直接就是 manifest 的实现
        JSONObject data = new JSONObject();
        data.put("engine", "go");
        data.put("jarFile", "/opt/agent");
        assertEquals(AgentEngine.GO, AgentPackageResolver.resolveEngine(data));
    }

    @Test
    public void resolveVersionAndTimeStamp() {
        JSONObject info = info(new JSONObject(), "go", "/opt/agent");
        info.getJSONObject("manifest").put("version", "v2.11.13");
        info.getJSONObject("manifest").put("timeStamp", "2026-11-09 00:00:00");
        assertEquals("2.11.13", AgentPackageResolver.resolveVersion(info));
        assertEquals("2026-11-09 00:00:00", AgentPackageResolver.resolveTimeStamp(info));
    }

    // ------------------------------------------------------------------
    // 2. 升级包解析（Go 容器 / Java jar / 非法文件）
    // ------------------------------------------------------------------

    @Test
    public void inspectGoUpgradeContainer() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("META-INF/MANIFEST.MF", manifest("2.11.13", "2.11.0"));
        entries.put("BOOT-INF/classes/org/dromara/jpom/JpomAgentApplication.class", new byte[]{1, 2, 3});
        entries.put("go-agent/agent.json", goAgentJson("2.11.13", "2.11.0", "linux/amd64", "abc123").getBytes(StandardCharsets.UTF_8));
        entries.put("go-agent/bin/go-agent-linux-amd64", new byte[]{4, 5, 6});
        File file = writeZip("agent-go-2.11.13-upgrade.jar", entries);

        AgentPackageInfo info = AgentPackageResolver.inspectPackage(file);
        assertEquals(AgentEngine.GO, info.getEngine());
        // 旧格式：isGoContainer 语义保持（zip 容器内 agent.json），tar.gz 才算 isGoPackage
        assertTrue(info.isGoContainer());
        assertFalse(info.isGoPackage());
        assertTrue(info.isGoAgentPackage());
        assertEquals(AgentPackageFormat.ZIP, info.getFormat());
        assertEquals("2.11.13", info.getVersion());
        assertEquals("2.11.0", info.getMinVersion());
        assertEquals("linux/amd64", info.getPlatform());
        assertEquals("abc123", info.getSha256());
        assertEquals("agent-go-2.11.13-upgrade.jar", info.getFileName());
    }

    @Test
    public void inspectGoUpgradeContainerWithDotSlashEntry() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("./go-agent/agent.json", goAgentJson("2.11.13", "1.0.0", "windows/amd64", null).getBytes(StandardCharsets.UTF_8));
        File file = writeZip("go-container.jar", entries);
        AgentPackageInfo info = AgentPackageResolver.inspectPackage(file);
        assertEquals(AgentEngine.GO, info.getEngine());
        assertEquals("2.11.13", info.getVersion());
        assertNull(info.getSha256());
    }

    @Test
    public void inspectJavaAgentJar() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("META-INF/MANIFEST.MF", manifest("2.11.13", "2.11.0"));
        entries.put("BOOT-INF/classes/org/dromara/jpom/JpomAgentApplication.class", new byte[]{1, 2, 3});
        File file = writeZip("agent-2.11.13-release.jar", entries);

        AgentPackageInfo info = AgentPackageResolver.inspectPackage(file);
        assertEquals(AgentEngine.JAVA, info.getEngine());
        assertFalse(info.isGoContainer());
        assertEquals("2.11.13", info.getVersion());
        assertEquals("2.11.0", info.getMinVersion());
    }

    @Test
    public void inspectInvalidPackage() throws IOException {
        File file = tempDir.resolve("not-a-zip.jar").toFile();
        try (FileOutputStream outputStream = new FileOutputStream(file)) {
            outputStream.write("not a zip file".getBytes(StandardCharsets.UTF_8));
        }
        assertThrows(IOException.class, () -> AgentPackageResolver.inspectPackage(file));
        assertFalse(AgentPackageResolver.isGoContainer(file));
        assertFalse(AgentPackageResolver.isGoContainer(null));
    }

    @Test
    public void isGoContainerDistinguishesSlots() throws IOException {
        // 上传入口按包内容分类：Go 容器归入 Go 升级包槽，Java jar 保持原槽位
        Map<String, byte[]> goEntries = new LinkedHashMap<>();
        goEntries.put("go-agent/agent.json", goAgentJson("2.11.13", "1.0.0", "linux/amd64", null).getBytes(StandardCharsets.UTF_8));
        assertTrue(AgentPackageResolver.isGoContainer(writeZip("go.jar", goEntries)));

        Map<String, byte[]> javaEntries = new LinkedHashMap<>();
        javaEntries.put("META-INF/MANIFEST.MF", manifest("2.11.13", "2.11.0"));
        assertFalse(AgentPackageResolver.isGoContainer(writeZip("java.jar", javaEntries)));
    }

    // ------------------------------------------------------------------
    // 3. 下载中心 URL 推导（agent-go-<version>-upgrade.jar，同目录，保留 token query）
    // ------------------------------------------------------------------

    @Test
    public void buildGoUpgradeUrlFromJavaAgentUrl() {
        assertEquals("https://d2.jpom.download/release/2.11.13/agent-go-2.11.13-upgrade.jar",
            AgentPackageResolver.buildGoUpgradeUrl("https://d2.jpom.download/release/2.11.13/agent-2.11.13-release.zip", "2.11.13"));
        assertEquals("https://d2.jpom.download/beta/2.11.13.1/agent-go-2.11.13.1-upgrade.jar",
            AgentPackageResolver.buildGoUpgradeUrl("https://d2.jpom.download/beta/2.11.13.1/agent-2.11.13.1-release.zip", "v2.11.13.1"));
        // 授权下载域名：保留 query 中的 token
        assertEquals("https://download.jpom.top/release/2.11.13/agent-go-2.11.13-upgrade.jar?token=abc",
            AgentPackageResolver.buildGoUpgradeUrl("https://download.jpom.top/release/2.11.13/agent-2.11.13-release.zip?token=abc", "2.11.13"));
        // 无法推导的情况
        assertNull(AgentPackageResolver.buildGoUpgradeUrl(null, "2.11.13"));
        assertNull(AgentPackageResolver.buildGoUpgradeUrl("agent-2.11.13-release.zip", "2.11.13"));
        assertNull(AgentPackageResolver.buildGoUpgradeUrl("https://d2.jpom.download/release/2.11.13/agent-2.11.13-release.zip", ""));
    }

    @Test
    public void parseVersionInUrl() {
        assertEquals("2.11.13", AgentPackageResolver.parseVersionInUrl("https://d2.jpom.download/release/2.11.13/agent-2.11.13-release.zip"));
        assertEquals("2.11.13.1", AgentPackageResolver.parseVersionInUrl("https://d2.jpom.download/beta/2.11.13.1/agent-2.11.13.1-release.zip"));
        assertNull(AgentPackageResolver.parseVersionInUrl("https://d2.jpom.download/release/agent-release.zip"));
    }

    @Test
    public void goUpgradeFileNameAndNormalizeVersion() {
        assertEquals("agent-go-2.11.13-upgrade.jar", AgentPackageResolver.goUpgradeFileName("v2.11.13"));
        assertEquals("agent-go-2.11.13.1-upgrade.jar", AgentPackageResolver.goUpgradeFileName("2.11.13.1"));
        assertEquals("2.11.13", AgentPackageResolver.normalizeVersion(" v2.11.13 "));
    }

    @Test
    public void validateGoContainerStructure() throws IOException {
        // 合法容器（旧脚本只放 BOOT-INF/classes 也能通过结构校验；新脚本额外放 jar 根供旧 Server loadClass）
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("META-INF/MANIFEST.MF", manifest("2.11.13.2", "2.11.0"));
        entries.put("BOOT-INF/classes/org/dromara/jpom/JpomAgentApplication.class", new byte[]{1});
        entries.put("go-agent/agent.json", goAgentJson("2.11.13.2", "2.11.0", "linux/amd64", "abc").getBytes(StandardCharsets.UTF_8));
        entries.put("go-agent/bin/go-agent-linux-amd64", new byte[]{2});
        File valid = writeZip("valid-container.jar", entries);
        assertNull(AgentPackageResolver.validateGoContainer(valid));

        // 新脚本：jar 根也放空壳 class（旧 Server checkJpomJar 的 loadClass 依赖它）
        Map<String, byte[]> withRootClass = new LinkedHashMap<>(entries);
        withRootClass.put("org/dromara/jpom/JpomAgentApplication.class", new byte[]{1});
        assertNull(AgentPackageResolver.validateGoContainer(writeZip("root-class-container.jar", withRootClass)));

        // 缺少 go-agent/agent.json
        Map<String, byte[]> noAgentJson = new LinkedHashMap<>(entries);
        noAgentJson.remove("go-agent/agent.json");
        assertNotNull(AgentPackageResolver.validateGoContainer(writeZip("no-agent-json.jar", noAgentJson)));

        // 缺少可执行文件
        Map<String, byte[]> noBinary = new LinkedHashMap<>(entries);
        noBinary.remove("go-agent/bin/go-agent-linux-amd64");
        assertNotNull(AgentPackageResolver.validateGoContainer(writeZip("no-binary.jar", noBinary)));

        // 缺少 MANIFEST 必备字段
        Map<String, byte[]> badManifest = new LinkedHashMap<>(entries);
        badManifest.put("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nImplementation-Version: 2.11.13.2\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        assertNotNull(AgentPackageResolver.validateGoContainer(writeZip("bad-manifest.jar", badManifest)));

        // 不是 zip
        File notZip = tempDir.resolve("not-zip.jar").toFile();
        try (FileOutputStream outputStream = new FileOutputStream(notZip)) {
            outputStream.write("not zip".getBytes(StandardCharsets.UTF_8));
        }
        assertNotNull(AgentPackageResolver.validateGoContainer(notZip));
    }

    // ------------------------------------------------------------------
    // 4. 版本/降级/最低兼容校验（Go 节点与 Java 一致；Java 节点保持原有行为）
    // ------------------------------------------------------------------

    @Test
    public void verifyGoUpgradeRules() {
        AgentPackageInfo packageInfo = goPackage("2.11.13", "2.11.0");
        // 正常升级
        assertEquals(PackageCheckResult.OK, AgentPackageResolver.verify(packageInfo, AgentEngine.GO, "2.11.12", false));
        // 同版本
        assertEquals(PackageCheckResult.SAME_VERSION, AgentPackageResolver.verify(packageInfo, AgentEngine.GO, "2.11.13", false));
        // 降级：默认不允许，开启 allowed-downgrade 后允许
        AgentPackageInfo lower = goPackage("2.11.12", "2.11.0");
        assertEquals(PackageCheckResult.DOWNGRADE, AgentPackageResolver.verify(lower, AgentEngine.GO, "2.11.13", false));
        assertEquals(PackageCheckResult.OK, AgentPackageResolver.verify(lower, AgentEngine.GO, "2.11.13", true));
        // 当前版本低于包要求的最低兼容版本
        AgentPackageInfo minVersion = goPackage("2.11.13", "2.11.12");
        assertEquals(PackageCheckResult.MIN_VERSION, AgentPackageResolver.verify(minVersion, AgentEngine.GO, "2.11.11", false));
        // 包版本号缺失
        AgentPackageInfo invalid = goPackage(null, null);
        assertEquals(PackageCheckResult.INVALID_PACKAGE, AgentPackageResolver.verify(invalid, AgentEngine.GO, "2.11.12", false));
        assertEquals(PackageCheckResult.INVALID_PACKAGE, AgentPackageResolver.verify(null, AgentEngine.GO, "2.11.12", false));
    }

    @Test
    public void verifyEngineMismatch() {
        // Go 容器不能发给 Java 节点，Java 包也不能发给 Go 节点
        AgentPackageInfo goPackage = goPackage("2.11.13", "2.11.0");
        assertEquals(PackageCheckResult.ENGINE_MISMATCH, AgentPackageResolver.verify(goPackage, AgentEngine.JAVA, "2.11.12", false));

        AgentPackageInfo javaPackage = new AgentPackageInfo();
        javaPackage.setEngine(AgentEngine.JAVA);
        javaPackage.setVersion("2.11.13");
        assertEquals(PackageCheckResult.ENGINE_MISMATCH, AgentPackageResolver.verify(javaPackage, AgentEngine.GO, "2.11.12", false));
    }

    @Test
    public void verifyJavaBehaviorUnchanged() {
        // Java 节点：版本重复/降级/最低兼容仍由 Agent 端校验，服务端按原行为直接放行
        AgentPackageInfo javaPackage = new AgentPackageInfo();
        javaPackage.setEngine(AgentEngine.JAVA);
        javaPackage.setVersion("2.11.12");
        javaPackage.setMinVersion("2.11.0");
        assertEquals(PackageCheckResult.OK, AgentPackageResolver.verify(javaPackage, AgentEngine.JAVA, "2.11.13", false));
        assertEquals(PackageCheckResult.OK, AgentPackageResolver.verify(javaPackage, AgentEngine.JAVA, "2.11.12", false));
        assertEquals(PackageCheckResult.OK, AgentPackageResolver.verify(javaPackage, AgentEngine.JAVA, null, false));
    }

    // ------------------------------------------------------------------
    // 5. 多架构平台解析与校验（P1-1 Server 侧）
    // ------------------------------------------------------------------

    @Test
    public void resolvePlatformFromManifest() {
        // 新版本 Go 插件端直接上报 manifest.platform
        assertEquals("linux/arm64", AgentPackageResolver.resolvePlatform(info(new JSONObject(), "go", "/opt/agent", "linux/arm64", null)));
        // 大小写/空白归一
        assertEquals("linux/amd64", AgentPackageResolver.resolvePlatform(info(new JSONObject(), "go", "/opt/agent", " Linux/AMD64 ", null)));

        // 旧版 Go 插件端只有 arch + osName（与 Java 插件端 osName 兼容值映射）
        JSONObject linux = info(new JSONObject(), "go", "/opt/agent");
        linux.getJSONObject("manifest").put("arch", "arm64");
        linux.getJSONObject("manifest").put("osName", "Linux");
        assertEquals("linux/arm64", AgentPackageResolver.resolvePlatform(linux));

        JSONObject windows = info(new JSONObject(), "go", "/opt/agent");
        windows.getJSONObject("manifest").put("arch", "amd64");
        windows.getJSONObject("manifest").put("osName", "Windows");
        assertEquals("windows/amd64", AgentPackageResolver.resolvePlatform(windows));

        JSONObject mac = info(new JSONObject(), "go", "/opt/agent");
        mac.getJSONObject("manifest").put("arch", "arm64");
        mac.getJSONObject("manifest").put("osName", "Mac OS X");
        assertEquals("darwin/arm64", AgentPackageResolver.resolvePlatform(mac));

        // 缺少 arch：旧版节点（legacy），无平台信息
        JSONObject legacy = info(new JSONObject(), "go", "/opt/agent");
        assertNull(AgentPackageResolver.resolvePlatform(legacy));
        assertFalse(AgentPackageResolver.hasPlatformInfo(legacy));

        // 上报了无法识别的平台：platform 非法 / osName 未知
        JSONObject invalidPlatform = info(new JSONObject(), "go", "/opt/agent", "linux", null);
        assertNull(AgentPackageResolver.resolvePlatform(invalidPlatform));
        assertTrue(AgentPackageResolver.hasPlatformInfo(invalidPlatform));

        JSONObject unknownOs = info(new JSONObject(), "go", "/opt/agent");
        unknownOs.getJSONObject("manifest").put("arch", "arm64");
        unknownOs.getJSONObject("manifest").put("osName", "Some OS");
        assertNull(AgentPackageResolver.resolvePlatform(unknownOs));
        assertTrue(AgentPackageResolver.hasPlatformInfo(unknownOs));

        // Java 节点没有 engine/arch 时不参与平台逻辑
        assertNull(AgentPackageResolver.resolvePlatform(info(new JSONObject(), "java", "/opt/Agent.jar")));
    }

    @Test
    public void normalizePlatformAliases() {
        assertEquals("linux/amd64", AgentPackageResolver.normalizePlatform("Linux/AMD64"));
        assertEquals("linux/amd64", AgentPackageResolver.normalizePlatform("linux/x86_64"));
        assertEquals("linux/arm64", AgentPackageResolver.normalizePlatform("linux/aarch64"));
        assertEquals("darwin/arm64", AgentPackageResolver.normalizePlatform("Mac OS X/arm64"));
        assertNull(AgentPackageResolver.normalizePlatform(null));
        assertNull(AgentPackageResolver.normalizePlatform(" "));
        assertNull(AgentPackageResolver.normalizePlatform("linux"));
        assertNull(AgentPackageResolver.normalizePlatform("/amd64"));
        assertNull(AgentPackageResolver.normalizePlatform("linux/"));
    }

    @Test
    public void verifyPlatformMismatch() {
        // 匹配平台正常升级
        AgentPackageInfo arm64 = goPackage("2.11.13", "2.11.0", "linux/arm64");
        assertEquals(PackageCheckResult.OK, AgentPackageResolver.verify(arm64, AgentEngine.GO, "linux/arm64", "2.11.12", false));
        // 跨架构拒绝（arm64 容器发到 amd64 节点 / 反之）
        assertEquals(PackageCheckResult.PLATFORM_MISMATCH,
            AgentPackageResolver.verify(arm64, AgentEngine.GO, "linux/amd64", "2.11.12", false));
        AgentPackageInfo amd64 = goPackage("2.11.13", "2.11.0", "linux/amd64");
        assertEquals(PackageCheckResult.PLATFORM_MISMATCH,
            AgentPackageResolver.verify(amd64, AgentEngine.GO, "linux/arm64", "2.11.12", false));
        // 平台大小写/空白归一
        assertEquals(PackageCheckResult.OK,
            AgentPackageResolver.verify(arm64, AgentEngine.GO, " Linux/ARM64 ", "2.11.12", false));

        // legacy 容器（agent.json 未声明 platform）：仅允许 linux/amd64 节点
        AgentPackageInfo legacyContainer = goPackage("2.11.13", "2.11.0", null);
        assertEquals(PackageCheckResult.OK,
            AgentPackageResolver.verify(legacyContainer, AgentEngine.GO, "linux/amd64", "2.11.12", false));
        assertEquals(PackageCheckResult.PLATFORM_MISMATCH,
            AgentPackageResolver.verify(legacyContainer, AgentEngine.GO, "linux/arm64", "2.11.12", false));

        // legacy 节点（未上报平台）：仅允许 linux/amd64 容器
        assertEquals(PackageCheckResult.OK,
            AgentPackageResolver.verify(amd64, AgentEngine.GO, null, "2.11.12", false));
        assertEquals(PackageCheckResult.PLATFORM_MISMATCH,
            AgentPackageResolver.verify(arm64, AgentEngine.GO, null, "2.11.12", false));

        // Java 节点完全忽略平台参数（保持原有行为）
        AgentPackageInfo javaPackage = new AgentPackageInfo();
        javaPackage.setEngine(AgentEngine.JAVA);
        javaPackage.setVersion("2.11.13");
        javaPackage.setPlatform("linux/arm64");
        assertEquals(PackageCheckResult.OK,
            AgentPackageResolver.verify(javaPackage, AgentEngine.JAVA, "linux/amd64", "2.11.12", false));
    }

    @Test
    public void goUpgradeFileNamePerPlatform() {
        assertEquals("agent-go-2.11.13-upgrade-linux-amd64.jar", AgentPackageResolver.goUpgradeFileName("v2.11.13", "linux/amd64"));
        assertEquals("agent-go-2.11.13-upgrade-linux-arm64.jar", AgentPackageResolver.goUpgradeFileName("2.11.13", "linux/arm64"));
        assertEquals("agent-go-2.11.13-upgrade-windows-amd64.jar", AgentPackageResolver.goUpgradeFileName("2.11.13", "Windows/AMD64"));
        assertEquals("agent-go-2.11.13-upgrade-darwin-arm64.jar", AgentPackageResolver.goUpgradeFileName("2.11.13", "darwin/arm64"));
        // 未指定平台时使用 linux/amd64 兼容别名
        assertEquals("agent-go-2.11.13-upgrade.jar", AgentPackageResolver.goUpgradeFileName("2.11.13", null));
        assertEquals("agent-go-2.11.13-upgrade.jar", AgentPackageResolver.goUpgradeFileName("2.11.13", "invalid"));
    }

    @Test
    public void buildGoUpgradeUrlPerPlatform() {
        String javaUrl = "https://d2.jpom.download/beta/2.11.13.2/agent-2.11.13.2-release.zip";
        assertEquals("https://d2.jpom.download/beta/2.11.13.2/agent-go-2.11.13.2-upgrade-linux-arm64.jar",
            AgentPackageResolver.buildGoUpgradeUrl(javaUrl, "2.11.13.2", "linux/arm64"));
        assertEquals("https://d2.jpom.download/beta/2.11.13.2/agent-go-2.11.13.2-upgrade-windows-amd64.jar",
            AgentPackageResolver.buildGoUpgradeUrl(javaUrl, "v2.11.13.2", "windows/amd64"));
        // 保留 token query
        assertEquals("https://download.jpom.top/release/2.11.13/agent-go-2.11.13-upgrade-linux-arm64.jar?token=abc",
            AgentPackageResolver.buildGoUpgradeUrl("https://download.jpom.top/release/2.11.13/agent-2.11.13-release.zip?token=abc", "2.11.13", "linux/arm64"));
        // linux/amd64 兼容别名（下载不到平台容器时回退）
        assertEquals("https://d2.jpom.download/release/2.11.13/agent-go-2.11.13-upgrade.jar",
            AgentPackageResolver.buildGoUpgradeAliasUrl("https://d2.jpom.download/release/2.11.13/agent-2.11.13-release.zip", "2.11.13"));
        // 未指定平台等同别名
        assertEquals(AgentPackageResolver.buildGoUpgradeAliasUrl(javaUrl, "2.11.13.2"),
            AgentPackageResolver.buildGoUpgradeUrl(javaUrl, "2.11.13.2", null));
    }

    @Test
    public void validateGoContainerWithExpectedPlatform() throws IOException {
        // 匹配平台 + 对应平台二进制
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("META-INF/MANIFEST.MF", manifest("2.11.13.2", "2.11.0"));
        entries.put("BOOT-INF/classes/org/dromara/jpom/JpomAgentApplication.class", new byte[]{1});
        entries.put("go-agent/agent.json", goAgentJson("2.11.13.2", "2.11.0", "linux/arm64", "abc").getBytes(StandardCharsets.UTF_8));
        entries.put("go-agent/bin/go-agent-linux-arm64", new byte[]{2});
        File arm64 = writeZip("arm64-container.jar", entries);
        assertNull(AgentPackageResolver.validateGoContainer(arm64, "linux/arm64"));
        // 期望平台与容器平台不一致
        String mismatch = AgentPackageResolver.validateGoContainer(arm64, "linux/amd64");
        assertNotNull(mismatch);
        assertTrue(mismatch.contains("platform mismatch"));

        // windows 平台二进制带 .exe
        Map<String, byte[]> windowsEntries = new LinkedHashMap<>();
        windowsEntries.put("META-INF/MANIFEST.MF", manifest("2.11.13.2", "2.11.0"));
        windowsEntries.put("BOOT-INF/classes/org/dromara/jpom/JpomAgentApplication.class", new byte[]{1});
        windowsEntries.put("go-agent/agent.json", goAgentJson("2.11.13.2", "2.11.0", "windows/amd64", "abc").getBytes(StandardCharsets.UTF_8));
        windowsEntries.put("go-agent/bin/go-agent-windows-amd64.exe", new byte[]{2});
        assertEquals("go-agent/bin/go-agent-windows-amd64.exe", AgentPackageResolver.platformExecutableName("windows/amd64"));
        File windows = writeZip("windows-container.jar", windowsEntries);
        assertNull(AgentPackageResolver.validateGoContainer(windows, "windows/amd64"));
        assertEquals("missing go-agent/bin/go-agent-windows-amd64.exe",
            AgentPackageResolver.validateGoContainer(writeZip("windows-no-exe.jar",
                removeEntry(windowsEntries, "go-agent/bin/go-agent-windows-amd64.exe")), "windows/amd64"));

        // 容器声明平台但缺少对应平台二进制
        Map<String, byte[]> wrongBinary = new LinkedHashMap<>();
        wrongBinary.put("META-INF/MANIFEST.MF", manifest("2.11.13.2", "2.11.0"));
        wrongBinary.put("BOOT-INF/classes/org/dromara/jpom/JpomAgentApplication.class", new byte[]{1});
        wrongBinary.put("go-agent/agent.json", goAgentJson("2.11.13.2", "2.11.0", "linux/amd64", "abc").getBytes(StandardCharsets.UTF_8));
        wrongBinary.put("go-agent/bin/go-agent-linux-arm64", new byte[]{2});
        String missingBinary = AgentPackageResolver.validateGoContainer(writeZip("wrong-binary.jar", wrongBinary), "linux/amd64");
        assertNotNull(missingBinary);
        assertTrue(missingBinary.contains("missing go-agent/bin/go-agent-linux-amd64"));

        // 容器未声明 platform：期望平台非空时视为不合法（多平台发布必须声明平台）
        Map<String, byte[]> legacyEntries = new LinkedHashMap<>();
        legacyEntries.put("META-INF/MANIFEST.MF", manifest("2.11.13.2", "2.11.0"));
        legacyEntries.put("BOOT-INF/classes/org/dromara/jpom/JpomAgentApplication.class", new byte[]{1});
        legacyEntries.put("go-agent/agent.json", goAgentJson("2.11.13.2", "2.11.0", null, "abc").getBytes(StandardCharsets.UTF_8));
        legacyEntries.put("go-agent/bin/go-agent-linux-amd64", new byte[]{2});
        File legacy = writeZip("legacy-container.jar", legacyEntries);
        assertNotNull(AgentPackageResolver.validateGoContainer(legacy, "linux/amd64"));
        // 但无期望平台时保持旧结构校验（兼容 legacy/旧 Server 数据）
        assertNull(AgentPackageResolver.validateGoContainer(legacy));
    }

    // ------------------------------------------------------------------
    // 6. tar.gz 发布包：发布包兼在线升级包（布局 + 可执行文件 trailer）
    // ------------------------------------------------------------------

    @Test
    public void inspectGoTarGzPackage() throws IOException {
        File file = tarGzPackage("agent-go-2.11.16.3-release-linux-amd64.tar.gz", "linux/amd64", "2.11.16.3");

        AgentPackageInfo info = AgentPackageResolver.inspectPackage(file);
        assertEquals(AgentPackageFormat.TAR_GZ, AgentPackageFormat.detect(file));
        assertEquals(AgentEngine.GO, info.getEngine());
        assertTrue(info.isGoPackage());
        // isGoContainer 保持旧语义：只有 zip 容器内带 agent.json 才算
        assertFalse(info.isGoContainer());
        assertTrue(info.isGoAgentPackage());
        assertEquals(AgentPackageFormat.TAR_GZ, info.getFormat());
        assertEquals("2.11.16.3", info.getVersion());
        assertEquals("linux/amd64", info.getPlatform());
        assertEquals("1.0.0", info.getMinVersion());
        // trailer 的 buildTime 同时镜像到旧字段 timeStamp（界面「打包时间」列不需要区分载体）
        assertEquals(BUILD_TIME, info.getBuildTime());
        assertEquals(BUILD_TIME, info.getTimeStamp());
        assertNotNull(info.getSha256());
        assertEquals("agent-go-2.11.16.3-release-linux-amd64.tar.gz", info.getFileName());

        // 结构校验：平台一致时通过；旧版节点（未上报平台）按 linux/amd64 legacy 口径
        assertNull(AgentPackageResolver.validateGoPackage(file, "linux/amd64"));
        assertNull(AgentPackageResolver.validateGoPackage(file, null));
        assertNull(AgentPackageResolver.validateGoPackage(file, " Linux/AMD64 "));
    }

    @Test
    public void inspectGoTarGzWindowsPackage() throws IOException {
        File file = tarGzPackage("agent-go-2.11.16.3-release-windows-amd64.tar.gz", "windows/amd64", "2.11.16.3");
        AgentPackageInfo info = AgentPackageResolver.inspectPackage(file);
        assertTrue(info.isGoPackage());
        assertEquals("windows/amd64", info.getPlatform());
        assertNull(AgentPackageResolver.validateGoPackage(file, "windows/amd64"));
    }

    @Test
    public void inspectGoTarGzRejectsCorruptedTrailer() throws IOException {
        byte[] binary = appendTrailer(fakeBinary("linux/amd64"), "2.11.16.3", BUILD_TIME, "1.0.0", "linux/amd64");

        // ① body 被改写：trailer 声明的 sha256 与实际内容不一致
        byte[] tamperedBody = binary.clone();
        tamperedBody[0] = (byte) (tamperedBody[0] ^ 0xFF);
        File bodyBroken = writeTarGz("tampered-body.tar.gz", singleBinaryEntries("linux/amd64", tamperedBody));
        IOException bodyError = assertThrows(IOException.class, () -> AgentPackageResolver.inspectPackage(bodyBroken));
        assertTrue(bodyError.getMessage().contains("trailer"));
        assertNotNull(AgentPackageResolver.validateGoPackage(bodyBroken, "linux/amd64"));

        // ② magic 损坏（尾部 16 字节不再等于 JPOMAGENTMETA001）
        byte[] tamperedMagic = binary.clone();
        tamperedMagic[tamperedMagic.length - 1] = (byte) 'X';
        File magicBroken = writeTarGz("tampered-magic.tar.gz", singleBinaryEntries("linux/amd64", tamperedMagic));
        assertThrows(IOException.class, () -> AgentPackageResolver.inspectPackage(magicBroken));

        // ③ json 长度字段被改写：size < 56 + jsonLen，必须拒绝而不是分配巨大内存
        byte[] tamperedLength = binary.clone();
        ByteBuffer.wrap(tamperedLength).putLong(tamperedLength.length - 56, 1L << 40);
        File lengthBroken = writeTarGz("tampered-length.tar.gz", singleBinaryEntries("linux/amd64", tamperedLength));
        assertThrows(IOException.class, () -> AgentPackageResolver.inspectPackage(lengthBroken));

        // ④ 裸二进制（没有 trailer）：等价于「无 trailer」，不能当升级包用
        File noTrailer = writeTarGz("no-trailer.tar.gz", singleBinaryEntries("linux/amd64", fakeBinary("linux/amd64")));
        IOException noTrailerError = assertThrows(IOException.class, () -> AgentPackageResolver.inspectPackage(noTrailer));
        assertTrue(noTrailerError.getMessage().contains("trailer"));
    }

    @Test
    public void inspectGoTarGzRejectsUnsafeEntries() throws IOException {
        String root = "agent-go-2.11.16.3-release-linux-amd64";
        byte[] binary = appendTrailer(fakeBinary("linux/amd64"), "2.11.16.3", BUILD_TIME, "1.0.0", "linux/amd64");

        // 路径穿越
        Map<String, byte[]> traversal = new LinkedHashMap<>();
        traversal.put(root + "/bin/agent", binary);
        traversal.put(root + "/../evil.sh", "rm -rf".getBytes(StandardCharsets.UTF_8));
        IOException traversalError = assertThrows(IOException.class,
            () -> AgentPackageResolver.inspectPackage(writeTarGz("traversal.tar.gz", traversal)));
        assertTrue(traversalError.getMessage().contains("path traversal"));

        // 绝对路径（驱动盘写法；POSIX 前导 '/' 会被 tar 写出方归一化掉，这里用等价分支覆盖）
        Map<String, byte[]> absolute = new LinkedHashMap<>();
        absolute.put(root + "/bin/agent", binary);
        absolute.put("C:/Windows/System32/evil.exe", "MZ".getBytes(StandardCharsets.UTF_8));
        IOException absoluteError = assertThrows(IOException.class,
            () -> AgentPackageResolver.inspectPackage(writeTarGz("absolute.tar.gz", absolute)));
        assertTrue(absoluteError.getMessage().contains("absolute path"));

        // 符号链接
        File symlink = tempDir.resolve("symlink.tar.gz").toFile();
        try (GzipCompressorOutputStream gzip = new GzipCompressorOutputStream(new FileOutputStream(symlink));
             TarArchiveOutputStream tar = new TarArchiveOutputStream(gzip)) {
            TarArchiveEntry link = new TarArchiveEntry(root + "/bin/agent", TarConstants.LF_SYMLINK);
            link.setLinkName("../../etc/passwd");
            link.setSize(0);
            tar.putArchiveEntry(link);
            tar.closeArchiveEntry();
            tar.finish();
        }
        IOException symlinkError = assertThrows(IOException.class, () -> AgentPackageResolver.inspectPackage(symlink));
        assertTrue(symlinkError.getMessage().contains("symbolic link"));
    }

    @Test
    public void inspectGoTarGzRequiresExactlyOneBinary() throws IOException {
        byte[] binary = appendTrailer(fakeBinary("linux/amd64"), "2.11.16.3", BUILD_TIME, "1.0.0", "linux/amd64");

        // 缺少 <root>/bin/agent（只有脚本）
        Map<String, byte[]> noBinary = new LinkedHashMap<>();
        noBinary.put("agent-go-2.11.16.3-release-linux-amd64/bin/AgentGo.sh", "#!/bin/sh\n".getBytes(StandardCharsets.UTF_8));
        IOException missing = assertThrows(IOException.class,
            () -> AgentPackageResolver.inspectPackage(writeTarGz("no-binary.tar.gz", noBinary)));
        assertTrue(missing.getMessage().contains("missing bin/agent"));

        // 两个顶层目录各带 bin/agent
        Map<String, byte[]> multiple = new LinkedHashMap<>();
        multiple.put("agent-a/bin/agent", binary);
        multiple.put("agent-b/bin/agent", binary);
        IOException multipleError = assertThrows(IOException.class,
            () -> AgentPackageResolver.inspectPackage(writeTarGz("multiple.tar.gz", multiple)));
        assertTrue(multipleError.getMessage().contains("multiple bin/agent"));

        // 没有顶层目录（bin/agent 直接在包根）：布局不符合契约
        Map<String, byte[]> flat = new LinkedHashMap<>();
        flat.put("bin/agent", binary);
        assertThrows(IOException.class, () -> AgentPackageResolver.inspectPackage(writeTarGz("flat.tar.gz", flat)));
    }

    @Test
    public void verifyGoTarGzAgainstNode() throws IOException {
        File amd64File = tarGzPackage("agent-go-2.11.16.3-release-linux-amd64.tar.gz", "linux/amd64", "2.11.16.3");
        AgentPackageInfo amd64 = AgentPackageResolver.inspectPackage(amd64File);

        // 正常升级：同平台、包版本更高
        assertEquals(PackageCheckResult.OK,
            AgentPackageResolver.verify(amd64, AgentEngine.GO, "linux/amd64", "2.11.16.2", false));
        // 平台不一致：拒绝（并给出平台对比信息）
        assertEquals(PackageCheckResult.PLATFORM_MISMATCH,
            AgentPackageResolver.verify(amd64, AgentEngine.GO, "linux/arm64", "2.11.16.2", false));
        String mismatch = AgentPackageResolver.validateGoPackage(amd64File, "linux/arm64");
        assertNotNull(mismatch);
        assertTrue(mismatch.contains("platform mismatch"));
        // 同版本
        assertEquals(PackageCheckResult.SAME_VERSION,
            AgentPackageResolver.verify(amd64, AgentEngine.GO, "linux/amd64", "2.11.16.3", false));
        // 降级：默认拒绝，开启 allowed-downgrade 后允许
        assertEquals(PackageCheckResult.DOWNGRADE,
            AgentPackageResolver.verify(amd64, AgentEngine.GO, "linux/amd64", "2.11.16.4", false));
        assertEquals(PackageCheckResult.OK,
            AgentPackageResolver.verify(amd64, AgentEngine.GO, "linux/amd64", "2.11.16.4", true));
        // 低于包要求的最低兼容版本
        AgentPackageInfo requiresHigher = new AgentPackageInfo();
        requiresHigher.setEngine(AgentEngine.GO);
        requiresHigher.setVersion("2.11.16.3");
        requiresHigher.setMinVersion("2.11.16.0");
        requiresHigher.setPlatform("linux/amd64");
        assertEquals(PackageCheckResult.MIN_VERSION,
            AgentPackageResolver.verify(requiresHigher, AgentEngine.GO, "linux/amd64", "2.11.15", false));
    }

    @Test
    public void goNodeRejectsJavaPackageButAcceptsTarGz() throws IOException {
        // Java 插件端发布包：即使引擎判定为 Go 节点，也必须按引擎不匹配拒绝（AC-10 行为不变）
        Map<String, byte[]> javaEntries = new LinkedHashMap<>();
        javaEntries.put("META-INF/MANIFEST.MF", manifest("2.11.16.3", "2.11.0"));
        File javaJar = writeZip("agent-2.11.16.3-release.jar", javaEntries);
        AgentPackageInfo javaPackage = AgentPackageResolver.inspectPackage(javaJar);
        assertFalse(javaPackage.isGoAgentPackage());
        assertEquals(PackageCheckResult.ENGINE_MISMATCH,
            AgentPackageResolver.verify(javaPackage, AgentEngine.GO, "linux/amd64", "2.11.16.2", false));

        // tar.gz 发布包：Go 节点接受
        AgentPackageInfo goPackage = AgentPackageResolver.inspectPackage(
            tarGzPackage("agent-go-2.11.16.3-release-linux-amd64.tar.gz", "linux/amd64", "2.11.16.3"));
        assertTrue(goPackage.isGoAgentPackage());
        assertEquals(PackageCheckResult.OK,
            AgentPackageResolver.verify(goPackage, AgentEngine.GO, "linux/amd64", "2.11.16.2", false));
        // 反向：tar.gz 也不能发给 Java 节点
        assertEquals(PackageCheckResult.ENGINE_MISMATCH,
            AgentPackageResolver.verify(goPackage, AgentEngine.JAVA, "linux/amd64", "2.11.16.2", false));
    }

    @Test
    public void goAgentFileNameAndFormatDetect() throws IOException {
        assertEquals("agent-go-2.11.16.3-release-linux-amd64.tar.gz",
            AgentPackageResolver.goAgentFileName("v2.11.16.3", "linux/amd64"));
        assertEquals("agent-go-2.11.16.3-release-windows-amd64.tar.gz",
            AgentPackageResolver.goAgentFileName("2.11.16.3", "Windows/AMD64"));
        // 平台为空按 linux/amd64 处理（与旧容器名口径一致）
        assertEquals("agent-go-2.11.16.3-release-linux-amd64.tar.gz",
            AgentPackageResolver.goAgentFileName("2.11.16.3", null));

        // 魔法字节分派：不看扩展名
        File zip = writeZip("renamed.zip", new LinkedHashMap<>());
        assertEquals(AgentPackageFormat.ZIP, AgentPackageFormat.detect(zip));
        File tarGz = tarGzPackage("package-without-extension", "linux/amd64", "2.11.16.3");
        assertEquals(AgentPackageFormat.TAR_GZ, AgentPackageFormat.detect(tarGz));
        File text = tempDir.resolve("text.bin").toFile();
        try (FileOutputStream outputStream = new FileOutputStream(text)) {
            outputStream.write("not a package".getBytes(StandardCharsets.UTF_8));
        }
        assertEquals(AgentPackageFormat.UNKNOWN, AgentPackageFormat.detect(text));
        assertEquals(AgentPackageFormat.UNKNOWN, AgentPackageFormat.detect(null));
        // 旧格式判定对 tar.gz 恒为 false（容器才带 agent.json）
        assertFalse(AgentPackageResolver.isGoContainer(tarGz));
    }

    // ------------------------------------------------------------------
    // 7. 上传包引擎判定：载体（zip/jar、tar.gz）与引擎（Java、Go）是两个维度
    // ------------------------------------------------------------------

    @Test
    public void resolveUploadEngineJavaReleaseTarGz() throws IOException {
        // Java 插件端发布包（根目录 bin/conf/lib，lib 下 agent-<ver>.jar，没有 bin/agent）：
        // 2.11.17 上传入口按文件头把 tar.gz 判成 Go 包，送进 Go 布局校验报 missing bin/agent
        File file = javaReleaseTarGz("agent-2.11.17-release.tar.gz", "2.11.17");
        assertEquals(AgentEngine.JAVA, AgentPackageResolver.resolveUploadEngine(file));
        // 同一个文件对 Go 读取器仍不是合法 Go 包（按 bin/agent 布局校验失败），用于证明分派不能按载体
        IOException error = assertThrows(IOException.class, () -> AgentPackageResolver.inspectPackage(file));
        assertTrue(error.getMessage().contains("bin/agent"));
    }

    @Test
    public void resolveUploadEngineGoReleaseTarGz() throws IOException {
        File file = tarGzPackage("agent-go-2.11.17-release-linux-amd64.tar.gz", "linux/amd64", "2.11.17");
        assertEquals(AgentEngine.GO, AgentPackageResolver.resolveUploadEngine(file));
    }

    @Test
    public void resolveUploadEngineZipAndJar() throws IOException {
        // Go 旧格式升级容器（zip 内 go-agent/agent.json）判 Go
        Map<String, byte[]> goEntries = new LinkedHashMap<>();
        goEntries.put("go-agent/agent.json",
            goAgentJson("2.11.13", "2.11.0", "linux/amd64", null).getBytes(StandardCharsets.UTF_8));
        assertEquals(AgentEngine.GO, AgentPackageResolver.resolveUploadEngine(writeZip("go-container.jar", goEntries)));
        // Java 插件端 jar / 发布包判 Java
        Map<String, byte[]> javaEntries = new LinkedHashMap<>();
        javaEntries.put("META-INF/MANIFEST.MF", manifest("2.11.17", "2.11.0"));
        assertEquals(AgentEngine.JAVA, AgentPackageResolver.resolveUploadEngine(writeZip("agent-2.11.17-release.jar", javaEntries)));
    }

    @Test
    public void resolveUploadEngineUnknownTarGzReturnsNull() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("README.txt", "hello".getBytes(StandardCharsets.UTF_8));
        File file = writeTarGz("unknown.tar.gz", entries);
        // 既没有 bin/agent 也没有 lib/agent*.jar：无法判定，不能猜成 Java 或 Go
        assertNull(AgentPackageResolver.resolveUploadEngine(file));
        assertNull(AgentPackageResolver.resolveUploadEngine(null));
        assertNull(AgentPackageResolver.resolveUploadEngine(tempDir.resolve("missing.tar.gz").toFile()));
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    /**
     * 构造 Java 插件端发布包 tar.gz（与 modules/agent 的 release.xml 打包结构一致：根目录 bin/conf/lib，
     * lib 下 agent-&lt;ver&gt;.jar，没有 bin/agent）
     */
    private File javaReleaseTarGz(String name, String version) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("bin/Agent.sh", "#!/bin/sh\necho java agent\n".getBytes(StandardCharsets.UTF_8));
        entries.put("bin/Service.sh", "#!/bin/sh\n".getBytes(StandardCharsets.UTF_8));
        entries.put("conf/application.yml", "jpom:\n".getBytes(StandardCharsets.UTF_8));
        entries.put("lib/agent-" + version + ".jar", "fake-jar".getBytes(StandardCharsets.UTF_8));
        return writeTarGz(name, entries);
    }

    private JSONObject info(JSONObject manifest, String engine, String jarFile) {
        return info(manifest, engine, jarFile, null, null);
    }

    private JSONObject info(JSONObject manifest, String engine, String jarFile, String platform, String arch) {
        manifest.put("version", "2.11.12");
        manifest.put("timeStamp", "2026-11-01 00:00:00");
        manifest.put("engine", engine);
        manifest.put("jarFile", jarFile);
        if (platform != null) {
            manifest.put("platform", platform);
        }
        if (arch != null) {
            manifest.put("arch", arch);
        }
        JSONObject data = new JSONObject();
        data.put("manifest", manifest);
        return data;
    }

    private AgentPackageInfo goPackage(String version, String minVersion) {
        return goPackage(version, minVersion, null);
    }

    private AgentPackageInfo goPackage(String version, String minVersion, String platform) {
        AgentPackageInfo info = new AgentPackageInfo();
        info.setEngine(AgentEngine.GO);
        info.setVersion(version);
        info.setMinVersion(minVersion);
        info.setPlatform(platform);
        info.setFileName(AgentPackageResolver.goUpgradeFileName(version, platform));
        return info;
    }

    private Map<String, byte[]> removeEntry(Map<String, byte[]> entries, String key) {
        Map<String, byte[]> copy = new LinkedHashMap<>(entries);
        copy.remove(key);
        return copy;
    }

    private String goAgentJson(String version, String minVersion, String platform, String sha256) {
        JSONObject json = new JSONObject();
        json.put("version", version);
        json.put("timeStamp", "2026-11-09T00:00:00Z");
        json.put("minVersion", minVersion);
        json.put("platform", platform);
        if (sha256 != null) {
            json.put("sha256", sha256);
        }
        return json.toJSONString();
    }

    private byte[] manifest(String version, String minVersion) {
        String manifest = "Manifest-Version: 1.0\r\n"
            + "Implementation-Version: " + version + "\r\n"
            + "Jpom-Timestamp: 2026-11-09T00:00:00Z\r\n"
            + "Main-Class: org.dromara.jpom.JpomAgentApplication\r\n"
            + "Jpom-Min-Version: " + minVersion + "\r\n"
            + "\r\n";
        return manifest.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * 构造 tar.gz 发布包：只放契约要求的条目（唯一 bin/agent + 白名单脚本 + conf/data/logs 等其它目录），
     * 用于验证「其它条目一律忽略、只读可执行文件 trailer」
     */
    private File tarGzPackage(String name, String platform, String version) throws IOException {
        String root = "agent-go-" + version + "-release-" + platform.replace('/', '-');
        String binaryName = platform.startsWith("windows/") ? "agent.exe" : "agent";
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put(root + "/bin/" + binaryName,
            appendTrailer(fakeBinary(platform), version, BUILD_TIME, "1.0.0", platform));
        entries.put(root + "/bin/AgentGo.sh", "#!/bin/sh\n".getBytes(StandardCharsets.UTF_8));
        entries.put(root + "/bin/install-service.sh", "#!/bin/sh\n".getBytes(StandardCharsets.UTF_8));
        entries.put(root + "/conf/application.yml", "server: {}\n".getBytes(StandardCharsets.UTF_8));
        entries.put(root + "/data/.keep", new byte[]{1});
        entries.put(root + "/logs/.keep", new byte[]{1});
        return writeTarGz(name, entries);
    }

    /**
     * 只有一个 bin/agent 的 tar.gz（可执行文件字节由调用方给出）
     */
    private Map<String, byte[]> singleBinaryEntries(String platform, byte[] binary) {
        String binaryName = platform.startsWith("windows/") ? "agent.exe" : "agent";
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("agent-go-2.11.16.3-release-linux-amd64/bin/" + binaryName, binary);
        return entries;
    }

    /**
     * 假的 Go 可执行文件本体（含伪 ELF 头与平台串，内容不重要——trailer 才对得上就行）
     */
    private byte[] fakeBinary(String platform) {
        byte[] head = new byte[]{(byte) 0x7F, 'E', 'L', 'F', 2, 1, 1, 0};
        byte[] tail = ("jpom-agent-" + platform + "-0123456789").getBytes(StandardCharsets.UTF_8);
        byte[] binary = new byte[head.length + tail.length];
        System.arraycopy(head, 0, binary, 0, head.length);
        System.arraycopy(tail, 0, binary, head.length, tail.length);
        return binary;
    }

    /**
     * 按 Trailer v1 契约追加元信息：body + json + 8B 大端长度 + 32B sha256(body) + 16B magic
     */
    private byte[] appendTrailer(byte[] body, String version, String buildTime, String minVersion, String platform) {
        JSONObject json = new JSONObject();
        json.put("version", version);
        json.put("buildTime", buildTime);
        json.put("minVersion", minVersion);
        json.put("platform", platform);
        byte[] jsonBytes = json.toJSONString().getBytes(StandardCharsets.UTF_8);
        ByteBuffer buffer = ByteBuffer.allocate(body.length + jsonBytes.length + 8 + 32 + 16);
        buffer.put(body);
        buffer.put(jsonBytes);
        buffer.putLong(jsonBytes.length);
        buffer.put(sha256(body));
        buffer.put(TRAILER_MAGIC.getBytes(StandardCharsets.US_ASCII));
        return buffer.array();
    }

    private static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private File writeTarGz(String name, Map<String, byte[]> entries) throws IOException {
        File file = tempDir.resolve(name).toFile();
        try (GzipCompressorOutputStream gzip = new GzipCompressorOutputStream(new FileOutputStream(file));
             TarArchiveOutputStream tar = new TarArchiveOutputStream(gzip)) {
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                byte[] data = entry.getValue();
                TarArchiveEntry tarEntry = new TarArchiveEntry(entry.getKey());
                tarEntry.setSize(data.length);
                tar.putArchiveEntry(tarEntry);
                tar.write(data);
                tar.closeArchiveEntry();
            }
            tar.finish();
        }
        return file;
    }

    private File writeZip(String name, Map<String, byte[]> entries) throws IOException {
        File file = tempDir.resolve(name).toFile();
        try (ZipOutputStream zipOutputStream = new ZipOutputStream(new FileOutputStream(file))) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zipOutputStream.putNextEntry(new ZipEntry(entry.getKey()));
                zipOutputStream.write(entry.getValue());
                zipOutputStream.closeEntry();
            }
        }
        return file;
    }
}
