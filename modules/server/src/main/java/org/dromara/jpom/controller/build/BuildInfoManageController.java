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

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Opt;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.keepbx.jpom.IJsonMessage;
import cn.keepbx.jpom.model.JsonMessage;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.build.*;
import org.dromara.jpom.build.version.BuildVersionService;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.Const;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.common.validator.ValidatorConfig;
import org.dromara.jpom.common.validator.ValidatorItem;
import org.dromara.jpom.common.validator.ValidatorRule;
import org.dromara.jpom.model.BaseEnum;
import org.dromara.jpom.model.EnvironmentMapBuilder;
import org.dromara.jpom.model.data.BuildInfoModel;
import org.dromara.jpom.model.enums.BuildMode;
import org.dromara.jpom.model.enums.BuildStatus;
import org.dromara.jpom.model.log.BuildHistoryLog;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.service.dblog.BuildInfoService;
import org.dromara.jpom.service.dblog.DbBuildHistoryLogService;
import org.dromara.jpom.service.system.WorkspaceEnvVarService;
import org.dromara.jpom.util.BuildExtraDataUtil;
import org.dromara.jpom.util.FileUtils;
import org.dromara.jpom.util.StringUtil;
import org.springframework.http.MediaType;
import org.springframework.util.Assert;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * new build info manage controller
 * ` *
 *
 * @author Hotstrip
 * @since 2021-08-23
 */
@RestController
@Feature(cls = ClassFeature.BUILD)
public class BuildInfoManageController extends BaseServerController {

    private final BuildInfoService buildInfoService;
    private final DbBuildHistoryLogService dbBuildHistoryLogService;
    private final BuildExecuteService buildExecuteService;
    private final WorkspaceEnvVarService workspaceEnvVarService;
    private final BuildVersionService buildVersionService;

    public BuildInfoManageController(BuildInfoService buildInfoService,
                                     DbBuildHistoryLogService dbBuildHistoryLogService,
                                     BuildExecuteService buildExecuteService,
                                     WorkspaceEnvVarService workspaceEnvVarService,
                                     BuildVersionService buildVersionService) {
        this.buildInfoService = buildInfoService;
        this.dbBuildHistoryLogService = dbBuildHistoryLogService;
        this.buildExecuteService = buildExecuteService;
        this.workspaceEnvVarService = workspaceEnvVarService;
        this.buildVersionService = buildVersionService;
    }

    /**
     * 开始构建
     *
     * @param id id
     * @return json
     */
    @RequestMapping(value = "/build/manage/start", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EXECUTE)
    public IJsonMessage<Integer> start(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.no_data.1ac0") String id,
                                       String buildRemark,
                                       String resultDirFile,
                                       String branchName,
                                       String branchTagName,
                                       String checkRepositoryDiff,
                                       String projectSecondaryDirectory,
                                       String buildEnvParameter,
                                       String dispatchSelectProject,
                                       HttpServletRequest request) {
        BuildInfoModel item = buildInfoService.getByKey(id, request);
        Assert.notNull(item, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        // 更新数据
        BuildInfoModel update = new BuildInfoModel();
        Opt.ofBlankAble(resultDirFile).ifPresent(s -> {
            ResultDirFileAction parse = ResultDirFileAction.parse(s);
            parse.check();
            update.setResultDirFile(s);
        });
        Opt.ofBlankAble(branchName).ifPresent(update::setBranchName);
        Opt.ofBlankAble(branchTagName).ifPresent(update::setBranchTagName);
        Opt.ofBlankAble(projectSecondaryDirectory).ifPresent(s -> {
            FileUtils.checkSlip(s, e -> new IllegalArgumentException(I18nMessageUtil.get("i18n.second_level_directory_cannot_skip_levels.c9fb") + e.getMessage()));
            //
            // 历史数据的 extra_data 可能为空（早期版本/未发布构建），不能在这里变成空指针
            String extraData = item.getExtraData();
            JSONObject jsonObject = BuildExtraDataUtil.parse(extraData);
            jsonObject.put("projectSecondaryDirectory", s);
            update.setExtraData(jsonObject.toString());
        });
        // 会存在清空的情况
        update.setBuildEnvParameter(Optional.ofNullable(buildEnvParameter).orElse(StrUtil.EMPTY));
        update.setId(id);
        buildInfoService.updateById(update);
        // userModel
        UserModel userModel = getUser();
        Object[] parametersEnv = StrUtil.isNotEmpty(dispatchSelectProject) ? new Object[]{"dispatchSelectProject", dispatchSelectProject} : new Object[]{};
        // 执行构建
        return buildExecuteService.start(item.getId(), userModel, null, 0, buildRemark, checkRepositoryDiff, parametersEnv);
    }

    /**
     * 取消构建
     *
     * @param id id
     * @return json
     */
    @RequestMapping(value = "/build/manage/cancel", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EXECUTE)
    public IJsonMessage<String> cancel(@ValidatorConfig(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.no_data.1ac0")) String id, HttpServletRequest request) {
        BuildInfoModel item = buildInfoService.getByKey(id, request);
        Assert.notNull(item, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        BuildStatus nowStatus = BaseEnum.getEnum(BuildStatus.class, item.getStatus());
        Objects.requireNonNull(nowStatus);
        if (!nowStatus.isProgress()) {
            return JsonMessage.success(I18nMessageUtil.get("i18n.status_not_in_progress.f410") + nowStatus.getDesc());
        }
        // 「取消意图」先登记：节点被取消后可能回报 cancelled、构建线程也可能把终态写成 Error，
        // 由 BuildExecuteService.updateStatus 归一（BUGS B-001）
        BuildExecuteService.markCancelRequested(id);
        if (!ExecutionRegistry.get(id).isPresent()) {
            // 没有执行体：绝不能再写「已取消」（历史 bug：界面取消成功、进程还在跑）。
            // 进行中却没有执行体，只能是服务重启残留或已被别的线程收尾，按异常关闭如实记录。
            buildInfoService.updateStatus(id, BuildStatus.AbnormalShutdown, I18nMessageUtil.get("i18n.cancel_no_executor.c3d4"));
            return JsonMessage.success(I18nMessageUtil.get("i18n.cancel_no_executor_reply.f7a3"));
        }
        // 顺序很重要：先落「取消中」（界面立刻可见），再触发取消动作。
        // 反过来的话，取消动作写下的终态会被这条「取消中」覆盖，界面永远停在取消中。
        buildInfoService.updateStatus(id, BuildStatus.CancelRequested, I18nMessageUtil.get("i18n.cancel_requested.e0b2"));
        ExecutionRegistry.CancelOutcome outcome = ExecutionRegistry.requestCancel(id, I18nMessageUtil.get("i18n.manual_cancel_task.e592"));
        if (outcome == ExecutionRegistry.CancelOutcome.NOT_FOUND) {
            // 极端竞态：检查通过后执行体刚好结束，按异常关闭收口（不给假成功）
            buildInfoService.updateStatus(id, BuildStatus.AbnormalShutdown, I18nMessageUtil.get("i18n.cancel_no_executor.c3d4"));
            return JsonMessage.success(I18nMessageUtil.get("i18n.cancel_no_executor_reply.f7a3"));
        }
        return JsonMessage.success(I18nMessageUtil.get("i18n.cancel_requested_reply.d91c"));
    }

    /**
     * 获取可用环境变量
     *
     * @param id id
     * @return json
     */
    @RequestMapping(value = "/build/manage/environment", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<JSONObject> environment(String id, Integer buildMode, HttpServletRequest request) {
        BuildInfoModel item = buildInfoService.getByKey(id, request);
        EnvironmentMapBuilder environmentMapBuilder;
        // 解析变量
        if (item != null) {
            environmentMapBuilder = workspaceEnvVarService.getEnv(item.getWorkspaceId());
            environmentMapBuilder.putStr(StringUtil.parseEnvStr(item.getBuildEnvParameter()));
            //
            buildMode = item.getBuildMode();
            if (BuildMode.isContainer(buildMode)) {
                // 容器中的环境变量
                String script = item.getScript();
                DockerYmlDsl dockerYmlDsl = DockerYmlDsl.build(script);
                Map<String, String> dockerEnv = ObjectUtil.defaultIfNull(dockerYmlDsl.getEnv(), new HashMap<>(0));
                environmentMapBuilder.putStr(dockerEnv);
            }
            //
            BuildExecuteManage.appendBuildDefaultEnv(environmentMapBuilder, item);
        } else {
            String workspace = buildInfoService.getCheckUserWorkspace(request);
            environmentMapBuilder = workspaceEnvVarService.getEnv(workspace);
        }
        // 获取系统变量（本地构建与节点构建都执行真实命令；节点构建的系统变量以节点为准，这里展示 Server 侧可读部分）
        if (!BuildMode.isContainer(buildMode)) {
            ProcessBuilder processBuilder = new ProcessBuilder();
            Map<String, String> environment = processBuilder.environment();
            environment.forEach(environmentMapBuilder::putSystem);
        }
        Map<String, EnvironmentMapBuilder.Item> data = environmentMapBuilder.clonePrivacyData();
        JSONObject jsonObject = new JSONObject();
        jsonObject.put("data", data);
        jsonObject.put("privacyVariableKeywords", Const.PRIVACY_VARIABLE_KEYWORDS);
        return JsonMessage.success("", jsonObject);
    }

    /**
     * 重新发布
     *
     * @param logId logId
     * @return json
     */
    @RequestMapping(value = "/build/manage/reRelease", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EXECUTE)
    public IJsonMessage<Integer> reRelease(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.no_data.1ac0") String logId,
                                           HttpServletRequest request) {
        String workspaceId = dbBuildHistoryLogService.getCheckUserWorkspace(request);
        BuildHistoryLog buildHistoryLog = dbBuildHistoryLogService.getByKey(logId, false, entity -> entity.set("workspaceId", workspaceId));
        Assert.notNull(buildHistoryLog, I18nMessageUtil.get("i18n.no_corresponding_build_record.b3b2"));
        BuildInfoModel item = buildInfoService.getByKey(buildHistoryLog.getBuildDataId(), request);
        Assert.notNull(item, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        int buildId = buildExecuteService.rollback(buildHistoryLog, item, getUser());
        return JsonMessage.success(I18nMessageUtil.get("i18n.republishing.131d"), buildId);
    }

    /**
     * 查询构建历史在各节点的版本快照（快速回滚用）
     *
     * @param logId 构建历史ID
     * @return json
     */
    @RequestMapping(value = "/build/manage/version-list", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<JSONObject> versionList(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.no_data.1ac0") String logId,
                                                HttpServletRequest request) {
        BuildHistoryLog buildHistoryLog = this.getBuildHistoryLog(logId, request);
        return JsonMessage.success(I18nMessageUtil.get("i18n.query_success.d72b"), buildVersionService.listByLog(buildHistoryLog));
    }

    /**
     * 快速回滚：切换节点本地版本（不重新传输产物）
     *
     * @param logId     构建历史ID
     * @param restart   是否重启项目
     * @param versionId 指定版本（SSH 项目可选，为空按构建编号自动定位）
     * @param projectId 指定 SSH 项目（SSH 项目多选发布时按版本行定位）
     * @return json
     */
    @RequestMapping(value = "/build/manage/rollback-version", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EXECUTE)
    public IJsonMessage<Integer> rollbackVersion(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.no_data.1ac0") String logId,
                                                 Boolean restart,
                                                 String versionId,
                                                 String projectId,
                                                 HttpServletRequest request) {
        BuildHistoryLog buildHistoryLog = this.getBuildHistoryLog(logId, request);
        BuildInfoModel item = buildInfoService.getByKey(buildHistoryLog.getBuildDataId(), request);
        Assert.notNull(item, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        int buildId = buildExecuteService.quickRollback(buildHistoryLog, item, getUser(), !Boolean.FALSE.equals(restart), versionId, projectId);
        return JsonMessage.success(I18nMessageUtil.get("i18n.quick_rollback_started.5e04"), buildId);
    }

    /**
     * 获取构建历史（校验工作空间）
     *
     * @param logId   构建历史ID
     * @param request 请求
     * @return log
     */
    private BuildHistoryLog getBuildHistoryLog(String logId, HttpServletRequest request) {
        String workspaceId = dbBuildHistoryLogService.getCheckUserWorkspace(request);
        BuildHistoryLog buildHistoryLog = dbBuildHistoryLogService.getByKey(logId, false, entity -> entity.set("workspaceId", workspaceId));
        Assert.notNull(buildHistoryLog, I18nMessageUtil.get("i18n.no_corresponding_build_record.b3b2"));
        return buildHistoryLog;
    }

    /**
     * 获取构建的日志
     *
     * @param id      id
     * @param buildId 构建编号
     * @param line    需要获取的行号
     * @return json
     */
    @RequestMapping(value = "/build/manage/get-now-log", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<JSONObject> getNowLog(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.no_data.1ac0") String id,
                                              @ValidatorItem(value = ValidatorRule.POSITIVE_INTEGER, msg = "i18n.no_build_id.a0b8") int buildId,
                                              @ValidatorItem(value = ValidatorRule.POSITIVE_INTEGER, msg = "i18n.line_number_error.c65d") int line,
                                              HttpServletRequest request) {
        BuildInfoModel item = buildInfoService.getByKey(id, request);
        Assert.notNull(item, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        Assert.state(buildId <= item.getBuildId(), I18nMessageUtil.get("i18n.no_build_record_found.76f4"));

        BuildHistoryLog buildHistoryLog = new BuildHistoryLog();
        buildHistoryLog.setBuildDataId(id);
        buildHistoryLog.setBuildNumberId(buildId);
        BuildHistoryLog queryByBean = dbBuildHistoryLogService.queryByBean(buildHistoryLog);
        Assert.notNull(queryByBean, I18nMessageUtil.get("i18n.no_build_history.39f7"));

        File file = BuildUtil.getLogFile(item.getId(), buildId);
        Assert.state(FileUtil.isFile(file), I18nMessageUtil.get("i18n.log_file_does_not_exist_or_error.a0e7"));

        if (!file.exists()) {
            if (buildId == item.getBuildId()) {
                return new JsonMessage<>(201, I18nMessageUtil.get("i18n.no_log_file.bacf"));
            }
            return new JsonMessage<>(300, I18nMessageUtil.get("i18n.log_file_does_not_exist.f6c6"));
        }
        JSONObject data = FileUtils.readLogFile(file, line);
        // 运行中
        Integer status = queryByBean.getStatus();
        data.put("run", buildExecuteService.checkStatus(item) != null);
        data.put("logId", queryByBean.getId());
        data.put("status", status);
        data.put("statusMsg", queryByBean.getStatusMsg());
        data.put("environment", queryByBean.toEnvironmentMapBuilder().clonePrivacyData());
        // 构建中
        //data.put("buildRun", status == BuildStatus.Ing.getCode());
        return JsonMessage.success("", data);
    }
}
