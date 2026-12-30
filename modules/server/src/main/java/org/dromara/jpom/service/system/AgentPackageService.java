/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.system;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Tuple;
import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.SecureUtil;
import cn.hutool.http.HttpException;
import cn.hutool.http.HttpUtil;
import cn.keepbx.jpom.Type;
import cn.keepbx.jpom.model.JsonMessage;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.JpomManifest;
import org.dromara.jpom.common.RemoteVersion;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.common.update.AgentEngine;
import org.dromara.jpom.common.update.AgentPackageFormat;
import org.dromara.jpom.common.update.AgentPackageInfo;
import org.dromara.jpom.common.update.AgentPackageResolver;
import org.dromara.jpom.common.version.RemoteVersions;
import org.dromara.jpom.model.AgentFileModel;
import org.dromara.jpom.system.ServerConfig;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 插件端在线升级包管理
 *
 * <p>Java 版插件端继续使用系统参数 AgentFileModel.ID（保持原有行为）；Go 版插件端使用独立的
 * 系统参数 key（{@link #GO_ID}，值为同样结构的 AgentFileModel），不改数据库表结构，
 * 从而让 Java/Go 两种升级包可以在同一个 Server 实例上共存（混合集群）。</p>
 *
 * <p>Go 升级包来源：用户通过现有 /node/upload-agent-sharding* 上传（按包内容自动归入
 * {@link #GO_ID}），或在升级时从下载中心自动下载。2.11.16.3 起优先下载 Go 插件端发布包
 * agent-go-&lt;version&gt;-release-&lt;os&gt;-&lt;arch&gt;.tar.gz（版本清单 goAgentUrls），
 * 旧格式升级容器 agent-go-&lt;version&gt;-upgrade-...jar（goUpgradeUrls / 同目录推导）只作为
 * 回退，回退时写 DEPRECATED-REMOVAL-3.0 警告——jar 容器只保留一个大版本。</p>
 * <p>同一个 Go 槽位既可以放 tar.gz 也能放旧容器：载体由包内容判定（{@link AgentPackageFormat}），
 * 不走文件名后缀；平台匹配（{@link #get(AgentEngine, String)}）对两种载体一致。</p>
 *
 * @author jpom
 * @since 2.11.13
 */
@Slf4j
@Service
public class AgentPackageService {

    /**
     * Go 版插件端升级包的系统参数 key（值为 AgentFileModel JSON，不新增数据库表/字段）
     */
    public static final String GO_ID = "AGENT_GO_FILE";
    /**
     * 下载错误信息中的授权 token 脱敏
     */
    private static final Pattern TOKEN_PATTERN = Pattern.compile("([?&](?:token|access_token|auth)=)[^&\\s]+", Pattern.CASE_INSENSITIVE);

    /**
     * Go 插件端发布包（tar.gz）不合法时的提示 key（与旧格式容器的提示分开，避免把发布包说成容器）
     */
    private static final String INVALID_GO_PACKAGE_KEY = "i18n.invalid_go_agent_upgrade_package.9c3e";

    private final SystemParametersServer systemParametersServer;
    private final ServerConfig serverConfig;

    public AgentPackageService(SystemParametersServer systemParametersServer, ServerConfig serverConfig) {
        this.systemParametersServer = systemParametersServer;
        this.serverConfig = serverConfig;
    }

    /**
     * 读取已上传的升级包（同时校验文件存在）
     *
     * @param engine 引擎
     * @return 升级包参数，不存在返回 null
     */
    public AgentFileModel get(AgentEngine engine) {
        return this.get(engine, true);
    }

    /**
     * 读取已上传的升级包
     *
     * @param engine        引擎
     * @param checkFileExist 是否校验文件存在
     * @return 升级包参数，不存在返回 null
     */
    public AgentFileModel get(AgentEngine engine, boolean checkFileExist) {
        String id = engine == AgentEngine.GO ? GO_ID : AgentFileModel.ID;
        return systemParametersServer.getConfig(id, AgentFileModel.class, model -> {
            if (model == null || StrUtil.isBlank(model.getSavePath())) {
                return null;
            }
            if (checkFileExist && !FileUtil.exist(model.getSavePath())) {
                return null;
            }
            return model;
        });
    }

    /**
     * 读取已上传的 Go 升级包（按节点平台匹配）
     *
     * @param engine   引擎
     * @param platform 节点平台（os/arch），为空时不筛选（兼容旧调用）
     * @return 匹配平台的升级包，不存在/平台不匹配返回 null
     */
    public AgentFileModel get(AgentEngine engine, String platform) {
        return this.get(engine, platform, true);
    }

    /**
     * 读取已上传的 Go 升级包（按节点平台匹配）
     *
     * <p>多架构场景下一个 Server 的 Go 升级包槽位只保存一份；这里按节点平台筛选，平台不匹配时
     * 返回 null，由调用方按平台重新下载。旧版上传的包没有记录 platform 时读取容器内
     * agent.json.platform 兜底；仍未声明平台的 legacy 包仅允许 linux/amd64 节点使用。</p>
     *
     * @param engine         引擎
     * @param platform       节点平台（os/arch），为空时不筛选（兼容旧调用）
     * @param checkFileExist 是否校验文件存在
     * @return 匹配平台的升级包，不存在/平台不匹配返回 null
     */
    public AgentFileModel get(AgentEngine engine, String platform, boolean checkFileExist) {
        AgentFileModel model = this.get(engine, checkFileExist);
        if (model == null || engine != AgentEngine.GO) {
            return model;
        }
        String expected = AgentPackageResolver.normalizePlatform(platform);
        if (StrUtil.isBlank(expected)) {
            return model;
        }
        String actual = AgentPackageResolver.normalizePlatform(model.getPlatform());
        if (StrUtil.isBlank(actual)) {
            // 兼容旧数据：早期上传的 Go 升级包没有记录 platform，直接读取容器内 agent.json
            actual = this.resolvePackagePlatform(model);
        }
        if (StrUtil.isBlank(actual)) {
            // legacy 升级包（未声明平台）：仅 linux/amd64 节点可用
            return AgentPackageResolver.DEFAULT_PLATFORM.equals(expected) ? model : null;
        }
        return StrUtil.equals(expected, actual) ? model : null;
    }

    /**
     * 读取升级包文件内声明的平台（兼容没有记录 platform 的旧数据）
     *
     * @param model 升级包参数
     * @return 平台，读取失败返回 null
     */
    private String resolvePackagePlatform(AgentFileModel model) {
        try {
            AgentPackageInfo info = AgentPackageResolver.inspectPackage(FileUtil.file(model.getSavePath()));
            return AgentPackageResolver.normalizePlatform(info.getPlatform());
        } catch (Exception e) {
            log.warn("{} {}", I18nMessageUtil.get("i18n.parse_jar.a26e"), e.getMessage());
            return null;
        }
    }

    /**
     * 保存升级包信息（不记录平台，兼容旧调用）
     *
     * @param engine    引擎
     * @param file      升级包文件（已经位于 server 的 agent 目录）
     * @param version   版本号
     * @param timeStamp 打包时间
     * @return 升级包参数
     */
    public AgentFileModel save(AgentEngine engine, File file, String version, String timeStamp) {
        return this.save(engine, file, version, timeStamp, null);
    }

    /**
     * 保存升级包信息，并清理同引擎的历史包（保留另一引擎正在使用的包）
     *
     * @param engine    引擎
     * @param file      升级包文件（已经位于 server 的 agent 目录）
     * @param version   版本号
     * @param timeStamp 打包时间
     * @param platform  Go 升级容器平台（os/arch），Java 包忽略
     * @return 升级包参数
     */
    public AgentFileModel save(AgentEngine engine, File file, String version, String timeStamp, String platform) {
        AgentFileModel agentFileModel = new AgentFileModel();
        agentFileModel.setName(file.getName());
        agentFileModel.setSize(file.length());
        agentFileModel.setSavePath(FileUtil.getAbsolutePath(file));
        agentFileModel.setVersion(AgentPackageResolver.normalizeVersion(version));
        agentFileModel.setTimeStamp(timeStamp);
        agentFileModel.setPlatform(engine == AgentEngine.GO ? AgentPackageResolver.normalizePlatform(platform) : null);
        String id = engine == AgentEngine.GO ? GO_ID : AgentFileModel.ID;
        systemParametersServer.upsert(id, agentFileModel, id);
        this.cleanOldFiles(engine, file);
        return agentFileModel;
    }

    /**
     * 从下载中心自动下载官方 Go 升级容器（未指定平台时按 linux/amd64 兼容别名处理）
     *
     * @return Go 升级包参数
     */
    public synchronized AgentFileModel downloadGoPackage() {
        return this.downloadGoPackage(null);
    }

    /**
     * 从下载中心自动下载官方 Go 插件端包（按节点平台）
     *
     * <p>地址优先级：</p>
     * <ol>
     *     <li>版本清单 {@code goAgentUrls}：Go 插件端发布包（tar.gz），首选——发布包本身就是升级包，
     *     不必再额外发一份容器；</li>
     *     <li>版本清单 {@code goUpgradeUrls}：旧格式升级容器，仅作回退，使用时写
     *     DEPRECATED-REMOVAL-3.0 警告；</li>
     *     <li>历史清单没有 Go 地址：按原行为由 Java 插件端地址（RemoteVersion.agentUrl，已经过授权
     *     token 替换）同目录推导 {@code agent-go-<version>-upgrade-<os>-<arch>.jar}，同样属于旧格式，
     *     同样写 DEPRECATED-REMOVAL-3.0 警告。</li>
     * </ol>
     *
     * <p>候选地址按顺序尝试，任一候选不可用（下载失败或包不合法）才换下一个；全部不可用时抛首个失败
     * 原因。这一点是必须的：本改动之前发布的 tar.gz 还没有 trailer，清单 goAgentUrls 却已经指向它，
     * 缺少回退会让这些版本的 Go 节点直接升级失败。linux/amd64 通用别名
     * agent-go-&lt;version&gt;-upgrade.jar 也作为最后一个候选（旧下载中心/手工发布只提供别名）。</p>
     *
     * <p>存在 .sha1 时校验完整性，下载后按包内容校验结构（tar.gz 校验包布局 + trailer；旧容器按容器
     * 结构校验）与平台、版本；授权失败（403）立即终止，不降级。同版本且同平台的本地包已存在时直接
     * 复用，避免重复下载。</p>
     *
     * @param platform 节点平台（os/arch），为空按 linux/amd64 处理
     * @return Go 升级包参数
     */
    public synchronized AgentFileModel downloadGoPackage(String platform) {
        String targetPlatform;
        if (StrUtil.isBlank(platform)) {
            targetPlatform = AgentPackageResolver.DEFAULT_PLATFORM;
        } else {
            targetPlatform = AgentPackageResolver.normalizePlatform(platform);
            if (StrUtil.isBlank(targetPlatform)) {
                throw new IllegalStateException(StrUtil.format(I18nMessageUtil.get("i18n.agent_package_platform_invalid.b1fb"), platform));
            }
        }
        // 远端版本信息带刷新语义：在线刷新失败自动重试，仍失败回退本机缓存，都没有才抛可读异常
        cn.keepbx.jpom.RemoteVersion remoteVersion = RemoteVersions.infoForUpgrade();
        String version = AgentPackageResolver.normalizeVersion(remoteVersion.getTagName());
        String agentUrl = this.resolveJavaAgentUrl(remoteVersion);
        if (StrUtil.isBlank(version)) {
            version = AgentPackageResolver.parseVersionInUrl(agentUrl);
        }
        // 候选地址按优先级排列：版本清单 goAgentUrls（发布包 tar.gz）→ goUpgradeUrls（旧格式容器）
        // → 同目录推导（旧格式容器）→ linux/amd64 兼容别名（旧格式容器）
        String preferredUrl = remoteVersion.getGoAgentUrl(targetPlatform);
        List<String> candidates = this.resolveGoDownloadUrls(remoteVersion.getGoAgentUrl(targetPlatform),
            remoteVersion.getGoUpgradeUrl(targetPlatform), agentUrl, version, targetPlatform);
        if (candidates.isEmpty()) {
            throw new IllegalStateException(I18nMessageUtil.get("i18n.new_version_exists_download_unavailable.4ba7"));
        }
        // 同版本且同平台已经下载过则直接复用（多架构缓存按平台区分）
        AgentFileModel exists = this.get(AgentEngine.GO, targetPlatform);
        if (exists != null && StrUtil.equals(version, AgentPackageResolver.normalizeVersion(exists.getVersion()))) {
            return exists;
        }
        File agentPath = serverConfig.getAgentPath();
        // 首个失败原因作为最终报错：候选里最后一个通常是旧格式别名，它的失败信息不如首选地址可操作
        IllegalStateException firstError = null;
        for (String goUrl : candidates) {
            if (!StrUtil.equals(goUrl, preferredUrl)) {
                // 旧格式容器（goUpgradeUrls / 同目录推导 / 兼容别名）：只保留一个大版本，3.0 移除
                log.warn("{}", StrUtil.format(I18nMessageUtil.get("i18n.go_upgrade_url_fallback_deprecated.f2b4"),
                    targetPlatform, this.sanitize(goUrl)));
            }
            File downloadFile;
            try {
                // 统一走带超时的下载：hutool 默认无限等待，慢链路下会让「下载升级包」永久挂起
                downloadFile = RemoteVersion.downloadWithTimeout(goUrl, agentPath);
            } catch (RemoteVersion.DownloadAuthorizeException e) {
                // 授权失败（403）：换地址也没用，直接给出可读提示
                IllegalStateException error = this.downloadFailed(targetPlatform, e);
                log.error("{}{}", I18nMessageUtil.get("i18n.download_failed.65e2"), this.sanitize(e.getMessage()));
                throw error;
            } catch (RuntimeException e) {
                IllegalStateException error = this.downloadFailed(targetPlatform, e);
                firstError = firstError == null ? error : firstError;
                log.warn("{}", StrUtil.format(I18nMessageUtil.get("i18n.download_go_agent_package_failed.4d5d"),
                    targetPlatform, this.sanitize(error.getMessage())));
                continue;
            }
            try {
                AgentPackageInfo info = this.verifyDownloaded(version, targetPlatform, goUrl, downloadFile);
                // 不覆盖更高版本的本地包：下载中心给的是「最新发布版」，而用户可能已上传了更新的候选包
                // （灰度/预发）。旧行为会把它替换掉，导致页面显示的包与实际下发/判定用的包不一致。
                if (exists != null) {
                    String existingVersion = AgentPackageResolver.normalizeVersion(exists.getVersion());
                    String downloadedVersion = AgentPackageResolver.normalizeVersion(info.getVersion());
                    if (StrUtil.isNotBlank(existingVersion) && StrUtil.isNotBlank(downloadedVersion)
                        && StrUtil.compareVersion(existingVersion, downloadedVersion) >= 0) {
                        FileUtil.del(downloadFile);
                        log.info("keep existing go agent package, skip download: platform={}, existing={}, downloaded={}",
                            targetPlatform, existingVersion, downloadedVersion);
                        return exists;
                    }
                }
                // 落盘名跟着载体走：tar.gz 用发布包名，旧容器才用 -upgrade-<os>-<arch>.jar
                String fileName = info.isGoPackage()
                    ? AgentPackageResolver.goAgentFileName(version, targetPlatform)
                    : AgentPackageResolver.goUpgradeFileName(version, targetPlatform);
                File target = FileUtil.file(agentPath, fileName);
                if (!FileUtil.equals(target, downloadFile)) {
                    FileUtil.move(downloadFile, target, true);
                }
                return this.save(AgentEngine.GO, target, info.getVersion(), info.getTimeStamp(), targetPlatform);
            } catch (RuntimeException | IOException e) {
                FileUtil.del(downloadFile);
                IllegalStateException error = e instanceof IllegalStateException ? (IllegalStateException) e
                    : new IllegalStateException(I18nMessageUtil.get("i18n.agent_jar_damaged.74a8") + e.getMessage());
                firstError = firstError == null ? error : firstError;
                // 该候选不可用（下载失败/包不合法）：尝试下一个候选。典型场景：清单 goAgentUrls 指向的
                // 发布包还没有 trailer（本改动之前发布的包），此时必须回退到旧格式容器，否则升级直接失败
                log.warn("{}", StrUtil.format(I18nMessageUtil.get("i18n.download_go_agent_package_failed.4d5d"),
                    targetPlatform, this.sanitize(error.getMessage())));
            }
        }
        if (firstError == null) {
            throw new IllegalStateException(I18nMessageUtil.get("i18n.new_version_exists_download_unavailable.4ba7"));
        }
        log.error("{}{}", I18nMessageUtil.get("i18n.download_failed.65e2"), this.sanitize(firstError.getMessage()));
        throw firstError;
    }

    private IllegalStateException downloadFailed(String platform, Exception e) {
        String message = this.sanitize(e.getMessage());
        return new IllegalStateException(StrUtil.format(I18nMessageUtil.get("i18n.download_go_agent_package_failed.4d5d"), platform, message));
    }

    /**
     * 解析 Go 插件端包的下载候选地址（发布包优先，旧格式容器按序回退，去重保序）
     *
     * @param remoteVersion 远端版本清单
     * @param agentUrl      Java 插件端下载地址（用于旧行为同目录推导）
     * @param version       版本号
     * @param platform      节点平台（os/arch）
     * @return 候选地址列表，无法确定时返回空列表
     */
    private List<String> resolveGoDownloadUrls(String goAgentUrl, String goUpgradeUrl, String agentUrl,
                                               String version, String platform) {
        Set<String> urls = new LinkedHashSet<>();
        // 1) 发布包 tar.gz：清单 goAgentUrls，发布包本身就是升级包
        this.addUrl(urls, goAgentUrl);
        // 2) 旧格式容器：清单 goUpgradeUrls（下一个大版本移除）
        this.addUrl(urls, goUpgradeUrl);
        // 3) 历史清单没有 Go 地址：保持原行为同目录推导（同样是旧格式容器）
        this.addUrl(urls, AgentPackageResolver.buildGoUpgradeUrl(agentUrl, version, platform));
        // 4) linux/amd64 兼容别名（旧下载中心/手工发布只提供别名）
        if (AgentPackageResolver.DEFAULT_PLATFORM.equals(platform)) {
            this.addUrl(urls, AgentPackageResolver.buildGoUpgradeAliasUrl(agentUrl, version));
        }
        return new ArrayList<>(urls);
    }

    private void addUrl(Set<String> urls, String url) {
        if (StrUtil.isNotBlank(url)) {
            urls.add(StrUtil.trim(url));
        }
    }

    /**
     * 校验下载的 Go 插件端包（tar.gz 发布包与旧格式容器都走这里）
     *
     * @param version      期望版本
     * @param platform     期望平台（os/arch）
     * @param goUrl        下载地址（用于推导 .sha1）
     * @param downloadFile 下载的文件
     * @return 包信息
     * @throws IOException IO
     */
    private AgentPackageInfo verifyDownloaded(String version, String platform, String goUrl, File downloadFile) throws IOException {
        this.verifyRemoteSha1(goUrl, downloadFile);
        // 结构校验按载体分派：tar.gz 校验包布局 + trailer，旧容器按容器结构校验（不依赖旧 Server 的
        // checkJpomJar：容器空壳 Main-Class 位于 BOOT-INF/classes）。提示文案同样按载体区分，
        // 避免把「tar.gz 发布包」说成「升级容器」。
        boolean tarGz = AgentPackageFormat.detect(downloadFile) == AgentPackageFormat.TAR_GZ;
        String invalidKey = tarGz ? INVALID_GO_PACKAGE_KEY : "i18n.invalid_go_agent_upgrade_container.0755";
        String structureError = tarGz
            ? AgentPackageResolver.validateGoPackage(downloadFile, platform)
            : AgentPackageResolver.validateGoContainer(downloadFile, platform);
        if (structureError != null) {
            throw new IllegalStateException(StrUtil.format(I18nMessageUtil.get(invalidKey), structureError));
        }
        AgentPackageInfo info = AgentPackageResolver.inspectPackage(downloadFile);
        if (StrUtil.isBlank(info.getVersion())) {
            throw new IllegalStateException(StrUtil.format(I18nMessageUtil.get(invalidKey), downloadFile.getName()));
        }
        if (StrUtil.isNotBlank(version) && !StrUtil.equals(version, info.getVersion())) {
            throw new IllegalStateException(StrUtil.format(I18nMessageUtil.get(invalidKey),
                downloadFile.getName() + " " + info.getVersion() + " != " + version));
        }
        String packagePlatform = AgentPackageResolver.normalizePlatform(info.getPlatform());
        if (!StrUtil.equals(packagePlatform, AgentPackageResolver.normalizePlatform(platform))) {
            throw new IllegalStateException(StrUtil.format(I18nMessageUtil.get(invalidKey),
                downloadFile.getName() + " platform " + packagePlatform + " != " + platform));
        }
        return info;
    }

    /**
     * 下载中心存在 .sha1 时校验下载文件完整性（不存在则跳过，Go Agent 端仍会校验可执行文件 sha256）
     *
     * @param goUrl        下载地址
     * @param downloadFile 下载的文件
     */
    private void verifyRemoteSha1(String goUrl, File downloadFile) {
        int queryIndex = goUrl.indexOf('?');
        String path = queryIndex >= 0 ? goUrl.substring(0, queryIndex) : goUrl;
        String query = queryIndex >= 0 ? goUrl.substring(queryIndex) : StrUtil.EMPTY;
        String sha1Url = path + ".sha1" + query;
        String expected;
        try {
            expected = HttpUtil.get(sha1Url, 10 * 1000);
        } catch (Exception e) {
            // .sha1 缺失或下载失败不阻断升级（Go Agent 端仍会校验容器内可执行文件 sha256）
            log.warn("{}{}", I18nMessageUtil.get("i18n.download_failed.65e2"), this.sanitize(e.getMessage()));
            return;
        }
        expected = StrUtil.trimToNull(expected);
        if (expected == null) {
            return;
        }
        expected = StrUtil.trim(StrUtil.subBefore(expected, " ", false));
        String actual = SecureUtil.sha1(downloadFile);
        if (!StrUtil.equalsIgnoreCase(expected, actual)) {
            throw new IllegalStateException(I18nMessageUtil.get("i18n.agent_jar_damaged.74a8") + "sha1 " + actual + " != " + expected);
        }
    }

    private String resolveJavaAgentUrl(cn.keepbx.jpom.RemoteVersion remoteVersion) {
        try {
            String url = Type.Agent.getRemoteUrl(remoteVersion);
            if (StrUtil.isNotBlank(url)) {
                return url;
            }
        } catch (Exception e) {
            log.warn("{}{}", I18nMessageUtil.get("i18n.download_failed.65e2"), this.sanitize(e.getMessage()));
        }
        return remoteVersion.getAgentUrl();
    }

    private void cleanOldFiles(AgentEngine engine, File keep) {
        File agentPath = serverConfig.getAgentPath();
        AgentFileModel other = this.get(engine == AgentEngine.GO ? AgentEngine.JAVA : AgentEngine.GO, false);
        File otherFile = other == null || StrUtil.isBlank(other.getSavePath()) ? null : FileUtil.file(other.getSavePath());
        List<File> files = FileUtil.loopFiles(agentPath, pathname -> FileUtil.isFile(pathname)
            && !FileUtil.equals(pathname, keep)
            && (otherFile == null || !FileUtil.equals(pathname, otherFile)));
        for (File file : files) {
            FileUtil.del(file);
        }
    }

    private String sanitize(String message) {
        if (StrUtil.isBlank(message)) {
            return StrUtil.EMPTY;
        }
        return TOKEN_PATTERN.matcher(message).replaceAll("$1***");
    }
}
