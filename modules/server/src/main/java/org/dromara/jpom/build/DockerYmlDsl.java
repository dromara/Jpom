/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.build;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.convert.Convert;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Validator;
import cn.hutool.core.util.StrUtil;
import cn.hutool.setting.yaml.YamlUtil;
import cn.keepbx.jpom.model.BaseJsonModel;
import cn.keepbx.jpom.plugins.IPlugin;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.IDockerConfigPlugin;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.assets.server.MachineDockerServer;
import org.dromara.jpom.model.docker.DockerInfoModel;
import org.dromara.jpom.plugin.PluginDownloadProbe;
import org.dromara.jpom.plugin.PluginFactory;
import org.dromara.jpom.plugin.PluginSourceModel;
import org.dromara.jpom.plugin.PluginSourceRegistry;
import org.dromara.jpom.plugin.PluginVersionCatalogReader;
import org.dromara.jpom.service.docker.DockerInfoService;
import org.dromara.jpom.util.StringUtil;
import org.springframework.util.Assert;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.util.*;

/**
 * docker 构建 配置
 * <p>
 * <a href="https://www.jianshu.com/p/54cfa5721d5f">https://www.jianshu.com/p/54cfa5721d5f</a>
 *
 * @author bwcx_jzy
 * @since 2022/1/25
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Slf4j
public class DockerYmlDsl extends BaseJsonModel {

    /**
     * fromTag 允许的字符白名单（docker 镜像名/标签常见字符）
     * <p>
     * 只做格式约束，禁止出现引号、括号、注释符等可被拼接进 SQL 的字符
     */
    public static final String FROM_TAG_REGEX = "^[A-Za-z0-9][A-Za-z0-9_.:/-]{0,191}$";

    /**
     * 基础镜像
     */
    private String runsOn;
    /**
     * 使用对应到 docker tag 构建
     */
    private String fromTag;
    /**
     * 构建步骤
     */
    private List<Map<String, Object>> steps;

    /**
     * 将本地文件复制到 容器
     * <p>
     * <host path>:<container path>:true
     * <p>
     * * If this flag is set to true, all children of the local directory will be copied to the remote without the root directory. For ex: if
     * * I have root/titi and root/tata and the remote path is /var/data. dirChildrenOnly = true will create /var/data/titi and /var/data/tata
     * * dirChildrenOnly = false will create /var/data/root/titi and /var/data/root/tata
     * *
     * * @param dirChildrenOnly
     * *            if root directory is ignored
     */
    private List<String> copy;
    /**
     * bind mounts 将宿主机上的任意位置的文件或者目录挂在到容器 （--mount type=bind,src=源目录,dst=目标目录）
     * /host:/container:ro
     */
    private List<String> binds;
    /**
     * 环境变量
     */
    private Map<String, String> env;
    /**
     * <a href="https://docs.docker.com/engine/api/v1.43/#tag/Container/operation/ContainerCreate">https://docs.docker.com/engine/api/v1.43/#tag/Container/operation/ContainerCreate</a>
     * <p>
     * cpuCount
     * <p>
     * cpuPercent
     * <p>
     * memoryReservation
     * <p>
     * cpusetCpus 允许执行的CPU（例如，0-3, 0,1）。
     * <p>
     * cpuShares
     */
    private Map<String, String> hostConfig;

    /**
     * 验证信息是否正确
     *
     * @param dockerInfoService   容器server
     * @param machineDockerServer 机器server
     * @param workspaceId         工作空间id
     * @param plugin              插件
     */
    public void check(DockerInfoService dockerInfoService,
                      MachineDockerServer machineDockerServer,
                      String workspaceId,
                      IDockerConfigPlugin plugin) {
        Assert.hasText(runsOn, I18nMessageUtil.get("i18n.please_fill_in_runs_on.c2ff"));
        // runsOn 不是 docker 镜像引用，而是「镜像后缀」：插件端会拼成 jpomdocker/runs_<runsOn>（如 ubuntu-latest）
        // 或去找内置资源 runs/<runsOn>/Dockerfile；因此这里仍只允许字母数字下划线横线
        Validator.validateMatchRegex(StringUtil.GENERAL_STR, runsOn, I18nMessageUtil.get("i18n.invalid_runs_on_image_name.4b96"));
        if (StrUtil.isNotEmpty(fromTag)) {
            validateFromTag(fromTag);
        }
        Assert.state(CollUtil.isNotEmpty(steps), I18nMessageUtil.get("i18n.please_fill_in_steps.229d"));
        this.stepsCheck(dockerInfoService, machineDockerServer, workspaceId, plugin);
    }

    /**
     * 校验 docker 构建的 fromTag
     * <p>
     * fromTag 会参与按标签查询 docker 节点，必须限制字符集合，避免被当作 SQL/表达式片段使用
     *
     * @param fromTag 镜像 tag
     */
    public static void validateFromTag(String fromTag) {
        Validator.validateMatchRegex(FROM_TAG_REGEX, fromTag, I18nMessageUtil.get("i18n.invalid_docker_from_tag.7ac1"));
    }

    /**
     * 检查 steps
     */
    private void stepsCheck(DockerInfoService dockerInfoService, MachineDockerServer machineDockerServer,
                            String workspaceId,
                            IDockerConfigPlugin plugin) {
        Set<String> usesSet = new HashSet<>();
        boolean containsRun = false;
        for (Map<String, Object> step : steps) {
            if (!containsRun && step.containsKey("run")) {
                containsRun = true;
            }
            if (step.containsKey("env")) {
                Object env1 = step.get("env");
                Assert.isInstanceOf(Map.class, env1, I18nMessageUtil.get("i18n.env_must_be_map_type.f8ad"));
            }
            if (step.containsKey("uses")) {
                Object uses1 = step.get("uses");
                Assert.isInstanceOf(String.class, uses1, I18nMessageUtil.get("i18n.uses_only_supports_string_type.ac54"));
                String uses = (String) step.get("uses");
                if ("node".equals(uses)) {
                    nodePluginCheck(step, dockerInfoService, machineDockerServer, workspaceId);
                } else if ("java".equals(uses)) {
                    javaPluginCheck(step, dockerInfoService, machineDockerServer, workspaceId);
                } else if ("gradle".equals(uses)) {
                    gradlePluginCheck(step, dockerInfoService, machineDockerServer, workspaceId);
                } else if ("maven".equals(uses)) {
                    mavenPluginCheck(step, dockerInfoService, machineDockerServer, workspaceId);
                } else if ("cache".equals(uses)) {
                    cachePluginCheck(step);
                } else if ("go".equals(uses)) {
                    goPluginCheck(step, dockerInfoService, machineDockerServer, workspaceId);
                } else if ("python3".equals(uses)) {
                    python3PluginCheck(step, dockerInfoService, machineDockerServer, workspaceId);
                } else {
                    // 其他自定义插件
                    File tmpDir = FileUtil.file(FileUtil.getTmpDir(), "check-users");
                    File pluginInstallResource = null;
                    try {
                        pluginInstallResource = plugin.getResourceToFile("uses/" + uses + "/install.sh", tmpDir);
                        Assert.notNull(pluginInstallResource, StrUtil.format(I18nMessageUtil.get("i18n.unsupported_plugin_message.2889"), uses));
                    } finally {
                        FileUtil.del(pluginInstallResource);
                    }
                }
                usesSet.add(uses);
            }
        }
        if (usesSet.contains("maven") && !usesSet.contains("java")) {
            throw new IllegalArgumentException(I18nMessageUtil.get("i18n.maven_plugin_depends_on_java.23f8"));
        }
        if (usesSet.contains("gradle") && !usesSet.contains("java")) {
            throw new IllegalArgumentException(I18nMessageUtil.get("i18n.gradle_plugin_depends_on_java.2bb3"));
        }
        Assert.isTrue(containsRun, I18nMessageUtil.get("i18n.no_run_found_in_steps.a141"));
    }

    private void cachePluginCheck(Map<String, Object> step) {
        Object path = step.get("path");
        Assert.notNull(path, I18nMessageUtil.get("i18n.cache_plugin_path_required.2093"));
    }

    /**
     * 检查 maven 插件
     *
     * @param step 参数
     */
    private void mavenPluginCheck(Map<String, Object> step, DockerInfoService dockerInfoService, MachineDockerServer machineDockerServer, String workspaceId) {
        this.versionCheck("maven", step, "i18n.maven_plugin_version_required.71f1",
            dockerInfoService, machineDockerServer, workspaceId);
    }

    /**
     * 插件版本校验
     * <p>
     * 每一步都以 {@code sources.json}（与 install.sh 同一份配置）为准：
     * 先在声明的支持版本内、再按声明的下载源顺序多源探测、最后看构建节点上是否已缓存该版本的安装卷。
     *
     * @param plugin              插件名
     * @param step                步骤参数
     * @param requiredMsgKey      版本为空时的提示 key
     * @param dockerInfoService   容器服务
     * @param machineDockerServer 容器机器
     * @param workspaceId         工作空间
     */
    private void versionCheck(String plugin, Map<String, Object> step, String requiredMsgKey,
                              DockerInfoService dockerInfoService, MachineDockerServer machineDockerServer,
                              String workspaceId) {
        Object version1 = step.get("version");
        Assert.notNull(version1, I18nMessageUtil.get(requiredMsgKey));
        String version = StrUtil.trim(String.valueOf(version1));
        PluginSourceModel model = PluginSourceRegistry.get(plugin);
        if (model != null && CollUtil.isNotEmpty(model.getSupportedVersions())
            && !PluginSourceRegistry.supportsVersion(model, version)) {
            throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.plugin_version_not_supported.7b2e"),
                StrUtil.blankToDefault(model.getDisplayName(), plugin), version,
                CollUtil.join(model.getSupportedVersions(), StrUtil.COMMA)));
        }
        List<PluginDownloadProbe.ProbeItem> probeItems = this.probeDownloadSources(plugin, version);
        if (probeItems.isEmpty() || PluginDownloadProbe.anyAvailable(probeItems)) {
            return;
        }
        if (this.cachedOnNode(plugin, version, dockerInfoService, machineDockerServer, workspaceId)) {
            return;
        }
        throw new IllegalArgumentException(this.unavailableMessage(plugin, version, probeItems));
    }

    /**
     * 构建节点上是否已存在该插件版本的依赖卷（历史上安装成功过）
     * <p>
     * 服务端出网受限而构建节点已经缓存过该版本时，不应因为探测失败而拒绝保存。
     *
     * @param plugin              插件名
     * @param version             版本号
     * @param dockerInfoService   容器服务
     * @param machineDockerServer 容器机器
     * @param workspaceId         工作空间
     * @return true 表示已缓存
     */
    private boolean cachedOnNode(String plugin, String version, DockerInfoService dockerInfoService,
                                 MachineDockerServer machineDockerServer, String workspaceId) {
        try {
            List<DockerInfoModel> dockerInfoModels = dockerInfoService.queryByTag(workspaceId, fromTag);
            Map<String, Object> map = machineDockerServer.dockerParameter(dockerInfoModels);
            if (map == null) {
                return false;
            }
            map.put("pluginName", plugin);
            map.put("version", version);
            IPlugin dockerPlugin = PluginFactory.getPlugin(DockerInfoService.DOCKER_CHECK_PLUGIN_NAME);
            return Convert.toBool(dockerPlugin.execute("hasDependPlugin", map), false);
        } catch (Exception e) {
            log.warn(I18nMessageUtil.get("i18n.check_docker_dependency_error.60f7"), e.getMessage());
            return false;
        }
    }

    /**
     * 探测某个插件版本在全部镜像源的可用性
     *
     * @param plugin  插件名
     * @param version 版本号
     * @return 逐源结果，未登记元数据时返回空集合（不做网络校验）
     */
    private List<PluginDownloadProbe.ProbeItem> probeDownloadSources(String plugin, String version) {
        PluginSourceModel model = PluginSourceRegistry.get(plugin);
        if (model == null) {
            return new ArrayList<>();
        }
        return PluginDownloadProbe.probe(model, version, PluginSourceRegistry.probeArch(plugin),
            PluginDownloadProbe.DEFAULT_TIMEOUT_MILLIS);
    }

    /**
     * 组装「版本在所有镜像源不可用」的提示，并列出当前可下载的版本
     *
     * @param plugin     插件名
     * @param version    用户填写的版本
     * @param probeItems 逐源探测结果
     * @return 提示信息
     */
    private String unavailableMessage(String plugin, String version, List<PluginDownloadProbe.ProbeItem> probeItems) {
        PluginSourceModel model = PluginSourceRegistry.get(plugin);
        String displayName = model == null ? plugin : StrUtil.blankToDefault(model.getDisplayName(), plugin);
        List<String> versions = new ArrayList<>();
        if (model != null && CollUtil.isNotEmpty(model.getVersionCatalogs())) {
            // 只读第一个目录，避免保存请求等待多个外部站点
            versions = PluginVersionCatalogReader.readQuietly(model.getVersionCatalogs().get(0),
                PluginVersionCatalogReader.DEFAULT_TIMEOUT_MILLIS);
            // 目录里的版本不一定都能安装，按声明的支持版本过滤后再展示
            versions = PluginSourceRegistry.filterSupported(model, versions);
            if (CollUtil.isEmpty(versions)) {
                versions = PluginSourceRegistry.filterSupported(model, model.getFallbackVersions());
            }
        }
        String versionTip = CollUtil.isEmpty(versions)
            ? StrUtil.EMPTY
            : CollUtil.join(CollUtil.sub(versions, 0, Math.min(10, versions.size())), StrUtil.COMMA);
        return StrUtil.format(I18nMessageUtil.get("i18n.plugin_download_source_unavailable.9b7c"),
            displayName, version, PluginDownloadProbe.summary(probeItems), versionTip);
    }

    /**
     * 检查 java 插件
     * <p>
     * 支持版本与下载源顺序都以 {@code uses/java/sources.json} 为准，与 {@code install.sh} 的候选版本、
     * 清单/API 顺序保持一致，避免弹窗列出的版本保存时被拒。
     *
     * @param step                参数
     * @param dockerInfoService   容器服务
     * @param machineDockerServer 容器机器
     * @param workspaceId         工作空间
     */
    private void javaPluginCheck(Map<String, Object> step, DockerInfoService dockerInfoService,
                                 MachineDockerServer machineDockerServer, String workspaceId) {
        this.versionCheck("java", step, "i18n.java_plugin_version_required.de39",
            dockerInfoService, machineDockerServer, workspaceId);
    }


    /**
     * 检查 gradle 插件
     *
     * @param step 参数
     */
    private void gradlePluginCheck(Map<String, Object> step, DockerInfoService dockerInfoService,
                                   MachineDockerServer machineDockerServer, String workspaceId) {
        this.versionCheck("gradle", step, "i18n.gradle_plugin_version_required.b983",
            dockerInfoService, machineDockerServer, workspaceId);
    }

    /**
     * 检查 node 插件
     *
     * @param step 参数
     */
    private void nodePluginCheck(Map<String, Object> step, DockerInfoService dockerInfoService,
                                 MachineDockerServer machineDockerServer, String workspaceId) {
        this.versionCheck("node", step, "i18n.node_plugin_version_required.2318",
            dockerInfoService, machineDockerServer, workspaceId);
    }

    /**
     * 检查 go 插件
     *
     * @param step 参数
     */
    private void goPluginCheck(Map<String, Object> step, DockerInfoService dockerInfoService,
                               MachineDockerServer machineDockerServer, String workspaceId) {
        this.versionCheck("go", step, "i18n.go_plugin_version_required.ccf6",
            dockerInfoService, machineDockerServer, workspaceId);
    }

    /**
     * 检查 python3 插件
     *
     * @param step 参数
     */
    private void python3PluginCheck(Map<String, Object> step, DockerInfoService dockerInfoService,
                                    MachineDockerServer machineDockerServer, String workspaceId) {
        Object version1 = step.get("version");
        Assert.notNull(version1, I18nMessageUtil.get("i18n.python3_plugin_version_required.a0ce"));
        Assert.state(StrUtil.startWith(String.valueOf(version1), "3."),
            () -> I18nMessageUtil.get("i18n.please_fill_in_correct_python3_version.abb1"));
        this.versionCheck("python3", step, "i18n.python3_plugin_version_required.a0ce",
            dockerInfoService, machineDockerServer, workspaceId);
    }

    /**
     * 构建对象
     *
     * @param yml yml 内容
     * @return DockerYmlDsl
     */
    public static DockerYmlDsl build(String yml) {
        yml = StrUtil.replace(yml, StrUtil.TAB, StrUtil.SPACE + StrUtil.SPACE);
        InputStream inputStream = new ByteArrayInputStream(yml.getBytes());
        return YamlUtil.load(inputStream, DockerYmlDsl.class);
    }
}
