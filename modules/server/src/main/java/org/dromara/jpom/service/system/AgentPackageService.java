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
import org.dromara.jpom.common.update.AgentPackageInfo;
import org.dromara.jpom.common.update.AgentPackageResolver;
import org.dromara.jpom.common.version.RemoteVersions;
import org.dromara.jpom.model.AgentFileModel;
import org.dromara.jpom.system.ServerConfig;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 插件端在线升级包管理
 *
 * <p>Java 版插件端继续使用系统参数 AgentFileModel.ID（保持原有行为）；Go 版插件端使用独立的
 * 系统参数 key（{@link #GO_ID}，值为同样结构的 AgentFileModel），不改数据库表结构，
 * 从而让 Java/Go 两种升级包可以在同一个 Server 实例上共存（混合集群）。</p>
 *
 * <p>Go 升级包来源：用户通过现有 /node/upload-agent-sharding* 上传（按包内容自动归入
 * {@link #GO_ID}），或在升级时从下载中心同版本目录自动下载官方升级容器
 * agent-go-&lt;version&gt;-upgrade.jar。</p>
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
     * 从下载中心自动下载官方 Go 升级容器（按节点平台）
     *
     * <p>下载地址由 Java 插件端下载地址（RemoteVersion.agentUrl，已经过授权 token 替换）
     * 同目录推导：agent-go-&lt;version&gt;-upgrade-&lt;os&gt;-&lt;arch&gt;.jar；linux/amd64 下载不到时
     * 回退兼容别名 agent-go-&lt;version&gt;-upgrade.jar。存在 .sha1 时校验完整性，下载后校验容器
     * 结构与平台是否与节点一致。同版本且同平台的本地包已存在时直接复用，避免重复下载。</p>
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
        // 优先用远端版本清单里显式声明的 Go 升级容器地址（按平台，auth 优先且替换 token），
        // 清单没有该字段时回退到「Java 地址同目录推导」
        String goUrl = remoteVersion.getGoUpgradeUrl(targetPlatform);
        if (StrUtil.isBlank(goUrl)) {
            goUrl = AgentPackageResolver.buildGoUpgradeUrl(agentUrl, version, targetPlatform);
        }
        if (StrUtil.isBlank(goUrl)) {
            throw new IllegalStateException(I18nMessageUtil.get("i18n.new_version_exists_download_unavailable.4ba7"));
        }
        // 同版本且同平台已经下载过则直接复用（多架构缓存按平台区分）
        AgentFileModel exists = this.get(AgentEngine.GO, targetPlatform);
        if (exists != null && StrUtil.equals(version, AgentPackageResolver.normalizeVersion(exists.getVersion()))) {
            return exists;
        }
        File agentPath = serverConfig.getAgentPath();
        File downloadFile;
        try {
            // 统一走带超时的下载：hutool 默认无限等待，慢链路下会让「下载升级包」永久挂起
            downloadFile = RemoteVersion.downloadWithTimeout(goUrl, agentPath);
        } catch (RemoteVersion.DownloadAuthorizeException e) {
            // 授权失败（403）不再回退别名地址，直接给出可读提示
            throw this.downloadFailed(targetPlatform, e);
        } catch (RuntimeException e) {
            if (!AgentPackageResolver.DEFAULT_PLATFORM.equals(targetPlatform)) {
                throw this.downloadFailed(targetPlatform, e);
            }
            // linux/amd64 回退兼容别名 agent-go-<version>-upgrade.jar（旧下载中心/手工发布只提供别名）
            String aliasUrl = AgentPackageResolver.buildGoUpgradeAliasUrl(agentUrl, version);
            if (StrUtil.isBlank(aliasUrl) || StrUtil.equals(aliasUrl, goUrl)) {
                throw this.downloadFailed(targetPlatform, e);
            }
            // 别名地址同样带 ?token=...，写日志前必须脱敏（与 downloadFailed 同口径）
            log.warn("{} {}", StrUtil.format(I18nMessageUtil.get("i18n.download_go_agent_package_failed.4d5d"), targetPlatform, this.sanitize(e.getMessage())),
                "fallback to alias " + this.sanitize(aliasUrl));
            try {
                downloadFile = RemoteVersion.downloadWithTimeout(aliasUrl, agentPath);
                goUrl = aliasUrl;
            } catch (RuntimeException fallbackException) {
                throw this.downloadFailed(targetPlatform, fallbackException);
            }
        }
        try {
            this.verifyDownloaded(version, targetPlatform, goUrl, downloadFile);
            File target = FileUtil.file(agentPath, AgentPackageResolver.goUpgradeFileName(version, targetPlatform));
            if (!FileUtil.equals(target, downloadFile)) {
                FileUtil.move(downloadFile, target, true);
            }
            AgentPackageInfo info = AgentPackageResolver.inspectPackage(target);
            return this.save(AgentEngine.GO, target, info.getVersion(), info.getTimeStamp(), targetPlatform);
        } catch (RuntimeException | IOException e) {
            FileUtil.del(downloadFile);
            throw e instanceof IllegalStateException ? (IllegalStateException) e
                : new IllegalStateException(I18nMessageUtil.get("i18n.agent_jar_damaged.74a8") + e.getMessage());
        }
    }

    private IllegalStateException downloadFailed(String platform, Exception e) {
        String message = this.sanitize(e.getMessage());
        log.error("{}{}", I18nMessageUtil.get("i18n.download_failed.65e2"), message);
        return new IllegalStateException(StrUtil.format(I18nMessageUtil.get("i18n.download_go_agent_package_failed.4d5d"), platform, message));
    }

    /**
     * 校验下载的 Go 升级容器
     *
     * @param version      期望版本
     * @param platform     期望平台（os/arch）
     * @param goUrl        下载地址（用于推导 .sha1）
     * @param downloadFile 下载的文件
     * @throws IOException IO
     */
    private void verifyDownloaded(String version, String platform, String goUrl, File downloadFile) throws IOException {
        this.verifyRemoteSha1(goUrl, downloadFile);
        // Go 升级容器按容器结构校验（不依赖旧 Server 的 checkJpomJar：容器空壳 Main-Class 位于 BOOT-INF/classes）
        String containerError = AgentPackageResolver.validateGoContainer(downloadFile, platform);
        if (containerError != null) {
            throw new IllegalStateException(StrUtil.format(I18nMessageUtil.get("i18n.invalid_go_agent_upgrade_container.0755"), containerError));
        }
        AgentPackageInfo info = AgentPackageResolver.inspectPackage(downloadFile);
        if (StrUtil.isBlank(info.getVersion())) {
            throw new IllegalStateException(StrUtil.format(I18nMessageUtil.get("i18n.invalid_go_agent_upgrade_container.0755"), downloadFile.getName()));
        }
        if (StrUtil.isNotBlank(version) && !StrUtil.equals(version, info.getVersion())) {
            throw new IllegalStateException(StrUtil.format(I18nMessageUtil.get("i18n.invalid_go_agent_upgrade_container.0755"),
                downloadFile.getName() + " " + info.getVersion() + " != " + version));
        }
        String packagePlatform = AgentPackageResolver.normalizePlatform(info.getPlatform());
        if (!StrUtil.equals(packagePlatform, AgentPackageResolver.normalizePlatform(platform))) {
            throw new IllegalStateException(StrUtil.format(I18nMessageUtil.get("i18n.invalid_go_agent_upgrade_container.0755"),
                downloadFile.getName() + " platform " + packagePlatform + " != " + platform));
        }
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
