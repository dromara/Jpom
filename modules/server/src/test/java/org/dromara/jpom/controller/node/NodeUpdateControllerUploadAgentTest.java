/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.controller.node;

import cn.hutool.core.io.FileUtil;
import cn.hutool.crypto.digest.DigestUtil;
import cn.keepbx.jpom.IJsonMessage;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;
import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.update.AgentEngine;
import org.dromara.jpom.service.system.AgentPackageService;
import org.dromara.jpom.service.system.AgentUpgradeOverviewService;
import org.dromara.jpom.service.system.SystemParametersServer;
import org.dromara.jpom.system.ServerConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 手动上传插件端升级包：按包内容识别引擎后分派，不按载体格式
 *
 * <p>2026-12-30 优质用户群反馈（2.11.17）：Java 插件端发布包自 2.11.14 起同样是 tar.gz
 * （{@code lib/agent*.jar}，没有 {@code bin/agent}），上传入口按文件头把 tar.gz 一律送进 Go 布局校验，
 * 报 missing bin/agent。这里直接调控制器入口覆盖：Java tar.gz 正向入 Java 槽、自动识别、
 * 声明不一致 405 不保存、无效 tar.gz 405、旧 jar 上传。</p>
 *
 * <p>反证：把分派改回 {@code format == TAR_GZ → Go}（或删除 resolveUploadEngine 判定），
 * {@link #uploadJavaReleaseTarGzIntoJavaSlot()} 必失败（405 且不保存 Java 槽）。</p>
 *
 * @author jpom
 */
public class NodeUpdateControllerUploadAgentTest {

    private static final String JAVA_VERSION = "2.11.17";
    private static final String JAVA_TIME_STAMP = "2026-12-30 12:00:00";

    @TempDir
    Path tempDir;

    private File userTempPath;
    private File agentPath;
    private AgentPackageService agentPackageService;
    private NodeUpdateController controller;

    @BeforeEach
    public void setUp() {
        TestI18nSupport.init();
        userTempPath = tempDir.resolve("user-temp").toFile();
        agentPath = tempDir.resolve("agent").toFile();
        FileUtil.mkdir(userTempPath);
        FileUtil.mkdir(agentPath);
        ServerConfig serverConfig = mock(ServerConfig.class);
        when(serverConfig.getUserTempPath()).thenReturn(userTempPath);
        when(serverConfig.getAgentPath()).thenReturn(agentPath);
        agentPackageService = mock(AgentPackageService.class);
        controller = new NodeUpdateController(mock(SystemParametersServer.class), serverConfig, agentPackageService,
            mock(AgentUpgradeOverviewService.class));
    }

    /**
     * 回归主用例：Java 发布包 tar.gz 从「Java 升级包」上传 → 200 且保存到 Java 槽（不再报 Go 包错）
     */
    @Test
    public void uploadJavaReleaseTarGzIntoJavaSlot() throws IOException {
        IJsonMessage<String> result = upload("agent-2.11.17-release.tar.gz", javaReleaseTarGz(), "java", "");
        assertEquals(200, result.getCode(), "msg=" + result.getMsg());
        verify(agentPackageService).save(eq(AgentEngine.JAVA), any(File.class), eq(JAVA_VERSION), anyString());
        verify(agentPackageService, never()).save(eq(AgentEngine.GO), any(File.class), anyString(), anyString(), any());
    }

    /**
     * 自动识别（旧前端/外部脚本不带 engine/platform）：Java 发布包 tar.gz 仍归 Java 槽
     */
    @Test
    public void uploadJavaReleaseTarGzAutoDetect() throws IOException {
        IJsonMessage<String> result = upload("agent-2.11.17-release.tar.gz", javaReleaseTarGz(), null, null);
        assertEquals(200, result.getCode(), "msg=" + result.getMsg());
        verify(agentPackageService).save(eq(AgentEngine.JAVA), any(File.class), eq(JAVA_VERSION), anyString());
    }

    /**
     * 声明 Go 却上传 Java tar.gz：405 类型不一致，且两个槽位都不保存
     */
    @Test
    public void uploadJavaReleaseTarGzDeclaredGoRejected() throws IOException {
        IJsonMessage<String> result = upload("agent-2.11.17-release.tar.gz", javaReleaseTarGz(), "go", "linux/amd64");
        assertEquals(405, result.getCode(), "msg=" + result.getMsg());
        assertTrue(result.getMsg().contains("i18n.upload_agent_engine_mismatch.e7e8"), "msg=" + result.getMsg());
        verifyNoInteractions(agentPackageService);
    }

    /**
     * 既不是 Java 发布包也不是 Go 发布包的 tar.gz：405 统一文案，不猜 Java/Go、不保存
     */
    @Test
    public void uploadUnknownTarGzRejected() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("README.txt", "hello".getBytes(StandardCharsets.UTF_8));
        IJsonMessage<String> result = upload("unknown-package.tar.gz", tarGz(entries), "java", "");
        assertEquals(405, result.getCode(), "msg=" + result.getMsg());
        assertTrue(result.getMsg().contains("i18n.invalid_agent_upgrade_package.4b1e"), "msg=" + result.getMsg());
        verifyNoInteractions(agentPackageService);
    }

    /**
     * 旧的单文件 agent jar 上传不受影响（Java 槽）
     */
    @Test
    public void uploadAgentJarIntoJavaSlot() throws IOException {
        IJsonMessage<String> result = upload("agent-2.11.17.jar", validAgentJar(), "java", "");
        assertEquals(200, result.getCode(), "msg=" + result.getMsg());
        verify(agentPackageService).save(eq(AgentEngine.JAVA), any(File.class), eq(JAVA_VERSION), anyString());
    }

    /**
     * 模拟分片合并后的上传入口（单分片）
     */
    private IJsonMessage<String> upload(String fileName, byte[] content, String engine, String platform) throws IOException {
        String sliceId = "slice-" + System.nanoTime();
        File items = FileUtil.file(userTempPath, "slice", sliceId, "items");
        FileUtil.mkdir(items);
        FileUtil.writeBytes(content, FileUtil.file(items, fileName + ".0"));
        BaseServerController.SHARDING_IDS.put(sliceId, "test");
        try {
            return controller.uploadAgent(sliceId, 1, DigestUtil.md5Hex(content), engine, platform);
        } finally {
            BaseServerController.SHARDING_IDS.remove(sliceId);
        }
    }

    /**
     * Java 插件端发布包 tar.gz（与 modules/agent 的 release.xml 打包结构一致：根目录 bin/conf/lib，
     * lib 下 agent-&lt;ver&gt;.jar，没有 bin/agent）
     */
    private byte[] javaReleaseTarGz() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("bin/Agent.sh", "#!/bin/sh\necho java agent\n".getBytes(StandardCharsets.UTF_8));
        entries.put("bin/Service.sh", "#!/bin/sh\n".getBytes(StandardCharsets.UTF_8));
        entries.put("conf/application.yml", "jpom:\n".getBytes(StandardCharsets.UTF_8));
        entries.put("lib/agent-" + JAVA_VERSION + ".jar", validAgentJar());
        return tarGz(entries);
    }

    /**
     * 可通过 checkJpomJar 校验的最小 agent jar：MANIFEST 带版本/打包时间/最低兼容/Main-Class，
     * 并带 BOOT-INF/classes/.../JpomAgentApplication.class 条目
     */
    private byte[] validAgentJar() throws IOException {
        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes();
        attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        attributes.put(Attributes.Name.IMPLEMENTATION_VERSION, JAVA_VERSION);
        attributes.put(new Attributes.Name("Jpom-Timestamp"), JAVA_TIME_STAMP);
        attributes.put(Attributes.Name.MAIN_CLASS, "java.lang.Object");
        attributes.put(new Attributes.Name("Jpom-Min-Version"), "2.11.0");
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(outputStream, manifest)) {
            jar.putNextEntry(new ZipEntry("BOOT-INF/classes/org/dromara/jpom/JpomAgentApplication.class"));
            jar.write(new byte[]{1, 2, 3});
            jar.closeEntry();
        }
        return outputStream.toByteArray();
    }

    private byte[] tarGz(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        try (GzipCompressorOutputStream gzip = new GzipCompressorOutputStream(outputStream);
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
        return outputStream.toByteArray();
    }
}
