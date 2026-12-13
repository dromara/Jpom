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

import cn.hutool.core.io.IoUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * zip/jar 载体读取器
 *
 * <p>两种包共用同一套容器读取逻辑：</p>
 * <ul>
 *     <li>Go 插件端旧格式在线升级容器（{@code agent-go-<ver>-upgrade-<os>-<arch>.jar}）：元信息在
 *     容器内 {@code go-agent/agent.json}，同时保留 MANIFEST 以兼容旧版 Server 的
 *     {@code JpomManifest#checkJpomJar}。该格式已弃用（下一个大版本移除），但 2.x 必须继续可读。</li>
 *     <li>Java 插件端发布包（{@code agent-<ver>-release.jar}）：元信息在 {@code META-INF/MANIFEST.MF}。</li>
 * </ul>
 *
 * <p>解析顺序与历史实现完全一致：先找 {@code go-agent/agent.json}，找到即按 Go 容器返回；
 * 否则读 MANIFEST 按 Java 插件端处理。</p>
 *
 * @author jpom
 * @since 2.11.16.3
 */
class ZipAgentPackageReader implements AgentPackageReader {

    @Override
    public AgentPackageFormat format() {
        return AgentPackageFormat.ZIP;
    }

    @Override
    public AgentPackageInfo read(File file) throws IOException {
        AgentPackageInfo info = new AgentPackageInfo();
        info.setFileName(file.getName());
        info.setSize(file.length());
        info.setFormat(AgentPackageFormat.ZIP);
        try (ZipFile zipFile = new ZipFile(file)) {
            ZipEntry goManifest = findEntry(zipFile, AgentPackageResolver.GO_CONTAINER_MANIFEST);
            if (goManifest != null) {
                info.setEngine(AgentEngine.GO);
                parseGoManifest(zipFile, goManifest, info);
                return info;
            }
            ZipEntry javaManifest = findEntry(zipFile, "META-INF/MANIFEST.MF");
            if (javaManifest != null) {
                try (InputStream inputStream = zipFile.getInputStream(javaManifest)) {
                    Manifest manifest = new Manifest(inputStream);
                    Attributes attributes = manifest.getMainAttributes();
                    info.setEngine(AgentEngine.JAVA);
                    info.setVersion(AgentPackageResolver.normalizeVersion(attributes.getValue(Attributes.Name.IMPLEMENTATION_VERSION)));
                    info.setTimeStamp(StrUtil.trimToNull(attributes.getValue("Jpom-Timestamp")));
                    info.setMinVersion(StrUtil.trimToNull(attributes.getValue("Jpom-Min-Version")));
                }
            }
            return info;
        }
    }

    /**
     * 容器条目名归一化（去掉不同打包工具产生的 {@code ./} 前缀）
     *
     * @param entryName 原始条目名
     * @return 归一化条目名
     */
    static String normalizeEntryName(String entryName) {
        String name = entryName;
        while (name.startsWith("./")) {
            name = name.substring(2);
        }
        return name;
    }

    /**
     * 查找容器条目（兼容 {@code ./go-agent/agent.json} 与大小写差异）
     *
     * @param zipFile 容器
     * @param name    条目名
     * @return 条目，不存在返回 null
     */
    static ZipEntry findEntry(ZipFile zipFile, String name) {
        ZipEntry entry = zipFile.getEntry(name);
        if (entry != null) {
            return entry;
        }
        Enumeration<? extends ZipEntry> entries = zipFile.entries();
        while (entries.hasMoreElements()) {
            ZipEntry current = entries.nextElement();
            if (StrUtil.equalsIgnoreCase(normalizeEntryName(current.getName()), name)) {
                return current;
            }
        }
        return null;
    }

    /**
     * 解析旧格式容器内的 {@code go-agent/agent.json}
     *
     * @param zipFile    容器
     * @param goManifest agent.json 条目
     * @param info       包信息（就地填充）
     * @throws IOException 读取失败
     */
    static void parseGoManifest(ZipFile zipFile, ZipEntry goManifest, AgentPackageInfo info) throws IOException {
        String content;
        try (InputStream inputStream = zipFile.getInputStream(goManifest)) {
            content = IoUtil.read(inputStream, StandardCharsets.UTF_8);
        }
        JSONObject meta = StrUtil.isBlank(content) ? null : JSONObject.parseObject(content);
        if (meta == null) {
            return;
        }
        info.setVersion(AgentPackageResolver.normalizeVersion(meta.getString("version")));
        info.setTimeStamp(StrUtil.trimToNull(meta.getString("timeStamp")));
        info.setMinVersion(StrUtil.trimToNull(meta.getString("minVersion")));
        info.setPlatform(StrUtil.trimToNull(meta.getString("platform")));
        String sha256 = StrUtil.trimToNull(meta.getString("sha256"));
        info.setSha256(StrUtil.isEmpty(sha256) ? null : sha256.toLowerCase());
    }
}
