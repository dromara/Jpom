/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.controller.build;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.convert.Convert;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Opt;
import cn.hutool.core.lang.RegexPool;
import cn.hutool.core.lang.Tuple;
import cn.hutool.core.lang.Validator;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.keepbx.jpom.IJsonMessage;
import lombok.extern.slf4j.Slf4j;
import cn.keepbx.jpom.model.JsonMessage;
import cn.keepbx.jpom.plugins.IPlugin;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.IDockerConfigPlugin;
import org.dromara.jpom.build.BuildExecuteService;
import org.dromara.jpom.build.BuildNodeClient;
import org.dromara.jpom.build.BuildUtil;
import org.dromara.jpom.build.DockerYmlDsl;
import org.dromara.jpom.build.ResultDirFileAction;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.JpomManifest;
import org.dromara.jpom.common.ServerConst;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.common.update.AgentEngine;
import org.dromara.jpom.common.update.AgentPackageResolver;
import org.dromara.jpom.common.validator.ValidatorItem;
import org.dromara.jpom.common.validator.ValidatorRule;
import org.dromara.jpom.configuration.BuildExtConfig;
import org.dromara.jpom.func.assets.model.MachineNodeModel;
import org.dromara.jpom.func.assets.server.MachineDockerServer;
import org.dromara.jpom.func.assets.server.MachineNodeServer;
import org.dromara.jpom.model.AfterOpt;
import org.dromara.jpom.model.BaseEnum;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.model.data.BuildInfoModel;
import org.dromara.jpom.model.data.FtpModel;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.data.RepositoryModel;
import org.dromara.jpom.func.whitelist.WhitelistChannelMigration;
import org.dromara.jpom.func.whitelist.service.WhitelistChannelService;
import org.dromara.jpom.model.data.SshModel;
import org.dromara.jpom.model.data.SshProjectModel;
import org.dromara.jpom.model.enums.BuildMode;
import org.dromara.jpom.model.enums.BuildReleaseMethod;
import org.dromara.jpom.util.BuildExtraDataUtil;
import org.dromara.jpom.model.script.ScriptModel;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.plugin.PluginFactory;
import org.dromara.jpom.service.dblog.BuildInfoService;
import org.dromara.jpom.service.dblog.DbBuildHistoryLogService;
import org.dromara.jpom.service.dblog.RepositoryService;
import org.dromara.jpom.service.share.RepositoryAccessService;
import org.dromara.jpom.service.docker.DockerInfoService;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.node.ftp.FtpService;
import org.dromara.jpom.service.node.ssh.SshService;
import org.dromara.jpom.service.script.ScriptServer;
import org.dromara.jpom.service.sshproject.SshProjectService;
import org.dromara.jpom.util.CommandUtil;
import org.dromara.jpom.util.FileUtils;
import org.springframework.http.MediaType;
import org.springframework.util.Assert;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 构建列表，新版本，数据存放到数据库，不再是文件了
 * 以前的数据会在程序启动时插入到数据库中
 *
 * @author Hotstrip
 * @since 2021-08-09
 */
@Slf4j
@RestController
@Feature(cls = ClassFeature.BUILD)
public class BuildInfoController extends BaseServerController {

    private final DbBuildHistoryLogService dbBuildHistoryLogService;
    private final SshService sshService;
    private final FtpService ftpService;
    private final BuildInfoService buildInfoService;
    private final RepositoryService repositoryService;
    private final BuildExecuteService buildExecuteService;
    private final DockerInfoService dockerInfoService;
    private final ScriptServer scriptServer;
    private final BuildExtConfig buildExtConfig;
    protected final MachineDockerServer machineDockerServer;
    private final NodeService nodeService;
    private final MachineNodeServer machineNodeServer;
    private final SshProjectService sshProjectService;
    private final RepositoryAccessService repositoryAccessService;
    private final WhitelistChannelService whitelistChannelService;

    public BuildInfoController(DbBuildHistoryLogService dbBuildHistoryLogService,
                               SshService sshService, FtpService ftpService,
                               BuildInfoService buildInfoService,
                               RepositoryService repositoryService,
                               BuildExecuteService buildExecuteService,
                               DockerInfoService dockerInfoService,
                               ScriptServer scriptServer,
                               BuildExtConfig buildExtConfig,
                               MachineDockerServer machineDockerServer,
                               NodeService nodeService,
                               MachineNodeServer machineNodeServer,
                               SshProjectService sshProjectService,
                               RepositoryAccessService repositoryAccessService,
                               WhitelistChannelService whitelistChannelService) {
        this.dbBuildHistoryLogService = dbBuildHistoryLogService;
        this.sshService = sshService;
        this.ftpService = ftpService;
        this.buildInfoService = buildInfoService;
        this.repositoryService = repositoryService;
        this.buildExecuteService = buildExecuteService;
        this.dockerInfoService = dockerInfoService;
        this.scriptServer = scriptServer;
        this.buildExtConfig = buildExtConfig;
        this.machineDockerServer = machineDockerServer;
        this.nodeService = nodeService;
        this.machineNodeServer = machineNodeServer;
        this.sshProjectService = sshProjectService;
        this.repositoryAccessService = repositoryAccessService;
        this.whitelistChannelService = whitelistChannelService;
    }

    /**
     * load build list with params
     *
     * @return json
     */
    @RequestMapping(value = "/build/list", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<PageResultDto<BuildInfoModel>> getBuildList(HttpServletRequest request) {
        // load list with page
        PageResultDto<BuildInfoModel> page = buildInfoService.listPage(request);
        Map<String, Boolean> remoteSourceExists = this.queryRemoteSourceExists(page.getResult());
        page.each(buildInfoModel -> {
            // 触发器 token 是免登录凭据，不随列表元数据下发；需要地址时由 trigger-url 按 EXECUTE 单独签发
            buildInfoModel.setTriggerToken(null);
            // 构建方式是「节点构建」时源码目录在节点上，Server 本地看不到
            int buildMode = BuildMode.normalize(buildInfoModel.getBuildMode(), buildInfoModel.getBuildNodeId());
            buildInfoModel.setBuildMode(buildMode);
            if (BuildMode.isNode(buildMode)) {
                buildInfoModel.setSourceDirExist(remoteSourceExists.get(buildInfoModel.getId()));
            } else {
                File source = BuildUtil.getSourceById(buildInfoModel.getId());
                buildInfoModel.setSourceDirExist(FileUtil.exist(source));
            }
            //
            File file = BuildUtil.getHistoryPackageFile(buildInfoModel.getId(), buildInfoModel.getBuildId(), buildInfoModel.getResultDirFile());
            buildInfoModel.setResultHasFile(FileUtil.exist(file));
            // 列表展示构建节点名称（节点被删除时留空，前端回退显示 id/本机）
            if (StrUtil.isNotEmpty(buildInfoModel.getBuildNodeId())) {
                NodeModel buildNode = nodeService.getByKey(buildInfoModel.getBuildNodeId(), false);
                buildInfoModel.setBuildNodeName(buildNode == null ? null : buildNode.getName());
            }
        });
        return JsonMessage.success("", page);
    }

    /**
     * load build list with params
     *
     * @return json
     */
    @GetMapping(value = "/build/get", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<BuildInfoModel> getBuildListAll(String id, HttpServletRequest request) {
        // load list with page
        BuildInfoModel buildInfoModel = buildInfoService.getByKey(id, request);
        Assert.notNull(buildInfoModel, I18nMessageUtil.get("i18n.build_not_exist.c2ac"));
        // 触发器 token 不随详情元数据下发
        buildInfoModel.setTriggerToken(null);
        // 构建方式是「节点构建」时源码目录在节点上，Server 本地看不到
        int buildMode = BuildMode.normalize(buildInfoModel.getBuildMode(), buildInfoModel.getBuildNodeId());
        buildInfoModel.setBuildMode(buildMode);
        if (BuildMode.isNode(buildMode)) {
            Map<String, Boolean> remoteSourceExists = this.queryRemoteSourceExists(java.util.Collections.singletonList(buildInfoModel));
            buildInfoModel.setSourceDirExist(remoteSourceExists.get(buildInfoModel.getId()));
        } else {
            File source = BuildUtil.getSourceById(buildInfoModel.getId());
            buildInfoModel.setSourceDirExist(FileUtil.exist(source));
        }
        //
        File file = BuildUtil.getHistoryPackageFile(buildInfoModel.getId(), buildInfoModel.getBuildId(), buildInfoModel.getResultDirFile());
        buildInfoModel.setResultHasFile(FileUtil.exist(file));
        if (StrUtil.isNotEmpty(buildInfoModel.getBuildNodeId())) {
            NodeModel buildNode = nodeService.getByKey(buildInfoModel.getBuildNodeId(), false);
            buildInfoModel.setBuildNodeName(buildNode == null ? null : buildNode.getName());
        }
        return JsonMessage.success("", buildInfoModel);
    }

    /**
     * 校验构建节点是否可用（只对「节点构建」生效）
     *
     * @param buildNodeId     构建节点 ID
     * @param repositoryModel 仓库
     * @param request         请求（用于工作空间隔离校验）
     */
    private void checkBuildNode(String buildNodeId, RepositoryModel repositoryModel, HttpServletRequest request) {
        Assert.hasText(buildNodeId, I18nMessageUtil.get("i18n.build_node_required.5d9c"));
        Assert.state(RepositoryModel.RepoType.Git.getCode() == repositoryModel.getRepoType(),
            I18nMessageUtil.get("i18n.build_node_repo_type_unsupported.4b18"));
        NodeModel nodeModel = nodeService.getByKey(buildNodeId, request);
        Assert.notNull(nodeModel, I18nMessageUtil.get("i18n.build_node_invalid.7f3a"));
        Assert.state(nodeModel.getOpenStatus() != null && nodeModel.getOpenStatus() == 1,
            I18nMessageUtil.get("i18n.build_node_disabled.2a77"));
        MachineNodeModel machineNodeModel = machineNodeServer.getByKey(nodeModel.getMachineId(), false);
        Assert.state(machineNodeModel != null && machineNodeModel.getBuildEnabled() != null && machineNodeModel.getBuildEnabled() == 1,
            I18nMessageUtil.get("i18n.build_node_disabled.2a77"));
        // 能力校验：节点此刻离线时不阻断保存（运行时仍会再校验一次）；
        // 能连上但不满足能力时直接拒绝，避免用户配好等到构建时才失败。
        JSONObject info = null;
        try {
            info = new BuildNodeClient(nodeModel).info();
        } catch (Exception e) {
            log.warn("build node info query failed when saving: {}", buildNodeId, e);
        }
        if (info != null) {
            AgentEngine agentEngine = AgentPackageResolver.resolveEngine(info);
            Assert.state(agentEngine == AgentEngine.GO, I18nMessageUtil.get("i18n.build_node_not_go_agent.8e4b"));
            Assert.state(AgentPackageResolver.hasCapability(info, AgentPackageResolver.CAPABILITY_BUILD),
                I18nMessageUtil.get("i18n.build_node_unsupported_capability.6b02"));
        }
    }

    /**
     * 批量探测远程构建节点上的源码目录是否存在
     * <p>
     * 每个节点一次请求，避免列表逐行发请求；节点不可达时按 false 处理（与本地目录不可用语义一致）。
     *
     * @param buildInfoModels 当前页的构建配置
     * @return 构建 ID -&gt; 源码目录是否存在
     */
    private Map<String, Boolean> queryRemoteSourceExists(List<BuildInfoModel> buildInfoModels) {
        Map<String, Boolean> result = new HashMap<>(CollUtil.size(buildInfoModels));
        Map<String, List<String>> grouped = new HashMap<>(4);
        for (BuildInfoModel buildInfoModel : buildInfoModels) {
            if (StrUtil.isEmpty(buildInfoModel.getBuildNodeId())) {
                continue;
            }
            grouped.computeIfAbsent(buildInfoModel.getBuildNodeId(), key -> new ArrayList<>()).add(buildInfoModel.getId());
        }
        grouped.forEach((nodeId, ids) -> {
            NodeModel nodeModel = nodeService.getByKey(nodeId, false);
            if (nodeModel == null) {
                ids.forEach(id -> result.put(id, false));
                return;
            }
            try {
                result.putAll(new BuildNodeClient(nodeModel).sourceExists(ids));
            } catch (Exception e) {
                log.warn("query build node source dir failed: {}", nodeId, e);
                ids.forEach(id -> result.put(id, false));
            }
        });
        return result;
    }

    /**
     * 可选的构建节点列表（当前工作空间 + 已开启构建能力 + 在线）
     *
     * @return 节点列表
     */
    @GetMapping(value = "/build/node/list", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<List<JSONObject>> listBuildNode(HttpServletRequest request) {
        List<NodeModel> nodeList = nodeService.listByWorkspace(request);
        List<JSONObject> result = new ArrayList<>();
        for (NodeModel nodeModel : nodeList) {
            if (nodeModel.getOpenStatus() == null || nodeModel.getOpenStatus() != 1) {
                continue;
            }
            MachineNodeModel machineNodeModel = machineNodeServer.getByKey(nodeModel.getMachineId(), false);
            if (machineNodeModel == null || machineNodeModel.getBuildEnabled() == null || machineNodeModel.getBuildEnabled() != 1) {
                continue;
            }
            JSONObject item = new JSONObject();
            item.put("id", nodeModel.getId());
            item.put("name", nodeModel.getName());
            item.put("machineId", nodeModel.getMachineId());
            item.put("buildMaxConcurrency", machineNodeModel.getBuildMaxConcurrency() == null ? 1 : machineNodeModel.getBuildMaxConcurrency());
            String engine = null;
            boolean supportBuild = false;
            try {
                JSONObject info = new BuildNodeClient(nodeModel).info();
                AgentEngine agentEngine = AgentPackageResolver.resolveEngine(info);
                engine = agentEngine.getName();
                supportBuild = agentEngine == AgentEngine.GO
                    && AgentPackageResolver.hasCapability(info, AgentPackageResolver.CAPABILITY_BUILD);
            } catch (Exception e) {
                log.warn("query build node info failed: {}", nodeModel.getId(), e);
            }
            item.put("engine", engine);
            // online 为历史字段：语义一直是「能否承担构建」，与节点是否在线无关，保留给老前端
            item.put("online", supportBuild);
            // buildable 为新字段，明确表达「能否承担构建」，前端优先读它（只增不改，兼容老客户端）
            item.put("buildable", supportBuild);
            result.add(item);
        }
        return JsonMessage.success("", result);
    }

    /**
     * load build list with params
     *
     * @return json
     */
    @GetMapping(value = "/build/list_group_all", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<List<String>> getBuildGroupAll(HttpServletRequest request) {
        // load list with page
        List<String> group = buildInfoService.listGroup(request);
        return JsonMessage.success("", group);
    }

    /**
     * edit build info
     *
     * @param id            构建ID
     * @param name          构建名称
     * @param repositoryId  仓库ID
     * @param resultDirFile 构建产物目录
     * @param script        构建命令
     * @param releaseMethod 发布方法
     * @param branchName    分支名称
     * @param webhook       webhook
     * @param extraData     构建的其他信息
     * @param autoBuildCron 自动构建表达是
     * @param branchTagName 标签名
     * @return json
     */
    @RequestMapping(value = "/build/edit", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EDIT)
    public IJsonMessage<String> updateBuild(String id,
                                            @ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.build_name_not_empty.4154") String name,
                                            @ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.repository_info_cannot_be_empty.67d2") String repositoryId,
                                            @ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.build_product_dir_not_empty.ba06", range = "1:200") String resultDirFile,
                                            @ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.build_command_not_empty.2e37") String script,
                                            @ValidatorItem(value = ValidatorRule.POSITIVE_INTEGER, msg = "i18n.incorrect_publish_method.e095") int releaseMethod,
                                            String branchName, String branchTagName, String webhook, String autoBuildCron,
                                            String extraData, String group,
                                            @ValidatorItem(value = ValidatorRule.POSITIVE_INTEGER, msg = "i18n.build_method_incorrect.5319") int buildMode,
                                            String aliasCode,
                                            @ValidatorItem(value = ValidatorRule.NUMBERS, msg = "i18n.correct_retention_days_required.d542") Integer resultKeepDay,
                                            String buildEnvParameter,
                                            String buildNodeId,
                                            HttpServletRequest request) {
        // 根据 repositoryId 查询仓库信息（含共享给当前空间的仓库）
        RepositoryModel repositoryModel = repositoryAccessService.getVisible(repositoryId, request, true);
        Assert.notNull(repositoryModel, I18nMessageUtil.get("i18n.invalid_repository_info.b4ad"));
        // 如果是 GIT 需要检测分支是否存在
        if (RepositoryModel.RepoType.Git.getCode() == repositoryModel.getRepoType()) {
            Assert.hasText(branchName, I18nMessageUtil.get("i18n.branch_required.5095"));
        } else if (RepositoryModel.RepoType.Svn.getCode() == repositoryModel.getRepoType()) {
            // 如果是 SVN
            branchName = "trunk";
        }
        ResultDirFileAction resultDirFileAction = ResultDirFileAction.parse(resultDirFile);
        resultDirFileAction.check();
        //
        Assert.state(buildMode == BuildMode.Local.getCode() || buildMode == BuildMode.Container.getCode() || buildMode == BuildMode.Node.getCode(),
            I18nMessageUtil.get("i18n.select_correct_build_method.84c4"));
        if (buildMode == BuildMode.Container.getCode()) {
            // 验证 dsl 内容
            this.checkDocker(script, request);
            // 容器构建不能使用 ant 模式
            Assert.state(resultDirFileAction.getType() == ResultDirFileAction.Type.ORIGINAL, I18nMessageUtil.get("i18n.container_build_product_path_cannot_use_ant_pattern.ddc7"));
        } else {
            if (StrUtil.startWith(script, ServerConst.REF_SCRIPT)) {
                String scriptId = StrUtil.removePrefix(script, ServerConst.REF_SCRIPT);
                ScriptModel keyAndGlobal = scriptServer.getByKeyAndGlobal(scriptId, request, I18nMessageUtil.get("i18n.select_correct_script.ff2d"));
                Assert.notNull(keyAndGlobal, I18nMessageUtil.get("i18n.select_correct_script.ff2d"));
            }
        }
        if (buildExtConfig.isCheckDeleteCommand()) {
            // 判断删除命令
            Assert.state(!CommandUtil.checkContainsDel(script), I18nMessageUtil.get("i18n.build_command_no_delete.df52"));
        }
        // 构建节点校验：只有「节点构建」才有构建节点，本地构建/容器构建一律不使用节点
        if (buildMode == BuildMode.Node.getCode()) {
            this.checkBuildNode(buildNodeId, repositoryModel, request);
            // 节点构建与容器构建是互斥的两种方式：接口直传容器专属参数（runsOn/dockerFile/fromTag 等）时直接拒绝，
            // 否则这些字段会被静默落库但不生效，用户在页面上看不到原因。
            JSONObject nodeBuildExtra = StrUtil.isBlank(extraData) ? null : JSON.parseObject(extraData);
            if (nodeBuildExtra != null) {
                boolean containerField = StrUtil.isNotBlank(nodeBuildExtra.getString("runsOn"))
                    || StrUtil.isNotBlank(nodeBuildExtra.getString("dockerFile"))
                    || StrUtil.isNotBlank(nodeBuildExtra.getString("fromTag"))
                    || StrUtil.isNotBlank(nodeBuildExtra.getString("contextDir"));
                Assert.state(!containerField, I18nMessageUtil.get("i18n.build_node_container_build_unsupported.2e6c"));
            }
        }
        // 查询构建信息
        BuildInfoModel buildInfoModel = buildInfoService.getByKey(id, request);
        if (StrUtil.isNotEmpty(id)) {
            // 带不存在的 id 走 updateById → 影响 0 行并抛 cannot_execute_error（文案只有「不能执行：error」），
            // 这里提前给出「数据不存在」的 405 提示（BUGS B-025）
            Assert.notNull(buildInfoModel, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        }
        buildInfoModel = ObjectUtil.defaultIfNull(buildInfoModel, new BuildInfoModel());
        // 容器安装的服务端不能使用本地构建：前端只在向导里把选项置灰，默认值和接口直传仍可能带 Local。
        // 新建或从其它方式切到本地构建一律拒绝；存量本地构建（历史上已保存）保持可编辑、可执行，避免破坏既有配置。
        if (buildMode == BuildMode.Local.getCode() && this.inDocker()) {
            boolean existingLocal = StrUtil.isNotEmpty(id)
                && BuildMode.normalize(buildInfoModel.getBuildMode(), buildInfoModel.getBuildNodeId()) == BuildMode.Local.getCode();
            Assert.state(existingLocal, I18nMessageUtil.get("i18n.container_local_build_unsupported.7c1e"));
        }
        // 设置参数
        Opt.ofBlankAble(webhook).ifPresent(s -> Validator.validateMatchRegex(RegexPool.URL_HTTP, s, I18nMessageUtil.get("i18n.invalid_webhooks_address.d836")));
        Opt.ofBlankAble(aliasCode).ifPresent(s -> Validator.validateGeneral(s, I18nMessageUtil.get("i18n.alias_code_validation.8b99")));
        //
        // 构建定时执行会在服务端主机跑构建脚本：表达式变更要求执行权限
        this.requireExecuteForScheduledExecution(request, autoBuildCron, buildInfoModel.getAutoBuildCron());
        buildInfoModel.setAutoBuildCron(this.checkCron(autoBuildCron));
        buildInfoModel.setWebhook(webhook);
        buildInfoModel.setRepositoryId(repositoryId);
        buildInfoModel.setName(name);
        buildInfoModel.setAliasCode(aliasCode);
        buildInfoModel.setBranchName(branchName);
        buildInfoModel.setBranchTagName(branchTagName);
        buildInfoModel.setResultDirFile(resultDirFile);
        buildInfoModel.setScript(script);
        buildInfoModel.setGroup(group);
        buildInfoModel.setResultKeepDay(resultKeepDay);
        buildInfoModel.setBuildMode(buildMode);
        buildInfoModel.setBuildEnvParameter(buildEnvParameter);
        // 只有「节点构建」保存构建节点，其它构建方式清空，避免切换构建方式后残留脏数据
        buildInfoModel.setBuildNodeId(buildMode == BuildMode.Node.getCode() ? StrUtil.emptyToDefault(buildNodeId, null) : null);
        // 发布方式
        BuildReleaseMethod releaseMethod1 = BaseEnum.getEnum(BuildReleaseMethod.class, releaseMethod);
        Assert.notNull(releaseMethod1, I18nMessageUtil.get("i18n.incorrect_publish_method.e095"));
        buildInfoModel.setReleaseMethod(releaseMethod1.getCode());
        // 把 extraData 信息转换成 JSON 字符串 ,不能直接使用 io.jpom.build.BuildExtraModule
        // extraData 是可选参数：接口直连（脚本/第三方对接）可能不传，历史/异常输入也不能变成 500 空指针
        JSONObject jsonObject = BuildExtraDataUtil.parse(extraData);

        // 验证发布方式 和 extraData 信息
        if (releaseMethod1 == BuildReleaseMethod.Project) {
            this.formatProject(jsonObject, request);
        } else if (releaseMethod1 == BuildReleaseMethod.Ssh) {
            this.formatSsh(jsonObject, request);
        } else if (releaseMethod1 == BuildReleaseMethod.Outgiving) {
            this.formatOutGiving(jsonObject);
        } else if (releaseMethod1 == BuildReleaseMethod.LocalCommand) {
            this.formatLocalCommand(jsonObject);
            jsonObject.put("releaseMethodDataId", "LocalCommand");
        } else if (releaseMethod1 == BuildReleaseMethod.DockerImage) {
            // dockerSwarmId default
            String dockerSwarmId = this.formatDocker(jsonObject, request);
            jsonObject.put("releaseMethodDataId", dockerSwarmId);
        } else if (releaseMethod1 == BuildReleaseMethod.Ftp){
            this.formatFtp(jsonObject, request);
        } else if (releaseMethod1 == BuildReleaseMethod.SshProject) {
            this.formatSshProject(jsonObject, request);
        }
        // 检查关联数据ID
        buildInfoModel.setReleaseMethodDataId(jsonObject.getString("releaseMethodDataId"));
        if (buildInfoModel.getReleaseMethod() != BuildReleaseMethod.No.getCode()) {
            Assert.hasText(buildInfoModel.getReleaseMethodDataId(), I18nMessageUtil.get("i18n.no_publish_distribution_related_data_id.a077"));
        }
        // 验证服务端脚本
        String noticeScriptId = jsonObject.getString("noticeScriptId");
        if (StrUtil.isNotEmpty(noticeScriptId)) {
            List<String> list = StrUtil.splitTrim(noticeScriptId, StrUtil.COMMA);
            for (String noticeScriptIdItem : list) {
                ScriptModel scriptModel = scriptServer.getByKey(noticeScriptIdItem, request);
                Assert.notNull(scriptModel, I18nMessageUtil.get("i18n.server_script_not_exist.de24"));
            }
        }
        buildInfoModel.setExtraData(jsonObject.toJSONString());

        // 已有定时/触发器的构建：修改构建内容等同于修改自动执行的动作，需要执行权限
        if (StrUtil.isNotEmpty(id)) {
            BuildInfoModel original = buildInfoService.getByKey(id, request);
            if (original != null) {
                boolean autoRunnable = StrUtil.isNotEmpty(original.getAutoBuildCron()) || StrUtil.isNotEmpty(original.getTriggerToken());
                int originalBuildMode = BuildMode.normalize(original.getBuildMode(), original.getBuildNodeId());
                String originalBuildNodeId = originalBuildMode == BuildMode.Node.getCode() ? original.getBuildNodeId() : null;
                boolean contentChanged = !StrUtil.equals(original.getRepositoryId(), buildInfoModel.getRepositoryId())
                    || !StrUtil.equals(original.getBranchName(), buildInfoModel.getBranchName())
                    || !StrUtil.equals(original.getBranchTagName(), buildInfoModel.getBranchTagName())
                    || !StrUtil.equals(original.getScript(), buildInfoModel.getScript())
                    || !StrUtil.equals(original.getResultDirFile(), buildInfoModel.getResultDirFile())
                    || !StrUtil.equals(original.getBuildEnvParameter(), buildInfoModel.getBuildEnvParameter())
                    || !StrUtil.equals(originalBuildNodeId, buildInfoModel.getBuildNodeId())
                    || !StrUtil.equals(original.getExtraData(), buildInfoModel.getExtraData())
                    || !StrUtil.equals(original.getReleaseMethodDataId(), buildInfoModel.getReleaseMethodDataId())
                    || !StrUtil.equals(String.valueOf(original.getReleaseMethod()), String.valueOf(buildInfoModel.getReleaseMethod()))
                    || originalBuildMode != buildInfoModel.getBuildMode();
                this.requireExecuteForAutoRunnableContent(request, autoRunnable, contentChanged);
            }
        }

        // 新增构建信息
        if (StrUtil.isEmpty(id)) {
            // set default buildId
            buildInfoModel.setBuildId(0);
            buildInfoService.insert(buildInfoModel);
            return JsonMessage.success(I18nMessageUtil.get("i18n.addition_succeeded.3fda"), buildInfoModel.getId());
        }

        buildInfoService.updateById(buildInfoModel, request);
        return JsonMessage.success(I18nMessageUtil.get("i18n.modify_success.69be"), buildInfoModel.getId());
    }

    /**
     * 当前服务端是否以容器方式安装（官方镜像带 JPOM_PKG 环境变量）
     * <p>独立方法便于单测覆盖；判定口径与 check-system 的 inDocker 一致。</p>
     */
    protected boolean inDocker() {
        return JpomManifest.isInDocker();
    }

    private void checkDocker(String script, HttpServletRequest request) {
        String workspaceId = buildInfoService.getCheckUserWorkspace(request);
        DockerYmlDsl build = DockerYmlDsl.build(script);
        //
        IDockerConfigPlugin plugin = (IDockerConfigPlugin) PluginFactory.getPlugin(DockerInfoService.DOCKER_PLUGIN_NAME);
        build.check(dockerInfoService, machineDockerServer, workspaceId, plugin);
        //
        String fromTag = build.getFromTag();
        if (StrUtil.isNotEmpty(fromTag)) {
            //
            int count = dockerInfoService.countByTag(workspaceId, fromTag);
            Assert.state(count > 0, fromTag + I18nMessageUtil.get("i18n.docker_not_found.2a2e"));
        }
    }

    /**
     * 验证构建信息
     * 当发布方式为【SSH】的时候
     *
     * @param jsonObject 配置信息
     */
    private void formatSsh(JSONObject jsonObject, HttpServletRequest request) {
        // 发布方式
        String releaseMethodDataId = jsonObject.getString("releaseMethodDataId_3");
        Assert.hasText(releaseMethodDataId, I18nMessageUtil.get("i18n.ssh_item_distribution_required.2884"));

        String releasePath = jsonObject.getString("releasePath");
        Assert.hasText(releasePath, I18nMessageUtil.get("i18n.publish_to_ssh_directory_required.56a6"));
        releasePath = FileUtil.normalize(releasePath);
        String releaseCommand = jsonObject.getString("releaseCommand");
        List<String> strings = StrUtil.splitTrim(releaseMethodDataId, StrUtil.COMMA);
        for (String releaseMethodDataIdItem : strings) {
            SshModel sshServiceItem = sshService.getByKey(releaseMethodDataIdItem, request);
            Assert.notNull(sshServiceItem, I18nMessageUtil.get("i18n.no_corresponding_ssh_item.2deb"));
            //
            WhitelistChannelService channelService = this.whitelistChannelService;
            if (releasePath.startsWith(StrUtil.SLASH)) {
                // 以根路径开始（目录来自授权条目，历史字段只在迁移未完成时兜底）
                List<String> fileDirs = channelService.sshDirs(sshServiceItem.getWorkspaceId(), sshServiceItem.getMachineSshId(),
                    sshServiceItem::fileDirs);
                Assert.notEmpty(fileDirs, sshServiceItem.getName() + I18nMessageUtil.get("i18n.ssh_unauthorized_directory.df78"));

                boolean find = false;
                for (String fileDir : fileDirs) {
                    if (FileUtil.isSub(new File(fileDir), new File(releasePath))) {
                        find = true;
                    }
                }
                Assert.state(find, sshServiceItem.getName() + I18nMessageUtil.get("i18n.ssh_unauthorized_directory.df78"));
            }
            // 发布命令
            if (StrUtil.isNotEmpty(releaseCommand)) {
                int length = releaseCommand.length();
                Assert.state(length <= 4000, I18nMessageUtil.get("i18n.publish_command_length_limit.66b0"));
                //return JsonMessage.getString(405, "请输入发布命令");
                String[] commands = StrUtil.splitToArray(releaseCommand, StrUtil.LF);

                List<String> deniedCommands = channelService.sshDenyCommands(sshServiceItem.getWorkspaceId(), sshServiceItem.getMachineSshId(),
                    () -> WhitelistChannelMigration.splitCommands(sshServiceItem.getNotAllowedCommand()));
                for (String commandItem : commands) {
                    boolean checkInputItem = SshModel.checkInputItem(deniedCommands, commandItem);
                    Assert.state(checkInputItem, sshServiceItem.getName() + I18nMessageUtil.get("i18n.publish_command_contains_forbidden_command.097d"));
                }
            }
        }
        jsonObject.put("releaseMethodDataId", releaseMethodDataId);
    }

    /**
     * 验证构建信息
     * 当发布方式为【FTP】的时候
     *
     * @param jsonObject 配置信息
     */
    private void formatFtp(JSONObject jsonObject, HttpServletRequest request) {
        // 发布方式
        String releaseMethodDataId = jsonObject.getString("releaseMethodDataId_6");
        Assert.hasText(releaseMethodDataId, I18nMessageUtil.get("i18n.ftp_selection.c903"));

        // 前端 FTP 分支写入的是 releaseFtpPath（ReleaseManage.doFtp 也读它），
        // 这里读 releasePath 会踩到 SSH 分支的残留目录：新建 FTP 构建直接保存失败，
        // 或复用了 SSH 的目录导致授权目录校验对不上
        String releasePath = jsonObject.getString("releaseFtpPath");
        Assert.hasText(releasePath, I18nMessageUtil.get("i18n.ftp_directory.a790"));
        releasePath = FileUtil.normalize(releasePath);
        List<String> strings = StrUtil.splitTrim(releaseMethodDataId, StrUtil.COMMA);
        for (String releaseMethodDataIdItem : strings) {
            FtpModel ftpServiceItem = ftpService.getByKey(releaseMethodDataIdItem, request);
            Assert.notNull(ftpServiceItem, I18nMessageUtil.get("i18n.no_ftp_item.8e39"));
            //
            if (releasePath.startsWith(StrUtil.SLASH)) {
                // 以根路径开始（目录来自授权条目，历史字段只在迁移未完成时兜底）
                List<String> fileDirs = this.whitelistChannelService.ftpDirs(ftpServiceItem.getWorkspaceId(),
                    ftpServiceItem.getMachineFtpId(), ftpServiceItem::fileDirs);
                Assert.notEmpty(fileDirs, ftpServiceItem.getName() + I18nMessageUtil.get("i18n.ftp_unauthorized_directory.df73"));

                boolean find = false;
                for (String fileDir : fileDirs) {
                    if (FileUtil.isSub(new File(fileDir), new File(releasePath))) {
                        find = true;
                    }
                }
                Assert.state(find, ftpServiceItem.getName() + I18nMessageUtil.get("i18n.ftp_unauthorized_directory.df73"));
            }

        }
        jsonObject.put("releaseMethodDataId", releaseMethodDataId);
    }

    /**
     * 验证构建信息
     * 当发布方式为【SSH 项目】的时候（支持多选，逗号分隔）
     *
     * @param jsonObject 配置信息
     * @param request    请求
     */
    private void formatSshProject(JSONObject jsonObject, HttpServletRequest request) {
        String releaseMethodDataId = jsonObject.getString("releaseMethodDataId");
        Assert.hasText(releaseMethodDataId, I18nMessageUtil.get("i18n.ssh_project_selection_required.8e2a"));
        // 前端口径是数组 join，接口直传也要去重并逐个校验工作空间归属
        Set<String> ids = parseSshProjectTargets(releaseMethodDataId);
        Assert.notEmpty(ids, I18nMessageUtil.get("i18n.ssh_project_selection_required.8e2a"));
        for (String id : ids) {
            SshProjectModel project = this.sshProjectService.getByKey(id, request);
            Assert.notNull(project, I18nMessageUtil.get("i18n.ssh_project_not_exist.5d18") + id);
        }
        jsonObject.put("releaseMethodDataId", String.join(",", ids));
    }

    /**
     * 解析 SSH 项目发布目标（支持多选）：去空白、按选择顺序去重
     *
     * @param releaseMethodDataId 逗号分隔的项目 id
     * @return 目标 id 集合
     */
    static Set<String> parseSshProjectTargets(String releaseMethodDataId) {
        if (StrUtil.isBlank(releaseMethodDataId)) {
            return new LinkedHashSet<>();
        }
        return new LinkedHashSet<>(StrUtil.splitTrim(releaseMethodDataId, StrUtil.COMMA));
    }

    private String formatDocker(JSONObject jsonObject, HttpServletRequest request) {
        // 发布命令
        String dockerfile = jsonObject.getString("dockerfile");
        Assert.hasText(dockerfile, I18nMessageUtil.get("i18n.dockerfile_path_required.69ac"));
        String fromTag = jsonObject.getString("fromTag");
        if (StrUtil.isNotEmpty(fromTag)) {
            Assert.hasText(fromTag, I18nMessageUtil.get("i18n.docker_label_required.b690"));
            String workspaceId = dockerInfoService.getCheckUserWorkspace(request);
            int count = dockerInfoService.countByTag(workspaceId, fromTag);
            Assert.state(count > 0, I18nMessageUtil.get("i18n.docker_tag_incorrect.8b62"));
        }
        String dockerTag = jsonObject.getString("dockerTag");
        Assert.hasText(dockerTag, I18nMessageUtil.get("i18n.image_tag_required.92cf"));
        //
        String dockerSwarmId = jsonObject.getString("dockerSwarmId");
        if (StrUtil.isEmpty(dockerSwarmId)) {
            return "DockerImage";
        }
        String dockerSwarmServiceName = jsonObject.getString("dockerSwarmServiceName");
        Assert.hasText(dockerSwarmServiceName, I18nMessageUtil.get("i18n.service_name_in_cluster_required.5446"));
        return dockerSwarmId;
    }

    private void formatLocalCommand(JSONObject jsonObject) {
        // 发布命令
        String releaseCommand = jsonObject.getString("releaseCommand");
        if (StrUtil.isNotEmpty(releaseCommand)) {
            int length = releaseCommand.length();
            Assert.state(length <= 4000, I18nMessageUtil.get("i18n.publish_command_length_limit.66b0"));
        }
    }

    private void formatOutGiving(JSONObject jsonObject) {
        String releaseMethodDataId = jsonObject.getString("releaseMethodDataId_1");
        Assert.hasText(releaseMethodDataId, I18nMessageUtil.get("i18n.distribution_project_required.2560"));
        jsonObject.put("releaseMethodDataId", releaseMethodDataId);
        //
        this.checkProjectSecondaryDirectory(jsonObject);
    }

    /**
     * 验证构建信息
     * 当发布方式为【项目】的时候
     *
     * @param jsonObject 配置信息
     */
    private void formatProject(JSONObject jsonObject, HttpServletRequest request) {
        String releaseMethodDataId2Node = jsonObject.getString("releaseMethodDataId_2_node");
        String releaseMethodDataId2Project = jsonObject.getString("releaseMethodDataId_2_project");

        Assert.state(!StrUtil.hasEmpty(releaseMethodDataId2Node, releaseMethodDataId2Project), I18nMessageUtil.get("i18n.select_node_and_project.6021"));
        // 发布目标节点必须属于当前工作空间：与 SSH / FTP / SSH 项目一致，
        // 否则构建可把产物投递到他人工作空间的节点项目（含 clearOld 清空目录）
        Assert.notNull(nodeService.getByKey(releaseMethodDataId2Node, request), I18nMessageUtil.get("i18n.node_does_not_exist.4ce4"));
        jsonObject.put("releaseMethodDataId", String.format("%s:%s", releaseMethodDataId2Node, releaseMethodDataId2Project));
        //
        String afterOpt = jsonObject.getString("afterOpt");
        AfterOpt afterOpt1 = BaseEnum.getEnum(AfterOpt.class, Convert.toInt(afterOpt, 0));
        Assert.notNull(afterOpt1, I18nMessageUtil.get("i18n.post_packaging_action_required.bf66"));
        //
        String clearOld = jsonObject.getString("clearOld");
        jsonObject.put("afterOpt", afterOpt1.getCode());
        jsonObject.put("clearOld", Convert.toBool(clearOld, false));
        //
        this.checkProjectSecondaryDirectory(jsonObject);
    }

    private void checkProjectSecondaryDirectory(JSONObject jsonObject) {
        //
        String projectSecondaryDirectory = jsonObject.getString("projectSecondaryDirectory");
        Opt.ofBlankAble(projectSecondaryDirectory).ifPresent(s -> FileUtils.checkSlip(s, e -> new IllegalArgumentException(I18nMessageUtil.get("i18n.second_level_directory_cannot_skip_levels.c9fb") + e.getMessage())));
    }

    /**
     * 获取分支信息
     *
     * @param repositoryId 仓库id
     * @param request      请求
     * @return json
     * @throws Exception 异常
     */
    @RequestMapping(value = "/build/branch-list", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<JSONObject> branchList(
        @ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.repository_id_cannot_be_empty.a42c") String repositoryId,
        HttpServletRequest request) throws Exception {
        // 根据 repositoryId 查询仓库信息（按当前工作空间校验仓库归属，避免跨工作空间访问）
        // 注意：这里必须 fill=false，RepositoryService.fillSelectResult 会把密码/私钥脱敏置空，
        // 传给 git 插件后就是空凭证，表现为 HTTP 账号密码认证失败、SSH Auth fail for methods 'publickey'
        RepositoryModel repositoryModel = repositoryAccessService.getVisible(repositoryId, request, false);
        Assert.notNull(repositoryModel, I18nMessageUtil.get("i18n.invalid_repository_info.b4ad"));
        //
        Assert.state(repositoryModel.getRepoType() == 0, I18nMessageUtil.get("i18n.only_git_repositories_have_branch_info.d7f7"));
        IPlugin plugin = PluginFactory.getPlugin("git-clone");
        Map<String, Object> map = repositoryModel.toMap();
        Tuple branchAndTagList = (Tuple) plugin.execute("branchAndTagList", map);
        Assert.notNull(branchAndTagList, I18nMessageUtil.get("i18n.no_any_branch.d042"));
        JSONObject jsonObject = new JSONObject();
        List<Object> collection = branchAndTagList.toList();
        jsonObject.put("branch", CollUtil.get(collection, 0));
        jsonObject.put("tags", CollUtil.get(collection, 1));
        return JsonMessage.success("", jsonObject);
    }


    /**
     * 删除构建信息
     *
     * @param id 构建ID
     * @return json
     */
    @PostMapping(value = "/build/delete", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.DEL)
    public IJsonMessage<Object> delete(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.data_id_not_found.1b0a") String id, HttpServletRequest request) {
        this.delById(id, request);
        return JsonMessage.success(I18nMessageUtil.get("i18n.delete_success_with_cleanup.6155"));
    }


    private void delById(String id, HttpServletRequest request) {
        // 查询构建信息
        BuildInfoModel buildInfoModel = buildInfoService.getByKey(id, request);
        Assert.notNull(buildInfoModel, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        //
        String e = buildExecuteService.checkStatus(buildInfoModel);
        Assert.isNull(e, () -> e);
        // 删除构建历史
        dbBuildHistoryLogService.delByWorkspace(request, entity -> entity.set("buildDataId", buildInfoModel.getId()));
        // 删除构建信息文件
        File file = BuildUtil.getBuildDataFile(buildInfoModel.getId());
        // 快速删除
        boolean fastDel = CommandUtil.systemFastDel(file);
        //
        Assert.state(!fastDel, I18nMessageUtil.get("i18n.cleanup_history_build_failed_retrying.088e"));
        // 删除构建信息数据
        buildInfoService.delByKey(buildInfoModel.getId(), request);
    }

    /**
     * 批量删除构建信息
     *
     * @param ids 构建ID
     * @return json
     */
    @PostMapping(value = "/build/batch-delete", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.DEL)
    public IJsonMessage<Object> batchDelete(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.data_id_not_found.1b0a") String ids, HttpServletRequest request) {
        List<String> list = StrUtil.splitTrim(ids, StrUtil.COMMA);
        for (String s : list) {
            this.delById(s, request);
        }
        return JsonMessage.success(I18nMessageUtil.get("i18n.delete_success_with_cleanup.6155"));
    }


    /**
     * 清除构建信息
     *
     * @param id 构建ID
     * @return json
     */
    @PostMapping(value = "/build/clean-source", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EXECUTE)
    public IJsonMessage<Object> cleanSource(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.data_id_not_found.1b0a") String id, HttpServletRequest request) {
        // 查询构建信息
        BuildInfoModel buildInfoModel = buildInfoService.getByKey(id, request);
        Assert.notNull(buildInfoModel, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        File source = BuildUtil.getSourceById(buildInfoModel.getId());
        // 快速删除
        boolean fastDel = CommandUtil.systemFastDel(source);
        //
        Assert.state(!fastDel, I18nMessageUtil.get("i18n.delete_file_failure.041f"));
        return JsonMessage.success(I18nMessageUtil.get("i18n.cleanup_succeeded.02ea"));
    }

    /**
     * 排序
     *
     * @param id        节点ID
     * @param method    方法
     * @param compareId 比较的ID
     * @return msg
     */
    @GetMapping(value = "/build/sort-item", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EDIT)
    public IJsonMessage<String> sortItem(@ValidatorItem String id, @ValidatorItem String method, String compareId, HttpServletRequest request) {
        if (StrUtil.equalsIgnoreCase(method, "top")) {
            buildInfoService.sortToTop(id, request);
        } else if (StrUtil.equalsIgnoreCase(method, "up")) {
            buildInfoService.sortMoveUp(id, compareId, request);
        } else if (StrUtil.equalsIgnoreCase(method, "down")) {
            buildInfoService.sortMoveDown(id, compareId, request);
        } else {
            return new JsonMessage<>(400, I18nMessageUtil.get("i18n.unsupported_method.a1de") + method);
        }
        return new JsonMessage<>(200, I18nMessageUtil.get("i18n.operation_succeeded.3313"));
    }

}
