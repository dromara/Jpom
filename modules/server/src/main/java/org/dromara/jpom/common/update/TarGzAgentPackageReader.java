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

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * tar.gz 载体读取器（Go 插件端发布包兼在线升级包）
 *
 * <p>发布包布局与升级包布局是同一份：</p>
 * <ul>
 *     <li>必须存在且仅存在一个 {@code <root>/bin/agent}（Windows 为 {@code <root>/bin/agent.exe}）；</li>
 *     <li>可选白名单脚本 {@code <root>/bin/AgentGo.sh}、{@code <root>/bin/install-service.sh}、
 *     {@code <root>/bin/AgentGo.bat}，其它条目一律忽略（服务端只读元信息，绝不覆盖 conf/data/logs）；</li>
 *     <li>条目名禁止 {@code ..}、绝对路径与符号链接（防路径穿越）。</li>
 * </ul>
 *
 * <p>元信息不来自旁挂文件，而是可执行文件尾部 trailer（见 {@link AgentExecutableTrailer}）：
 * 因此这里把 {@code bin/agent} 解到临时文件后再按文件尾定位 trailer 并流式校验 body sha256，
 * 校验通过才认为这是合法升级包。</p>
 *
 * @author jpom
 * @since 2.11.16.3
 */
class TarGzAgentPackageReader implements AgentPackageReader {

    /**
     * 包内可执行文件目录
     */
    public static final String BIN_DIR = "bin";
    /**
     * Linux/macOS 可执行文件名
     */
    public static final String AGENT_BINARY = "agent";
    /**
     * Windows 可执行文件名
     */
    public static final String AGENT_BINARY_EXE = "agent.exe";
    /**
     * 单个可执行文件解包上限（防 gzip 炸弹把磁盘写满）
     */
    private static final long MAX_BINARY_SIZE = 512L * 1024 * 1024;
    /**
     * 整包解压总量上限（只统计条目标称大小，未命中可执行文件时不写盘）
     */
    private static final long MAX_TOTAL_SIZE = 2L * 1024 * 1024 * 1024;
    /**
     * 单次拷贝缓冲区
     */
    private static final int BUFFER_SIZE = 64 * 1024;

    @Override
    public AgentPackageFormat format() {
        return AgentPackageFormat.TAR_GZ;
    }

    @Override
    public AgentPackageInfo read(File file) throws IOException {
        AgentPackageInfo info = new AgentPackageInfo();
        info.setFileName(file.getName());
        info.setSize(file.length());
        info.setFormat(AgentPackageFormat.TAR_GZ);
        String[] binaryName = new String[1];
        File binary = this.extractAgentBinary(file, binaryName);
        try {
            AgentExecutableTrailer.Meta meta = AgentExecutableTrailer.read(binary);
            if (meta == null) {
                throw new IOException("missing or invalid trailer in " + BIN_DIR + "/" + AGENT_BINARY);
            }
            String version = AgentPackageResolver.normalizeVersion(meta.getVersion());
            if (StrUtil.isBlank(version)) {
                throw new IOException("missing version in trailer");
            }
            if (StrUtil.isBlank(meta.getPlatform())) {
                throw new IOException("missing platform in trailer");
            }
            info.setEngine(AgentEngine.GO);
            info.setVersion(version);
            // 旧字段 timeStamp 继续填充，界面的「打包时间」列不需要区分载体格式
            info.setTimeStamp(meta.getBuildTime());
            info.setBuildTime(meta.getBuildTime());
            info.setMinVersion(meta.getMinVersion());
            info.setPlatform(StrUtil.trim(meta.getPlatform()));
            // 可执行文件名必须与包声明的平台一致：Windows 只能是 bin/agent.exe，否则节点侧会以
            // 「缺少当前平台可执行文件」拒绝，服务端先一步拦住，避免下发后才失败。
            String expectedName = StrUtil.startWithIgnoreCase(StrUtil.trim(meta.getPlatform()), "windows")
                ? AGENT_BINARY_EXE : AGENT_BINARY;
            if (!StrUtil.equals(expectedName, binaryName[0])) {
                throw new IOException("binary name mismatch: package declares " + meta.getPlatform()
                    + " but contains " + BIN_DIR + "/" + binaryName[0]);
            }
            info.setSha256(meta.getBodySha256());
            return info;
        } finally {
            FileUtil.del(binary);
        }
    }

    /**
     * 扫描 tar.gz 并解出唯一的 {@code <root>/bin/agent[.exe]}
     *
     * @param file tar.gz 文件
     * @return 解出的临时文件（调用方负责删除）
     * @throws IOException 归档损坏、条目非法、缺少可执行文件或存在多个可执行文件
     */
    private File extractAgentBinary(File file, String[] binaryNameHolder) throws IOException {
        File binary = null;
        long total = 0;
        try (InputStream inputStream = new BufferedInputStream(new FileInputStream(file));
             GzipCompressorInputStream gzip = new GzipCompressorInputStream(inputStream);
             TarArchiveInputStream tar = new TarArchiveInputStream(gzip)) {
            TarArchiveEntry entry;
            while ((entry = tar.getNextTarEntry()) != null) {
                String name = normalizeEntryName(entry.getName());
                if (StrUtil.isEmpty(name)) {
                    continue;
                }
                checkEntryName(name);
                if (entry.isSymbolicLink() || entry.isLink()) {
                    throw new IOException("symbolic link not allowed: " + name);
                }
                if (entry.isDirectory()) {
                    continue;
                }
                total += Math.max(entry.getSize(), 0L);
                if (total > MAX_TOTAL_SIZE) {
                    throw new IOException("package too large: " + file.getName());
                }
                if (!isAgentBinary(name)) {
                    // 白名单脚本之外的条目一律忽略：只读元信息，不解包覆盖任何运行目录
                    continue;
                }
                if (binary != null) {
                    throw new IOException("multiple " + BIN_DIR + "/" + AGENT_BINARY + " in package: " + file.getName());
                }
                if (entry.getSize() > MAX_BINARY_SIZE) {
                    throw new IOException("agent binary too large: " + entry.getSize());
                }
                binary = writeTempEntry(tar, entry);
                String[] segments = StrUtil.splitToArray(name, '/');
                binaryNameHolder[0] = segments[2];
            }
        } catch (IOException e) {
            FileUtil.del(binary);
            throw e;
        }
        if (binary == null) {
            throw new IOException("missing " + BIN_DIR + "/" + AGENT_BINARY + " in package: " + file.getName());
        }
        return binary;
    }

    /**
     * 校验条目名：拒绝绝对路径与 {@code ..}（路径穿越）
     *
     * @param name 归一化后的条目名
     * @throws IOException 条目名非法
     */
    private void checkEntryName(String name) throws IOException {
        if (name.startsWith("/") || name.startsWith("\\") || name.matches("^[A-Za-z]:.*")) {
            throw new IOException("absolute path not allowed: " + name);
        }
        for (String segment : StrUtil.splitToArray(name, '/')) {
            if ("..".equals(segment)) {
                throw new IOException("path traversal not allowed: " + name);
            }
        }
    }

    /**
     * 是否为目标可执行文件：恰好一个根目录下的 {@code bin/agent} 或 {@code bin/agent.exe}
     *
     * @param name 归一化后的条目名
     * @return true 是可执行文件
     */
    static boolean isAgentBinary(String name) {
        String[] segments = StrUtil.splitToArray(name, '/');
        if (segments.length != 3) {
            return false;
        }
        if (!StrUtil.equals(BIN_DIR, segments[1])) {
            return false;
        }
        // 大小写敏感：Go 端按平台精确匹配 bin/agent[.exe]，服务端不再放宽，避免「服务端收、节点拒」。
        String fileName = segments[2];
        return StrUtil.equals(AGENT_BINARY, fileName) || StrUtil.equals(AGENT_BINARY_EXE, fileName);
    }

    /**
     * 判断 tar.gz 是否是 Go 插件端发布包（含唯一 {@code <root>/bin/agent[.exe]}）
     *
     * <p>只做包布局判定，不做 trailer / 平台校验（校验在 {@link #read(File)} 与
     * {@code AgentPackageResolver#validateGoPackage}）；上传入口据此按包内容区分 Java 与 Go 包，
     * 不能按文件头把 tar.gz 一律当成 Go 包（Java 插件端发布包自 2.11.14 起同样是 tar.gz，
     * 内含 {@code lib/agent*.jar}，没有 {@code bin/agent}）。</p>
     *
     * @param file tar.gz 文件
     * @return true 是 Go 插件端发布包布局
     * @throws IOException 归档损坏
     */
    static boolean hasAgentBinary(File file) throws IOException {
        return scanEntries(file, TarGzAgentPackageReader::isAgentBinary);
    }

    /**
     * 判断 tar.gz 是否是 Java 插件端发布包（含 {@code lib/agent*.jar}）
     *
     * <p>匹配口径与 {@code JpomManifest#tarGzFileFind} 的提取规则保持一致（根目录下
     * {@code lib/agent*.jar}，大小写不敏感），否则会被判定为 Java 包却在提取时找不到 jar。</p>
     *
     * @param file tar.gz 文件
     * @return true 是 Java 插件端发布包布局
     * @throws IOException 归档损坏
     */
    static boolean hasJavaAgentJar(File file) throws IOException {
        return scanEntries(file, rawName -> {
            String name = rawName.replace('\\', '/');
            while (name.startsWith("/")) {
                name = name.substring(1);
            }
            String lower = name.toLowerCase(Locale.ROOT);
            return lower.startsWith("lib/agent") && lower.endsWith(".jar");
        });
    }

    /**
     * 流式扫描 tar.gz 条目名，命中即返回（不解包、不落盘）
     *
     * @param file    tar.gz 文件
     * @param matcher 条目名匹配器（入参为归一化后的条目名）
     * @return true 命中
     * @throws IOException 归档损坏
     */
    private static boolean scanEntries(File file, Predicate<String> matcher) throws IOException {
        try (InputStream inputStream = new BufferedInputStream(new FileInputStream(file));
             GzipCompressorInputStream gzip = new GzipCompressorInputStream(inputStream);
             TarArchiveInputStream tar = new TarArchiveInputStream(gzip)) {
            TarArchiveEntry entry;
            while ((entry = tar.getNextTarEntry()) != null) {
                if (entry.isDirectory() || entry.isSymbolicLink() || entry.isLink()) {
                    continue;
                }
                String name = normalizeEntryName(entry.getName());
                if (StrUtil.isEmpty(name)) {
                    continue;
                }
                if (matcher.test(name)) {
                    return true;
                }
            }
        }
        return false;
    }

    private File writeTempEntry(TarArchiveInputStream tar, TarArchiveEntry entry) throws IOException {
        File temp = File.createTempFile("jpom-agent-", ".bin");
        try (OutputStream outputStream = new BufferedOutputStream(new FileOutputStream(temp))) {
            byte[] buffer = new byte[BUFFER_SIZE];
            long written = 0;
            int read;
            while ((read = tar.read(buffer)) != -1) {
                written += read;
                if (written > MAX_BINARY_SIZE) {
                    throw new IOException("agent binary too large: " + entry.getName());
                }
                outputStream.write(buffer, 0, read);
            }
        } catch (IOException e) {
            FileUtil.del(temp);
            throw e;
        }
        return temp;
    }

    /**
     * 条目名归一化：去掉不同打包工具产生的 {@code ./} 前缀
     *
     * @param entryName 原始条目名
     * @return 归一化条目名
     */
    static String normalizeEntryName(String entryName) {
        String name = StrUtil.nullToEmpty(entryName);
        while (name.startsWith("./")) {
            name = name.substring(2);
        }
        return name;
    }
}
