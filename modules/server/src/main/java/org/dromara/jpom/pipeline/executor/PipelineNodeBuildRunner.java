/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.executor;

import org.dromara.jpom.pipeline.engine.PipelineLog;
import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.build.BuildExtraModule;
import org.dromara.jpom.build.BuildRunner;
import org.dromara.jpom.build.BuildRunnerOwner;
import org.dromara.jpom.build.BuildUtil;
import org.dromara.jpom.build.RemoteBuildRunner;
import org.dromara.jpom.build.TaskData;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.model.EnvironmentMapBuilder;
import org.dromara.jpom.model.data.BuildInfoModel;
import org.dromara.jpom.model.data.RepositoryModel;
import org.dromara.jpom.pipeline.engine.PipelineContext;
import org.dromara.jpom.service.dblog.RepositoryService;
import org.dromara.jpom.service.share.RepositoryAccessService;
import org.dromara.jpom.util.LogRecorder;
import org.springframework.stereotype.Service;

import java.io.File;
import java.util.Map;

/**
 * 流水线「节点构建」执行器：把构建下发给节点执行
 * <p>
 * 不在流水线里重写节点协议：抽了 {@link BuildRunnerOwner} 之后，直接复用在线构建的
 * {@link RemoteBuildRunner}（拉代码 → 执行脚本 → 收集产物 → 下载回服务端），
 * 只是把「构建 id」换成流水线 id、「构建编号」换成运行号，产物落在同一套目录约定下。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
@Service
public class PipelineNodeBuildRunner {

    private final RepositoryService repositoryService;
    private final RepositoryAccessService repositoryAccessService;

    public PipelineNodeBuildRunner(RepositoryService repositoryService, RepositoryAccessService repositoryAccessService) {
        this.repositoryService = repositoryService;
        this.repositoryAccessService = repositoryAccessService;
    }

    /**
     * 在节点上执行一次构建
     *
     * @param context      运行上下文
     * @param stageId      阶段 id（参与 jobId，便于排查）
     * @param nodeId       构建节点 id
     * @param repositoryId 仓库 id
     * @param ref          引用（branch:名称 / tag:名称）
     * @param script       脚本
     * @param resultDirFile 产物目录（Ant 规则，空＝整个工作区）
     * @param stageEnv     阶段配置的构建环境变量（与在线构建「构建环境变量」同义）
     * @param log          日志出口
     * @return 错误信息；null 表示成功
     */
    public String run(PipelineContext context, String stageId, String nodeId, String repositoryId, String ref,
                      String script, String resultDirFile, Map<String, String> stageEnv, PipelineLog log) throws Exception {
        // 共享撤销后不允许继续用别人的仓库凭据构建
        repositoryAccessService.assertVisibleForBuild(repositoryId, context.getWorkspaceId());
        RepositoryModel repositoryModel = repositoryService.getByKey(repositoryId, false);
        if (repositoryModel == null) {
            return I18nMessageUtil.get("i18n.pipeline_node_build_repo_deleted.8e32") + repositoryId;
        }
        BuildInfoModel buildInfoModel = new BuildInfoModel();
        // 构建 id 加阶段后缀：节点产物落在 build/<pipelineId>-<stageId>/ 下，多个节点构建阶段不会互相覆盖
        buildInfoModel.setId(buildModelId(context.getPipelineId(), stageId));
        buildInfoModel.setName(context.getPipelineName());
        buildInfoModel.setWorkspaceId(context.getWorkspaceId());
        buildInfoModel.setBuildId(context.getRunNumber());
        buildInfoModel.setBuildNodeId(nodeId);
        buildInfoModel.setBuildMode(2);
        String packageDir = StrUtil.emptyToDefault(resultDirFile, StrUtil.SLASH);
        buildInfoModel.setResultDirFile(packageDir);
        String trimmed = StrUtil.trimToEmpty(ref);
        if (StrUtil.startWith(trimmed, "tag:")) {
            buildInfoModel.setBranchTagName(StrUtil.removePrefix(trimmed, "tag:"));
            buildInfoModel.setBranchName(StrUtil.EMPTY);
        } else {
            buildInfoModel.setBranchName(StrUtil.removePrefix(trimmed, "branch:"));
        }
        BuildExtraModule extra = new BuildExtraModule();
        extra.setId(context.getPipelineId());
        extra.setName(context.getPipelineName());
        extra.setWorkspaceId(context.getWorkspaceId());
        extra.setResultDirFile(packageDir);
        EnvironmentMapBuilder environmentMapBuilder = new EnvironmentMapBuilder(10);
        environmentMapBuilder.putStr(context.getVariables());
        if (stageEnv != null) {
            environmentMapBuilder.putStr(stageEnv);
        }
        TaskData taskData = TaskData.builder()
            .buildInfoModel(buildInfoModel)
            .repositoryModel(repositoryModel)
            .environmentMapBuilder(environmentMapBuilder)
            .build();
        String jobId = context.getPipelineId() + "-" + context.getRunNumber() + "-" + stageId;
        // 节点侧输出（RemoteBuildRunner 写的）直接进运行日志；没有运行日志时回落到空记录器
        LogRecorder logRecorder = context.getLogRecorder() == null ? BuildUtil.emptyLogRecorder() : context.getLogRecorder();
        log.info("节点构建开始：阶段 " + stageId + "，节点 " + nodeId + "，仓库 " + repositoryId);
        final String[] stageError = {null};
        BuildRunnerOwner owner = new BuildRunnerOwner() {
            @Override
            public String preparedScript() {
                return script;
            }

            @Override
            public void updateResultDirToRoot() {
                // 流水线产物目录由阶段自己管理，不需要改写构建历史
            }
        };
        BuildRunner runner = this.createRunner(owner, taskData, extra, logRecorder, jobId, nodeId);
        // 节点构建没有本地进程：把「取消」注册给运行上下文，取消时下发到节点并等回执
        context.setStageCancel(reason -> runner.cancel(reason));
        // 与在线构建同一口径（BuildRunner#close 约定由编排层调用）：
        // 派发配额与事件流连接必须在任何路径归还，否则一次流水线节点构建就把机器配额永久占住，
        // 该机器后续构建（在线构建与流水线）会一直排队到超时。
        try {
            stageError[0] = runAndClose(runner);
        } finally {
            // 阶段抛异常时也必须摘掉取消回调：否则运行结束后还可能向已关闭的执行器下发取消，
            // 与「执行 + 通知」阶段的收尾口径一致（PipelineContainerBuildRunner 同样在 finally 里清）。
            context.setStageCancel(null);
        }
        // 只补阶段自己的开始/结束行；节点侧逐行输出已由 RemoteBuildRunner 写进同一个记录器，不重复转发
        log.info("节点构建结束：阶段 " + stageId + "，节点 " + nodeId + "，仓库 " + repositoryId
            + "，" + (stageError[0] == null ? "成功" : stageError[0]));
        return stageError[0];
    }

    /**
     * 创建节点构建执行器（唯一装配点）
     * <p>
     * 单独抽出来有两个用途：新增执行器实现只改这里；单测可覆盖它注入假执行器，从而直接验证
     * {@link #run} 的收尾契约（任何路径都 close），而不是只验证被调用的静态方法。
     * </p>
     *
     * @param owner         构建编排对象（提供脚本与产物目录回调）
     * @param taskData      本次构建数据
     * @param extra         构建扩展配置
     * @param logRecorder   日志出口
     * @param jobId         节点侧 jobId
     * @param nodeId        构建节点 id
     * @return 执行器
     */
    BuildRunner createRunner(BuildRunnerOwner owner, TaskData taskData, BuildExtraModule extra,
                             LogRecorder logRecorder, String jobId, String nodeId) {
        return new RemoteBuildRunner(owner, taskData, extra, logRecorder, jobId, nodeId);
    }

    /**
     * 执行节点构建并在**任何路径**归还执行器占用的资源（派发配额、事件流连接）
     * <p>
     * {@link BuildRunner#close()} 按约定由编排层调用（在线构建侧是 {@code BuildExecuteManage#finishRun} 的 finally）。
     * 这里是流水线节点构建的唯一收尾点：正常结束、阶段返回错误、阶段抛异常三条路径都必须归还，否则一次构建就把
     * 机器配额永久占住，该机器后续构建会一直排队到超时。
     * </p>
     *
     * @param runner 节点构建执行器
     * @return 第一个非空错误；全成功返回 null
     */
    static String runAndClose(BuildRunner runner) {
        try {
            return runStages(runner);
        } finally {
            runner.close();
        }
    }

    /**
     * 依次执行节点构建的四个阶段（准备 / 拉源码 / 执行 / 收产物），返回第一个错误
     *
     * @param runner 节点构建执行器
     * @return 第一个非空错误；全成功返回 null
     */
    static String runStages(BuildRunner runner) {
        String error = runner.startReady();
        if (error == null) {
            error = runner.pull();
        }
        if (error == null) {
            error = runner.executeCommand();
        }
        if (error == null) {
            error = runner.packageFile();
        }
        return error;
    }

    /**
     * 节点构建产物目录（产物会下载到这个目录下）
     * <p>
     * 目录按阶段隔离：合成构建 id 与 {@link #run} 里的一致，多个节点构建阶段各自一份。
     * </p>
     *
     * @param pipelineId 流水线
     * @param runNumber  运行号
     * @param stageId    阶段
     * @return 目录（构建号为 0 时无产物目录，返回 null）
     */
    public File artifactRoot(String pipelineId, int runNumber, String stageId) {
        return BuildUtil.getHistoryPackageFile(buildModelId(pipelineId, stageId), runNumber, StrUtil.SLASH);
    }

    /**
     * 合成构建 id：流水线 + 阶段后缀（阶段 id 只保留 {@code [A-Za-z0-9_-]}，其余换 {@code _}）
     *
     * @param pipelineId 流水线
     * @param stageId    阶段
     * @return 构建 id
     */
    private static String buildModelId(String pipelineId, String stageId) {
        return StrUtil.nullToEmpty(pipelineId) + "-" + safeStageId(stageId);
    }

    /**
     * 阶段 id 安全化（id 会进构建产物路径）
     */
    private static String safeStageId(String stageId) {
        String text = StrUtil.nullToEmpty(stageId);
        StringBuilder builder = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean safe = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                || c == '_' || c == '-';
            builder.append(safe ? c : '_');
        }
        return builder.toString();
    }

    /**
     * 环境变量（保留入口，避免调用方直接拼 map）
     *
     * @param variables 变量
     * @return map
     */
    public Map<String, String> environment(Map<String, String> variables) {
        return variables;
    }
}