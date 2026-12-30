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

import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.util.PlatformUtil;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 插件端在线升级包解析与兼容性校验工具
 *
 * <p>纯工具类，不依赖 Spring/数据库，便于单元测试。</p>
 *
 * <p>升级包有两种载体，按文件头魔法字节分派（{@link AgentPackageFormat#detect(File)}），
 * 不依赖扩展名：</p>
 * <ul>
 *     <li>zip/jar 容器：Go 插件端旧格式升级容器（容器内 go-agent/agent.json 提供版本、最低兼容版本、
 *     平台与可执行文件 sha256，MANIFEST 保留以兼容旧版 Server 的 JpomManifest#checkJpomJar）
 *     与 Java 插件端发布包（MANIFEST 提供元信息）；</li>
 *     <li>tar.gz：Go 插件端发布包兼在线升级包，元信息在包内 {@code <root>/bin/agent} 尾部 trailer。</li>
 * </ul>
 *
 * <p>具体读取逻辑在 {@link ZipAgentPackageReader} 与 {@link TarGzAgentPackageReader}，
 * 本类只负责分派与「包 ↔ 节点」兼容校验，业务代码不再按扩展名/引擎分叉。</p>
 *
 * @author jpom
 * @since 2.11.13
 */
public final class AgentPackageResolver {

    /**
     * Go 升级容器内元信息条目
     */
    public static final String GO_CONTAINER_MANIFEST = "go-agent/agent.json";
    /**
     * Go 插件端包文件名前缀（发布包 agent-go-&lt;ver&gt;-release-... 与旧格式升级容器
     * agent-go-&lt;ver&gt;-upgrade-... 共用；包类型只由内容判定，不看文件名）
     */
    public static final String GO_UPGRADE_FILE_PREFIX = "agent-go-";
    /**
     * Go 升级容器文件名后缀（linux/amd64 兼容别名；多平台使用 {@code -upgrade-<os>-<arch>.jar}）
     *
     * <p>旧格式：2.x 继续可读，下一个大版本移除（DEPRECATED-REMOVAL-3.0）。</p>
     */
    public static final String GO_UPGRADE_FILE_SUFFIX = "-upgrade.jar";
    /**
     * 未上报/未指定平台时按 linux/amd64 处理（旧版 Server/旧版 Go 插件端兼容口径）
     */
    public static final String DEFAULT_PLATFORM = "linux/amd64";
    /**
     * Go 升级容器内可执行文件目录
     */
    public static final String GO_BIN_DIR = "go-agent/bin/";
    /**
     * 下载中心 URL 中的版本号片段，例如 /release/2.11.13/ 或 /beta/2.11.13.1/
     */
    private static final Pattern VERSION_IN_URL = Pattern.compile("/(\\d+\\.\\d+\\.\\d+(?:\\.\\d+)?)");

    private AgentPackageResolver() {
    }

    /**
     * 取出 /info 响应中的 manifest 对象（兼容 data 直接就是 manifest 的旧实现）
     *
     * @param infoData /info 响应的 data
     * @return manifest，可能为 null
     */
    public static JSONObject manifest(JSONObject infoData) {
        if (infoData == null) {
            return null;
        }
        JSONObject manifest = infoData.getJSONObject("manifest");
        return manifest == null ? infoData : manifest;
    }

    /**
     * 判断节点运行引擎
     *
     * <p>优先使用 manifest.engine；旧版 Go 插件端没有该字段时使用 manifest.jarFile 兜底：
     * Java 插件端运行文件一定是 .jar，Go 插件端是平台可执行文件。</p>
     *
     * @param infoData /info 响应的 data
     * @return 引擎，无法判断时按 Java 处理（保持旧行为）
     */
    public static AgentEngine resolveEngine(JSONObject infoData) {
        JSONObject manifest = manifest(infoData);
        if (manifest == null) {
            return AgentEngine.JAVA;
        }
        String engine = manifest.getString("engine");
        if (StrUtil.isNotBlank(engine)) {
            return AgentEngine.parse(engine);
        }
        String jarFile = manifest.getString("jarFile");
        if (StrUtil.isNotBlank(jarFile) && !StrUtil.endWithIgnoreCase(jarFile, ".jar")) {
            return AgentEngine.GO;
        }
        return AgentEngine.JAVA;
    }

    /**
     * 构建节点能力标识（Go 插件端 /info manifest.capabilities 中出现）
     */
    public static final String CAPABILITY_BUILD = "build";

    /**
     * 读取节点声明的能力集合
     * <p>
     * 老版本插件端没有该字段，返回空集合（等价于不具备任何可选能力），
     * 避免用版本号比较判断能力。
     *
     * @param infoData /info 响应的 data
     * @return 小写能力集合，永不为 null
     */
    public static Set<String> resolveCapabilities(JSONObject infoData) {
        JSONObject manifest = manifest(infoData);
        if (manifest == null) {
            return Collections.emptySet();
        }
        JSONArray array = manifest.getJSONArray("capabilities");
        if (array == null || array.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> capabilities = new LinkedHashSet<>();
        array.forEach(item -> {
            if (item != null) {
                String value = StrUtil.trim(StrUtil.toStringOrNull(item));
                if (StrUtil.isNotEmpty(value)) {
                    capabilities.add(value.toLowerCase(Locale.ROOT));
                }
            }
        });
        return capabilities;
    }

    /**
     * 节点是否具备指定能力
     *
     * @param infoData   /info 响应的 data
     * @param capability 能力标识
     * @return true 具备
     */
    public static boolean hasCapability(JSONObject infoData, String capability) {
        String value = StrUtil.emptyToDefault(capability, StrUtil.EMPTY).toLowerCase(Locale.ROOT);
        return resolveCapabilities(infoData).contains(value);
    }

    /**
     * 节点当前版本号
     *
     * @param infoData /info 响应的 data
     * @return 版本号，可能为 null
     */
    public static String resolveVersion(JSONObject infoData) {
        JSONObject manifest = manifest(infoData);
        return manifest == null ? null : normalizeVersion(manifest.getString("version"));
    }

    /**
     * 节点打包时间
     *
     * @param infoData /info 响应的 data
     * @return 打包时间，可能为 null
     */
    public static String resolveTimeStamp(JSONObject infoData) {
        JSONObject manifest = manifest(infoData);
        return manifest == null ? null : StrUtil.trimToNull(manifest.getString("timeStamp"));
    }

    /**
     * 解析节点运行平台（os/arch）
     *
     * <p>优先取 manifest.platform（Go 2.11.13.2-beta 起上报，如 linux/arm64）；旧版 Go 插件端
     * 只有 osName 时按 {@code arch + osName} 映射（Linux→linux、Windows→windows、Mac OS X→darwin，
     * 与 Java 插件端 osName 兼容值一致）。两者都没有时返回 null，由调用方按 legacy 处理
     * （仅允许 linux/amd64）。</p>
     *
     * @param infoData /info 响应的 data
     * @return 规范化平台（小写 os/arch），无法识别返回 null
     */
    public static String resolvePlatform(JSONObject infoData) {
        JSONObject manifest = manifest(infoData);
        if (manifest == null) {
            return null;
        }
        String platform = normalizePlatform(manifest.getString("platform"));
        if (StrUtil.isNotBlank(platform)) {
            return platform;
        }
        String arch = normalizeArch(manifest.getString("arch"));
        if (StrUtil.isBlank(arch)) {
            return null;
        }
        String os = normalizeOs(manifest.getString("osName"));
        if (StrUtil.isBlank(os)) {
            return null;
        }
        return os + "/" + arch;
    }

    /**
     * 节点 /info 是否上报了平台相关信息（platform 或 arch）
     *
     * <p>用于区分“旧版节点未上报平台（legacy，仅允许 linux/amd64）”与“上报了但无法识别
     * （例如未知 osName/非法 platform，应拒绝并提示手动上传）”。</p>
     *
     * @param infoData /info 响应的 data
     * @return true 表示存在平台相关字段
     */
    public static boolean hasPlatformInfo(JSONObject infoData) {
        JSONObject manifest = manifest(infoData);
        if (manifest == null) {
            return false;
        }
        return StrUtil.isNotBlank(manifest.getString("platform")) || StrUtil.isNotBlank(manifest.getString("arch"));
    }

    /**
     * 规范化平台字符串（os/arch，忽略大小写与首尾空白）
     *
     * @param platform 平台，例如 linux/amd64、Linux/ARM64
     * @return 规范化平台（小写、arch 别名归一），非法格式返回 null
     */
    public static String normalizePlatform(String platform) {
        return PlatformUtil.normalizePlatform(platform);
    }

    /**
     * 规范化系统名称（兼容 Java 插件端 osName 与 Go runtime.GOOS）
     *
     * @param osName 系统名称
     * @return 规范化系统名（linux/windows/darwin 等），无法识别返回 null
     */
    public static String normalizeOs(String osName) {
        return PlatformUtil.normalizeOs(osName);
    }

    /**
     * 规范化 CPU 架构（兼容 Go runtime.GOARCH 与常见别名）
     *
     * @param arch 架构
     * @return 规范化架构（amd64/arm64 等），无法识别返回 null
     */
    public static String normalizeArch(String arch) {
        return PlatformUtil.normalizeArch(arch);
    }

    /**
     * Go 升级容器内对应平台的可执行文件路径
     *
     * @param platform 平台（os/arch）
     * @return 容器内路径，例如 go-agent/bin/go-agent-linux-arm64（windows 带 .exe）
     */
    public static String platformExecutableName(String platform) {
        String normalized = normalizePlatform(platform);
        if (StrUtil.isBlank(normalized)) {
            return null;
        }
        int index = normalized.indexOf('/');
        String os = normalized.substring(0, index);
        String arch = normalized.substring(index + 1);
        return GO_BIN_DIR + "go-agent-" + os + "-" + arch + ("windows".equals(os) ? ".exe" : "");
    }

    /**
     * 载体格式 --> 读取器（装配点：新增载体只需在此注册一行）
     */
    private static final Map<AgentPackageFormat, AgentPackageReader> READERS = registerReaders();

    private static Map<AgentPackageFormat, AgentPackageReader> registerReaders() {
        AgentPackageReader[] readers = {new ZipAgentPackageReader(), new TarGzAgentPackageReader()};
        Map<AgentPackageFormat, AgentPackageReader> map = new EnumMap<>(AgentPackageFormat.class);
        for (AgentPackageReader reader : readers) {
            map.put(reader.format(), reader);
        }
        return Collections.unmodifiableMap(map);
    }

    /**
     * 解析升级包信息（按文件头魔法分派：zip/jar 容器或 tar.gz 发布包）
     *
     * <p>无法识别的字节内容仍交给 zip 读取器，保持历史「打不开就是包损坏」的提示口径；
     * tar.gz 分支会校验包布局（唯一 bin/agent、无路径穿越/符号链接）与可执行文件尾部 trailer
     * （magic、长度、body sha256）。</p>
     *
     * @param file 升级包文件
     * @return 包信息
     * @throws IOException 读取失败（不是合法的 zip/jar/tar.gz、缺少元信息、trailer 校验失败等）
     */
    public static AgentPackageInfo inspectPackage(File file) throws IOException {
        AgentPackageFormat format = AgentPackageFormat.detect(file);
        if (format == AgentPackageFormat.UNKNOWN) {
            format = AgentPackageFormat.ZIP;
        }
        AgentPackageReader reader = READERS.get(format);
        return reader.read(file);
    }

    /**
     * 判断文件是否是 Go 升级容器（旧格式：zip 内包含 go-agent/agent.json）
     *
     * <p>语义保持不变（只认 zip/jar 容器）：tar.gz 发布包不是「容器」，
     * 需要判断任意载体的 Go 包时用 {@link #inspectPackage(File)} 后看
     * {@link AgentPackageInfo#isGoAgentPackage()}。</p>
     *
     * @param file 文件
     * @return true 是 Go 容器
     */
    public static boolean isGoContainer(File file) {
        if (file == null || !file.isFile()) {
            return false;
        }
        if (AgentPackageFormat.detect(file) == AgentPackageFormat.TAR_GZ) {
            return false;
        }
        try (ZipFile zipFile = new ZipFile(file)) {
            return ZipAgentPackageReader.findEntry(zipFile, GO_CONTAINER_MANIFEST) != null;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * 按包内容识别上传包所属的插件端引擎（不看扩展名、不看载体格式）
     *
     * <p>包载体（zip/jar、tar.gz）与插件端引擎（Java、Go）是两个独立维度：Java 插件端发布包自
     * 2.11.14 起同样是 tar.gz（内含 {@code lib/agent*.jar}，没有 {@code bin/agent}），Go 插件端
     * 发布包也是 tar.gz（内含 {@code <root>/bin/agent[.exe]}）；zip/jar 既可能是 Java 插件端包，
     * 也可能是 Go 旧格式升级容器（容器内 {@code go-agent/agent.json}）。</p>
     *
     * <p>上传入口必须用本方法按包内容判定引擎，不能按文件头把 tar.gz 一律当成 Go 包
     * （2026-12-13 的回归：Java 发布包 tar.gz 被送进 Go 布局校验，报 missing bin/agent）。</p>
     *
     * @param file 上传的包
     * @return 引擎；tar.gz 内容无法识别（既没有 {@code bin/agent} 也没有 {@code lib/agent*.jar}）
     * 或归档损坏时返回 null
     */
    public static AgentEngine resolveUploadEngine(File file) {
        if (file == null || !file.isFile()) {
            return null;
        }
        AgentPackageFormat format = AgentPackageFormat.detect(file);
        if (format == AgentPackageFormat.TAR_GZ) {
            try {
                if (TarGzAgentPackageReader.hasAgentBinary(file)) {
                    return AgentEngine.GO;
                }
                if (TarGzAgentPackageReader.hasJavaAgentJar(file)) {
                    return AgentEngine.JAVA;
                }
            } catch (IOException e) {
                return null;
            }
            return null;
        }
        // zip/jar 与无法识别的字节：保持历史行为（Go 容器按 Go 处理，其余交给 Java 分支的
        // zipFileFind / checkJpomJar 报「不是安装包」或校验失败）
        return isGoContainer(file) ? AgentEngine.GO : AgentEngine.JAVA;
    }

    /**
     * 校验升级包与节点是否兼容（无节点平台信息，按 legacy 规则处理）
     *
     * @param info             升级包信息
     * @param nodeEngine       节点引擎
     * @param nodeVersion      节点当前版本
     * @param allowedDowngrade 是否允许降级（jpom.system.allowed-downgrade）
     * @return 检查结果
     * @see #verify(AgentPackageInfo, AgentEngine, String, String, boolean)
     */
    public static PackageCheckResult verify(AgentPackageInfo info, AgentEngine nodeEngine, String nodeVersion, boolean allowedDowngrade) {
        return verify(info, nodeEngine, null, nodeVersion, allowedDowngrade);
    }

    /**
     * 校验升级包与节点是否兼容
     *
     * <p>Go 节点：先校验平台（容器 platform 与节点 platform 完全一致；容器/节点未上报平台时
     * 按 legacy 处理，仅允许 linux/amd64），再对齐 Java 的版本规则：版本相同、最低兼容版本、
     * 禁止降级。Java 节点完全保持原有行为（平台参数被忽略，版本重复/最低兼容/降级仍由
     * Agent 端校验），服务端只拦截引擎不匹配（避免把 Go 容器发给 Java 节点、或把 Java 包发给
     * Go 节点）。</p>
     *
     * @param info             升级包信息
     * @param nodeEngine       节点引擎
     * @param nodePlatform     节点平台（os/arch，null/空表示旧版节点未上报，按 linux/amd64 legacy 处理）
     * @param nodeVersion      节点当前版本
     * @param allowedDowngrade 是否允许降级（jpom.system.allowed-downgrade）
     * @return 检查结果
     */
    public static PackageCheckResult verify(AgentPackageInfo info, AgentEngine nodeEngine, String nodePlatform, String nodeVersion, boolean allowedDowngrade) {
        if (info == null || StrUtil.isBlank(info.getVersion())) {
            return PackageCheckResult.INVALID_PACKAGE;
        }
        if (nodeEngine != null && info.getEngine() != nodeEngine) {
            return PackageCheckResult.ENGINE_MISMATCH;
        }
        if (nodeEngine != AgentEngine.GO) {
            return PackageCheckResult.OK;
        }
        // 平台校验：节点平台缺失（旧版节点）按 linux/amd64 legacy 处理；容器平台缺失同样视为 legacy 容器
        String platform = normalizePlatform(nodePlatform);
        boolean legacyNode = StrUtil.isBlank(platform);
        if (legacyNode) {
            platform = DEFAULT_PLATFORM;
        }
        String packagePlatform = normalizePlatform(info.getPlatform());
        if (StrUtil.isBlank(packagePlatform)) {
            // legacy 容器（未声明 platform）：仅允许 linux/amd64 节点
            if (!DEFAULT_PLATFORM.equals(platform)) {
                return PackageCheckResult.PLATFORM_MISMATCH;
            }
        } else if (!StrUtil.equals(packagePlatform, platform)) {
            return PackageCheckResult.PLATFORM_MISMATCH;
        }
        String currentVersion = normalizeVersion(nodeVersion);
        if (StrUtil.isNotBlank(currentVersion) && StrUtil.equals(info.getVersion(), currentVersion)) {
            return PackageCheckResult.SAME_VERSION;
        }
        if (StrUtil.isNotBlank(currentVersion)
            && StrUtil.isNotBlank(info.getMinVersion())
            && StrUtil.compareVersion(currentVersion, normalizeVersion(info.getMinVersion())) < 0) {
            return PackageCheckResult.MIN_VERSION;
        }
        if (!allowedDowngrade
            && StrUtil.isNotBlank(currentVersion)
            && StrUtil.compareVersion(info.getVersion(), currentVersion) < 0) {
            return PackageCheckResult.DOWNGRADE;
        }
        return PackageCheckResult.OK;
    }

    /**
     * Go 升级容器兼容别名文件名：agent-go-&lt;version&gt;-upgrade.jar（等价 linux/amd64 容器）
     *
     * @param version 版本号（可带 v 前缀）
     * @return 文件名
     */
    public static String goUpgradeFileName(String version) {
        return StrUtil.format("{}{}{}", GO_UPGRADE_FILE_PREFIX, normalizeVersion(version), GO_UPGRADE_FILE_SUFFIX);
    }

    /**
     * Go 升级容器文件名：agent-go-&lt;version&gt;-upgrade-&lt;os&gt;-&lt;arch&gt;.jar
     *
     * <p>platform 为空时返回 linux/amd64 兼容别名（agent-go-&lt;version&gt;-upgrade.jar）。</p>
     *
     * @param version  版本号（可带 v 前缀）
     * @param platform 平台（os/arch）
     * @return 文件名
     */
    public static String goUpgradeFileName(String version, String platform) {
        String normalized = normalizePlatform(platform);
        if (StrUtil.isBlank(normalized)) {
            return goUpgradeFileName(version);
        }
        int index = normalized.indexOf('/');
        return StrUtil.format("{}{}-upgrade-{}-{}.jar",
            GO_UPGRADE_FILE_PREFIX, normalizeVersion(version), normalized.substring(0, index), normalized.substring(index + 1));
    }

    /**
     * Go 插件端发布包文件名：agent-go-&lt;version&gt;-release-&lt;os&gt;-&lt;arch&gt;.tar.gz
     *
     * <p>2.11.16.3 起发布包同时就是在线升级包，服务端下载后按这个名字落盘，便于与旧格式
     * agent-go-&lt;version&gt;-upgrade-&lt;os&gt;-&lt;arch&gt;.jar 区分（同一槽位内按包内容判定格式）。</p>
     *
     * @param version  版本号（可带 v 前缀）
     * @param platform 平台（os/arch），为空按 linux/amd64 处理
     * @return 发布包文件名
     */
    public static String goAgentFileName(String version, String platform) {
        String normalized = normalizePlatform(platform);
        if (StrUtil.isBlank(normalized)) {
            normalized = DEFAULT_PLATFORM;
        }
        int index = normalized.indexOf('/');
        return StrUtil.format("{}{}-release-{}-{}.tar.gz",
            GO_UPGRADE_FILE_PREFIX, normalizeVersion(version), normalized.substring(0, index), normalized.substring(index + 1));
    }

    /**
     * 从 Java 插件端下载地址推导同版本目录下的 Go 升级容器地址。
     *
     * <p>下载中心（d2.jpom.download / R2 / 授权下载域名）会把同一版本的全部产物放在同一目录，
     * 例如 agentUrl=https://d2.jpom.download/release/2.11.13/agent-2.11.13-release.zip
     * 推导为 https://d2.jpom.download/release/2.11.13/agent-go-2.11.13-upgrade.jar。
     * 自动下载场景下 agentUrl 已由 cn.keepbx.jpom.Type#getRemoteUrl 处理授权 token 替换，
     * 这里只替换最后一段文件名并保留 query（token）。</p>
     *
     * @param javaAgentUrl Java 插件端下载地址
     * @param version      版本号（可带 v 前缀）
     * @return Go 升级容器地址（linux/amd64 兼容别名），无法推导时返回 null
     */
    public static String buildGoUpgradeUrl(String javaAgentUrl, String version) {
        return buildGoUpgradeAliasUrl(javaAgentUrl, version);
    }

    /**
     * 从 Java 插件端下载地址推导同版本目录下指定平台的 Go 升级容器地址。
     *
     * <p>platform 为空时回退到 linux/amd64 兼容别名 {@code agent-go-<version>-upgrade.jar}。</p>
     *
     * @param javaAgentUrl Java 插件端下载地址
     * @param version      版本号（可带 v 前缀）
     * @param platform     节点平台（os/arch）
     * @return Go 升级容器地址，无法推导时返回 null
     */
    public static String buildGoUpgradeUrl(String javaAgentUrl, String version, String platform) {
        return buildGoUpgradeUrlWithFileName(javaAgentUrl, version, goUpgradeFileName(version, platform));
    }

    /**
     * 从 Java 插件端下载地址推导 linux/amd64 兼容别名容器地址
     * （{@code agent-go-<version>-upgrade.jar}，多平台发布时仍会上传的别名副本）。
     *
     * @param javaAgentUrl Java 插件端下载地址
     * @param version      版本号（可带 v 前缀）
     * @return 别名容器地址，无法推导时返回 null
     */
    public static String buildGoUpgradeAliasUrl(String javaAgentUrl, String version) {
        return buildGoUpgradeUrlWithFileName(javaAgentUrl, version, goUpgradeFileName(version));
    }

    private static String buildGoUpgradeUrlWithFileName(String javaAgentUrl, String version, String fileName) {
        if (StrUtil.isBlank(javaAgentUrl) || StrUtil.isBlank(fileName)) {
            return null;
        }
        String url = StrUtil.trim(javaAgentUrl);
        String targetVersion = normalizeVersion(version);
        if (StrUtil.isBlank(targetVersion)) {
            return null;
        }
        int queryIndex = url.indexOf('?');
        String path = queryIndex >= 0 ? url.substring(0, queryIndex) : url;
        String query = queryIndex >= 0 ? url.substring(queryIndex) : StrUtil.EMPTY;
        int slashIndex = path.lastIndexOf('/');
        if (slashIndex < 0) {
            return null;
        }
        return StrUtil.format("{}{}{}", path.substring(0, slashIndex + 1), fileName, query);
    }

    /**
     * 从下载中心地址中解析版本号（tagName 缺失时兜底）
     *
     * @param url 下载地址
     * @return 版本号，未匹配返回 null
     */
    public static String parseVersionInUrl(String url) {
        if (StrUtil.isBlank(url)) {
            return null;
        }
        Matcher matcher = VERSION_IN_URL.matcher(url);
        return matcher.find() ? matcher.group(1) : null;
    }

    /**
     * 去掉版本号的 v 前缀与空白
     *
     * @param version 版本号
     * @return 规范化版本号，可能为空
     */
    public static String normalizeVersion(String version) {
        return StrUtil.removePrefixIgnoreCase(StrUtil.trim(version), "v");
    }

    /**
     * 校验 Go 发布包（tar.gz）结构与平台
     *
     * <p>结构部分（唯一 {@code <root>/bin/agent}、无路径穿越/符号链接、可执行文件 trailer 与
     * body sha256）已由 {@link TarGzAgentPackageReader} 在解析时校验；这里补「平台必须等于期望平台」
     * 这一步——平台来自 trailer，节点平台为空（旧版节点未上报）时按 linux/amd64 legacy 口径比较，
     * 与 {@link #verify(AgentPackageInfo, AgentEngine, String, String, boolean)} 保持一致。</p>
     *
     * @param file             发布包文件
     * @param expectedPlatform 期望平台（os/arch），可为空（按 linux/amd64 legacy 处理）
     * @return null 表示通过，否则为失败原因（供日志/错误文案拼接）
     */
    public static String validateGoPackage(File file, String expectedPlatform) {
        AgentPackageInfo info;
        try {
            info = inspectPackage(file);
        } catch (IOException e) {
            return "invalid tar.gz: " + e.getMessage();
        }
        if (!info.isGoPackage()) {
            return "not a Go agent tar.gz package: " + info.getFileName();
        }
        if (StrUtil.isBlank(info.getVersion())) {
            return "missing trailer version";
        }
        String packagePlatform = normalizePlatform(info.getPlatform());
        if (StrUtil.isBlank(packagePlatform)) {
            return "missing platform in trailer";
        }
        String expected = normalizePlatform(expectedPlatform);
        if (StrUtil.isBlank(expected)) {
            expected = DEFAULT_PLATFORM;
        }
        if (!StrUtil.equals(expected, packagePlatform)) {
            return StrUtil.format("platform mismatch: package {}, expected {}", packagePlatform, expected);
        }
        return null;
    }

    /**
     * 校验 Go 升级容器结构（不依赖旧 Server 的 JpomManifest#checkJpomJar）
     *
     * <p>旧 Server 的 checkJpomJar 使用 JarClassLoader 从 jar 根加载 Main-Class；Go 容器的
     * 空壳 Main-Class 位于 BOOT-INF/classes 下时无法加载，因此 Go 容器按容器结构本身校验：
     * MANIFEST 必备字段、BOOT-INF 空壳 class、go-agent/agent.json、至少一个 go-agent/bin 可执行文件。</p>
     *
     * @param file 容器文件
     * @return null 表示通过，否则为失败原因（供日志/错误文案拼接）
     */
    public static String validateGoContainer(File file) {
        return validateGoContainer(file, null);
    }

    /**
     * 校验 Go 升级容器结构（含期望平台）
     *
     * <p>expectedPlatform 非空时额外要求：容器 agent.json.platform 与期望平台一致，且容器内
     * 存在该平台的可执行文件 {@code go-agent/bin/go-agent-<os>-<arch>[.exe]}；期望平台为空时
     * 保持旧行为（仅要求存在任意 go-agent/bin 可执行文件，供旧数据/旧 Server 兼容）。</p>
     *
     * @param file             容器文件
     * @param expectedPlatform 期望平台（os/arch），可为空
     * @return null 表示通过，否则为失败原因（供日志/错误文案拼接）
     */
    public static String validateGoContainer(File file, String expectedPlatform) {
        try (ZipFile zipFile = new ZipFile(file)) {
            ZipEntry manifestEntry = ZipAgentPackageReader.findEntry(zipFile, "META-INF/MANIFEST.MF");
            if (manifestEntry == null) {
                return "missing META-INF/MANIFEST.MF";
            }
            Attributes attributes;
            try (InputStream inputStream = zipFile.getInputStream(manifestEntry)) {
                attributes = new Manifest(inputStream).getMainAttributes();
            }
            if (StrUtil.isBlank(attributes.getValue(Attributes.Name.IMPLEMENTATION_VERSION))
                || StrUtil.isBlank(attributes.getValue("Jpom-Timestamp"))
                || StrUtil.isBlank(attributes.getValue("Jpom-Min-Version"))) {
                return "missing MANIFEST version/timeStamp/minVersion";
            }
            if (ZipAgentPackageReader.findEntry(zipFile, "BOOT-INF/classes/org/dromara/jpom/JpomAgentApplication.class") == null) {
                return "missing BOOT-INF/classes/org/dromara/jpom/JpomAgentApplication.class";
            }
            ZipEntry goManifest = ZipAgentPackageReader.findEntry(zipFile, GO_CONTAINER_MANIFEST);
            if (goManifest == null) {
                return "missing " + GO_CONTAINER_MANIFEST;
            }
            AgentPackageInfo info = new AgentPackageInfo();
            ZipAgentPackageReader.parseGoManifest(zipFile, goManifest, info);
            if (StrUtil.isBlank(info.getVersion())) {
                return "missing go-agent version";
            }
            String containerPlatform = normalizePlatform(info.getPlatform());
            String expected = normalizePlatform(expectedPlatform);
            if (StrUtil.isNotBlank(expected)) {
                if (StrUtil.isBlank(containerPlatform)) {
                    return "missing platform in " + GO_CONTAINER_MANIFEST;
                }
                if (!StrUtil.equals(expected, containerPlatform)) {
                    return StrUtil.format("platform mismatch: container {}, expected {}", containerPlatform, expected);
                }
            }
            String expectedBinary = platformExecutableName(containerPlatform);
            if (StrUtil.isNotBlank(expectedBinary)) {
                return ZipAgentPackageReader.findEntry(zipFile, expectedBinary) == null ? "missing " + expectedBinary : null;
            }
            // legacy 容器（未声明 platform）：保持旧行为，要求存在任意 go-agent/bin 可执行文件
            java.util.Enumeration<? extends ZipEntry> entries = zipFile.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String name = ZipAgentPackageReader.normalizeEntryName(entry.getName()).toLowerCase(Locale.ROOT);
                if (StrUtil.startWith(name, GO_BIN_DIR + "go-agent")) {
                    return null;
                }
            }
            return "missing go-agent/bin executable";
        } catch (IOException e) {
            return "invalid zip: " + e.getMessage();
        }
    }

}
