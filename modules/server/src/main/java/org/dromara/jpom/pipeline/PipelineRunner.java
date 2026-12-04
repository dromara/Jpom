/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.IoUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSON;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.JpomApplication;
import org.dromara.jpom.build.BuildExecutorPoolService;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.build.ExecutionRegistry;
import org.dromara.jpom.core.exec.ProcessKillResult;
import org.dromara.jpom.core.exec.ProcessTree;
import org.dromara.jpom.model.enums.BuildStatus;
import org.dromara.jpom.model.user.UserModel;
import cn.hutool.core.io.FileUtil;
import org.dromara.jpom.pipeline.engine.PipelineContext;
import org.dromara.jpom.pipeline.engine.PipelineArtifactResolver;
import org.dromara.jpom.pipeline.engine.PipelineArtifactStore;
import org.dromara.jpom.pipeline.engine.PipelineRunMode;
import org.dromara.jpom.pipeline.engine.PipelineDiffGuard;
import org.dromara.jpom.pipeline.engine.PipelineRunRetention;
import org.dromara.jpom.pipeline.engine.PipelineEngine;
import org.dromara.jpom.pipeline.engine.PipelineLog;
import org.dromara.jpom.pipeline.engine.PipelineRunLog;
import org.dromara.jpom.pipeline.engine.PipelineStageLogIndex;
import org.dromara.jpom.pipeline.model.PipelineOptions;
import org.dromara.jpom.pipeline.engine.PipelineRunResult;
import org.dromara.jpom.pipeline.engine.PipelineWorkspace;
import org.dromara.jpom.pipeline.engine.StageExecutorRegistry;
import org.dromara.jpom.pipeline.engine.StageResult;
import org.dromara.jpom.util.CommandUtil;
import org.dromara.jpom.pipeline.hook.PipelineEvent;
import org.dromara.jpom.pipeline.hook.PipelineEventRecord;
import org.dromara.jpom.pipeline.hook.PipelineHookContext;
import org.dromara.jpom.pipeline.hook.PipelineHookDef;
import org.dromara.jpom.pipeline.hook.PipelineHookDispatcher;
import org.dromara.jpom.pipeline.model.PipelineStageDef;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.pipeline.executor.BuildStageExecutor;
import org.dromara.jpom.pipeline.executor.PipelineCommandRunnerResolver;
import org.dromara.jpom.pipeline.executor.PipelineVariableResolver;
import org.dromara.jpom.pipeline.executor.NotifyStageExecutor;
import org.dromara.jpom.pipeline.executor.PipelineContainerBuildRunner;
import org.dromara.jpom.pipeline.executor.PipelineNodeBuildRunner;
import org.dromara.jpom.pipeline.executor.PipelineNotifier;
import org.dromara.jpom.pipeline.executor.DefaultPipelineCommandRunner;
import org.dromara.jpom.pipeline.executor.PipelineReleaseInvoker;
import org.dromara.jpom.pipeline.executor.ReleaseStageExecutor;
import org.dromara.jpom.pipeline.model.PipelineDefinition;
import org.dromara.jpom.pipeline.model.PipelineInfoModel;
import org.dromara.jpom.pipeline.model.PipelineSource;
import org.dromara.jpom.pipeline.model.PipelineStageType;
import org.dromara.jpom.pipeline.model.PipelineRunModel;
import org.dromara.jpom.pipeline.repo.PipelineSourceSync;
import org.dromara.jpom.service.share.RepositoryAccessService;
import org.dromara.jpom.pipeline.service.PipelineInfoService;
import org.dromara.jpom.pipeline.service.PipelineRunService;
import org.dromara.jpom.util.LogRecorder;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 流水线运行编排（Spring 层）
 * <p>
 * 只做「装配 + 状态 + 取消登记」，真正的执行规则在 {@link PipelineEngine} 与各 StageExecutor：
 * <ul>
 *     <li>源同步 → 引擎跑阶段 → 汇总状态 → 写运行记录；</li>
 *     <li>运行登记进 {@link ExecutionRegistry}（与老构建同一套取消语义：确认进程树退出才算取消）；</li>
 *     <li>每次运行独立工作区与日志文件，互不串。</li>
 * </ul>
 *
 * @author jpom
 * @since 2.11.16
 */
@Slf4j
@Service
public class PipelineRunner {

    private final PipelineInfoService pipelineInfoService;
    private final PipelineRunService pipelineRunService;
    private final PipelineSourceSync sourceSync;
    private final PipelineReleaseInvoker releaseInvoker;
    private final BuildExecutorPoolService executorPoolService;
    private final PipelineNotifier notifier;
    private final PipelineContainerBuildRunner containerBuildRunner;
    private final PipelineNodeBuildRunner nodeBuildRunner;
    private final PipelineHookDispatcher hookDispatcher;
    private final PipelineCommandRunnerResolver commandRunnerResolver;
    private final PipelineVariableResolver variableResolver;
    private final RepositoryAccessService repositoryAccessService;
    private final PipelineEngine engine = new PipelineEngine();

    /**
     * 正在运行的流水线（pipelineId）。
     * <p>
     * 取消登记（{@link ExecutionRegistry}）与流水线状态都以 pipelineId 为键：同一条流水线若允许并发运行，
     * 后一次登记会覆盖前一次的句柄（取消打到错误的运行），先结束的那次还会把后一次的句柄注销掉。
     * 因此这里以 pipelineId 做一次性占位，保证「同一条流水线同时只有一个运行」；
     * 不同流水线之间互不影响（各自独立工作区与日志）。
     * </p>
     */
    private final Set<String> activeRuns = ConcurrentHashMap.newKeySet();

    public PipelineRunner(PipelineInfoService pipelineInfoService,
                          PipelineRunService pipelineRunService,
                          PipelineSourceSync sourceSync,
                          PipelineReleaseInvoker releaseInvoker,
                          BuildExecutorPoolService executorPoolService,
                          PipelineNotifier notifier,
                          PipelineContainerBuildRunner containerBuildRunner,
                          PipelineNodeBuildRunner nodeBuildRunner,
                          PipelineHookDispatcher hookDispatcher,
                          PipelineCommandRunnerResolver commandRunnerResolver,
                          PipelineVariableResolver variableResolver,
                          RepositoryAccessService repositoryAccessService) {
        this.pipelineInfoService = pipelineInfoService;
        this.pipelineRunService = pipelineRunService;
        this.sourceSync = sourceSync;
        this.releaseInvoker = releaseInvoker;
        this.executorPoolService = executorPoolService;
        this.notifier = notifier;
        this.containerBuildRunner = containerBuildRunner;
        this.nodeBuildRunner = nodeBuildRunner;
        this.hookDispatcher = hookDispatcher;
        this.commandRunnerResolver = commandRunnerResolver;
        this.variableResolver = variableResolver;
        this.repositoryAccessService = repositoryAccessService;
    }

    /**
     * 校验流水线引用的仓库仍对运行所属工作空间可见
     *
     * @param definition  流水线定义
     * @param workspaceId 运行所属工作空间
     */
    private void assertSourcesVisible(PipelineDefinition definition, String workspaceId) {
        if (repositoryAccessService == null || definition == null || definition.getSources() == null) {
            return;
        }
        definition.getSources().forEach(source -> {
            if (source != null && StrUtil.isNotEmpty(source.getRepoId())) {
                repositoryAccessService.assertVisibleForBuild(source.getRepoId(), workspaceId);
            }
        });
    }

    /**
     * 启动一次运行（异步）
     *
     * @param pipelineId 流水线 ID
     * @param user       操作人
     * @param remark     备注
     * @return 运行记录 ID
     */
    public String start(String pipelineId, UserModel user, String remark) {
        return this.start(pipelineId, user, remark, 0);
    }

    /**
     * 启动一次运行（异步，可指定触发方式）
     *
     * @param pipelineId  流水线 ID
     * @param user        操作人
     * @param remark      备注
     * @param triggerType 触发方式：0 手动 / 2 系统（开放接口） / 3 重跑
     * @return 运行记录 ID
     */
    public String start(String pipelineId, UserModel user, String remark, int triggerType) {
        return this.start(pipelineId, user, remark, triggerType, null);
    }

    /**
     * 按上次产物重新发布（不拉源码、不执行构建阶段）
     * <p>
     * 与在线构建的「重新发布」同义：失败后只想重发时不必再构建一次。
     * 复用同一条执行链，用 {@code reReleaseFrom} 让后续阶段从源运行的产物目录取文件。
     * </p>
     *
     * @param sourceRunId 源运行记录 ID
     * @param user        操作人
     * @param remark      备注
     * @return 新运行记录 ID
     */
    public String startReRelease(String sourceRunId, UserModel user, String remark) {
        PipelineRunModel source = pipelineRunService.getByKey(sourceRunId, false);
        if (source == null) {
            throw new IllegalArgumentException(I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        }
        return this.start(source.getPipelineId(), user, remark, 3, source.getId());
    }

    /**
     * 启动一次运行（可指定触发方式与重新发布来源）
     *
     * @param pipelineId    流水线 ID
     * @param user          操作人
     * @param remark        备注
     * @param triggerType   触发方式
     * @param reReleaseFrom 重新发布的源运行 ID（为 null 表示完整运行）
     * @return 运行记录 ID
     */
    public String start(String pipelineId, UserModel user, String remark, int triggerType, String reReleaseFrom) {
        // 触发上下文收口：开放接口（token 触发）没有登录会话，而运行记录的写入要按工作空间校验用户，
        // 不绑定就会在 fillInsert 里抛「没有对应的用户」，把一次合法触发打成失败。
        // 这里统一按「触发用户，缺省系统身份」建立线程上下文；执行线程在 run() 里会再绑定一次。
        bindTriggerUser(user);
        PipelineInfoModel item = pipelineInfoService.getByKey(pipelineId);
        if (item == null) {
            throw new IllegalArgumentException("pipeline not found: " + pipelineId);
        }
        PipelineDefinition definition = item.definition();
        definition.check();
        // 先占位再动状态：并发两次点击「运行」时，第二次直接拒绝，避免两次运行互相覆盖取消句柄与状态
        if (!this.activeRuns.add(pipelineId)) {
            throw new IllegalArgumentException(I18nMessageUtil.get("i18n.pipeline_already_running.7b31"));
        }
        try {
            return this.startRun(item, definition, remark, triggerType, user, reReleaseFrom);
        } catch (RuntimeException e) {
            // 启动阶段失败（读配置、建日志、线程池拒绝等）必须归还占位，否则该流水线会一直被判「正在运行」
            this.activeRuns.remove(pipelineId);
            throw e;
        }
    }

    /**
     * 绑定触发用户上下文
     * <p>
     * 供「调用线程没有请求上下文」的场景使用（开放接口 token 触发、系统触发、后台线程）：
     * 没有用户时用系统身份 {@link UserModel#EMPTY}（等价于系统管理员），否则沿用触发用户，
     * 让运行记录与审计落在真实触发者名下。
     * </p>
     *
     * @param user 触发用户，可为 null
     */
    static void bindTriggerUser(UserModel user) {
        BaseServerController.resetInfo(user == null ? UserModel.EMPTY : user);
    }

    /**
     * 真正启动（已持有 {@link #activeRuns} 占位）
     */
    private String startRun(PipelineInfoModel item, PipelineDefinition definition, String remark, int triggerType,
                            UserModel user, String reReleaseFrom) {
        String pipelineId = item.getId();
        this.ensureExecutors();
        int runNumber = pipelineInfoService.nextRunNumber(pipelineId);
        PipelineWorkspace workspace = new PipelineWorkspace(new File(JpomApplication.getInstance().getDataPath()));
        File logFile = workspace.logFile(pipelineId, runNumber);
        LogRecorder logRecorder = LogRecorder.builder().file(logFile).build();

        PipelineRunModel run = new PipelineRunModel();
        run.setId(IdUtil.fastSimpleUUID());
        run.setWorkspaceId(item.getWorkspaceId());
        run.setPipelineId(pipelineId);
        run.setRunNumber(runNumber);
        run.setStatus(BuildStatus.Ing.getCode());
        run.setStatusMsg(StrUtil.emptyToDefault(remark, "运行中"));
        run.setSourcesSnapshot(JSON.toJSONString(definition.getSources()));
        run.setTriggerType(triggerType);
        run.setReReleaseFrom(reReleaseFrom);
        run.setStartTime(System.currentTimeMillis());
        run.setHasLog(true);
        pipelineRunService.insert(run);
        pipelineInfoService.updateRunStatus(pipelineId, BuildStatus.Ing.getCode(), run.getStatusMsg(), run.getId());

        AtomicReference<ExecutionRegistry.Handle> handleRef = new AtomicReference<>();
        AtomicReference<PipelineContext> contextRef = new AtomicReference<>();
        AtomicBoolean killConfirmed = new AtomicBoolean(false);
        // 杀不掉时把残留 pid 带进状态说明（与 BuildStatus#CancelRequested 的注释承诺一致）
        AtomicReference<String> residualPids = new AtomicReference<>(StrUtil.EMPTY);
        ExecutionRegistry.Handle handle = ExecutionRegistry.register(pipelineId, item.getName(), reason -> {
            ExecutionRegistry.Handle current = handleRef.get();
            Process process = current == null ? null : current.getProcess();
            log.info("pipeline[{}] cancel hook: handle={} process={} stage={}", pipelineId,
                current != null, process == null ? "null" : String.valueOf(ProcessTree.pidOf(process)),
                current == null ? "-" : current.getStage());
            if (process == null) {
                // 容器/节点构建没有本地进程：交给阶段注册的取消动作（删容器 / 下发节点取消并等回执）
                PipelineContext currentContext = contextRef.get();
                Function<String, Boolean> stageCancel = currentContext == null ? null : currentContext.getStageCancel();
                if (stageCancel != null) {
                    Boolean ok = stageCancel.apply(reason);
                    boolean confirmed = Boolean.TRUE.equals(ok);
                    // 这里必须同样登记「已确认」：否则运行线程仍按未确认落「异常关闭」（实测踩过）
                    killConfirmed.set(confirmed);
                    return confirmed;
                }
                killConfirmed.set(true);
                return true;
            }
            ProcessKillResult result = ProcessTree.kill(process);
            log.info("pipeline[{}] cancel hook kill result: {}", pipelineId, result);
            residualPids.set(result.getRemainingPids() == null ? "" : String.valueOf(result.getRemainingPids()));
            killConfirmed.set(result.isSuccess());
            return result.isSuccess();
        });
        handleRef.set(handle);
        handle.stage("source-sync");

        executorPoolService.execute(() -> this.run(item, definition, run, runNumber, workspace, logRecorder, handle,
            killConfirmed, residualPids, contextRef, user));
        return run.getId();
    }

    /**
     * 取消运行：先登记取消意图，再由执行侧按进程树结果落终态
     *
     * @param pipelineId 流水线 ID
     * @return {@link ExecutionRegistry.CancelOutcome}
     */
    public ExecutionRegistry.CancelOutcome cancel(String pipelineId) {
        // 先按状态机落「取消中」再下发取消动作：界面能区分「已受理」与「已取消」，
        // 顺序不能反（反了会出现「先写已取消、后台还在跑」）
        PipelineRunModel running = pipelineRunService.getRunningRun(pipelineId);
        if (running != null) {
            pipelineRunService.transit(running, BuildStatus.CancelRequested,
                I18nMessageUtil.get("i18n.pipeline_cancel_requested.3f01"));
            pipelineInfoService.updateRunStatus(pipelineId, BuildStatus.CancelRequested.getCode(),
                running.getStatusMsg(), running.getId());
        }
        return ExecutionRegistry.requestCancel(pipelineId, "manual cancel");
    }

    /**
     * 运行日志文件（日志读取、下载与写入共用同一处路径规则）
     *
     * @param pipelineId 流水线 ID
     * @param runNumber  运行编号
     * @return 日志文件（可能尚未创建）
     */
    public File logFile(String pipelineId, int runNumber) {
        PipelineWorkspace workspace = new PipelineWorkspace(new File(JpomApplication.getInstance().getDataPath()));
        return workspace.logFile(pipelineId, runNumber);
    }

    /**
     * 实际执行
     */
    private void run(PipelineInfoModel item, PipelineDefinition definition, PipelineRunModel run, int runNumber,
                     PipelineWorkspace workspace, LogRecorder logRecorder, ExecutionRegistry.Handle handle,
                     AtomicBoolean killConfirmed, AtomicReference<String> residualPids,
                     AtomicReference<PipelineContext> contextRef, UserModel user) {
        String pipelineId = item.getId();
        // 运行线程没有请求上下文：发布目标（文件中心等）与脚本执行记录都要按「用户/工作空间」写库，
        // 不设置会直接报「没有对应的用户」。系统触发用 UserModel.EMPTY（等价于系统管理员）。
        BaseServerController.resetInfo(user == null ? UserModel.EMPTY : user);
        // 运行日志 + 阶段索引：所有阶段输出都经同一个锁写入，阶段边界按字节记录
        PipelineRunLog pipelineLog = new PipelineRunLog(logRecorder, workspace.stageIndexFile(pipelineId, runNumber));
        PipelineContext context = new PipelineContext();
        contextRef.set(context);
        context.setPipelineId(pipelineId);
        context.setPipelineName(item.getName());
        context.setWorkspaceId(item.getWorkspaceId());
        context.setRunNumber(runNumber);
        context.setRunId(run.getId());
        context.setSources(definition.getSources());
        // cacheBuild=true 时整条流水线复用一个工作区目录（源由 git 插件增量 pull），否则每次运行独立目录
        boolean reuseWorkspace = item.options().reuseWorkspace();
        context.setWorkspaceDir(workspace.workspace(pipelineId, runNumber, reuseWorkspace));
        context.setLog(pipelineLog);
        context.setLogRecorder(logRecorder);
        // 工作空间环境变量 + 内置变量 + BUILD_* 兼容别名：四个阶段共用同一份（阶段配置仍最优先）
        this.variableResolver.inject(context, item, definition);
        context.setProcessObserver(process -> {
            if (process == null) {
                handle.detachProcess();
            } else {
                log.info("pipeline[{}] stage process attached: pid={}", pipelineId, ProcessTree.pidOf(process));
                handle.attachProcess(process);
            }
        });
        // 事件钩子：配置来自流水线定义（旧数据为空列表），事件记录最后落到 run.eventsJson
        List<PipelineHookDef> hooks = definition.getHooks() == null ? new ArrayList<>() : definition.getHooks();
        List<PipelineEventRecord> eventRecords = new ArrayList<>();
        BuildStatus finalStatus = BuildStatus.Error;
        String finalMsg = "failed";
        PipelineRunResult result = null;
        try {
            // 准备段无条件开启：即使启动前就取消，本次运行也要有可读的阶段区间与索引
            pipelineLog.beginSystem(PipelineStageLogIndex.SYSTEM_PREPARE, "运行准备");
            if (ExecutionRegistry.isCancelRequested(pipelineId)) {
                finalStatus = BuildStatus.Cancel;
                finalMsg = "cancelled before start";
                pipelineLog.endSystem(PipelineStageLogIndex.SYSTEM_PREPARE, StageResult.Status.CANCELLED.name(), finalMsg);
            } else {
                this.fireEvent(hooks, context, PipelineEvent.RUN_START, BuildStatus.Ing.getCode(),
                    run.getStatusMsg(), run.getTriggerType(), null, null, context.getProcessObserver(), eventRecords);
                // 运行模式：重新发布不拉源码、不跑构建阶段，产物来自源运行
                PipelineRunMode mode = PipelineRunMode.of(run.getTriggerType(), run.getReReleaseFrom());
                PipelineRunModel sourceRun = null;
                if (!mode.syncSources()) {
                    sourceRun = pipelineRunService.getByKey(run.getReReleaseFrom(), false);
                    if (sourceRun == null) {
                        throw new IllegalStateException(I18nMessageUtil.get("i18n.pipeline_release_source_missing.7b03"));
                    }
                    int prefilled = this.prefillArtifacts(context, sourceRun, logRecorder);
                    if (prefilled == 0) {
                        throw new IllegalStateException(I18nMessageUtil.get("i18n.pipeline_release_source_no_artifact.7b01"));
                    }
                }
                handle.stage("source-sync");
                // 源仓库必须仍对运行所属工作空间可见（共享撤销后不允许继续拉代码）
                this.assertSourcesVisible(definition, item.getWorkspaceId());
                Map<String, String> commits = mode.syncSources() ? sourceSync.sync(workspace, pipelineId, definition.getSources(),
                    workspace.mountDirs(pipelineId, runNumber, definition.getSources(), reuseWorkspace),
                    new PipelineSourceSync.LogSink() {
                        @Override
                        public void info(String message) {
                            logRecorder.system(message);
                        }

                        @Override
                        public PrintWriter writer() {
                            return logRecorder.getPrintWriter();
                        }
                    }) : new LinkedHashMap<>();
                for (PipelineSource source : definition.getSources()) {
                    String commit = commits.get(source.getId());
                    String prefix = "PIPELINE_SOURCE_" + source.getId().toUpperCase();
                    context.putVariable(prefix + "_COMMIT", StrUtil.nullToEmpty(commit));
                    context.putVariable(prefix + "_DIR",
                        workspace.mountDir(pipelineId, runNumber, source, reuseWorkspace).getAbsolutePath());
                }
                // 记录本次实际提交：既作为差异构建的基线，也让运行记录可追溯到具体版本
                run.setCommitsJson(JSON.toJSONString(commits));
                boolean skipBuild = mode.syncSources() && this.skipByDiff(item, commits, run, workspace, pipelineId, runNumber,
                    definition, logRecorder);
                pipelineLog.endSystem(PipelineStageLogIndex.SYSTEM_PREPARE, StageResult.Status.SUCCESS.name(),
                    skipBuild ? PipelineVariableResolver.message("i18n.pipeline_build_skipped_no_change.7a31", "代码无变更，跳过本次构建") : null);
                if (skipBuild) {
                    finalStatus = BuildStatus.Success;
                    finalMsg = PipelineVariableResolver.message("i18n.pipeline_build_skipped_no_change.7a31",
                        "代码无变更，跳过本次构建");
                } else
                result = engine.run(mode.runBuildStages() ? definition : withoutExecStages(definition), context,
                    () -> ExecutionRegistry.isCancelRequested(pipelineId),
                    new PipelineEngine.StageListener() {
                        @Override
                        public void onStageStart(PipelineStageDef stage) {
                            pipelineLog.stageStart(stage);
                            PipelineRunner.this.fireStageEvent(hooks, context, PipelineEvent.STAGE_START, run, stage, null, eventRecords);
                        }

                        @Override
                        public void onStageEnd(PipelineStageDef stage, StageResult stageResult) {
                            pipelineLog.stageEnd(stage, stageResult);
                            PipelineEvent event = toStageEvent(stageResult);
                            PipelineRunner.this.fireStageEvent(hooks, context, event, run, stage, stageResult, eventRecords);
                        }
                    });
                // 取消优先判定：被杀的阶段会返回「命令退出码 143」，不能因此把本次运行记成失败
                boolean cancelRequested = ExecutionRegistry.isCancelRequested(pipelineId);
                if (cancelRequested) {
                    // 取消动作在 HTTP 线程里做（可能阻塞几秒），运行线程往往先返回；
                    // 这里等一小会儿取取消结果，避免把「已确认取消」误记成异常关闭。
                    long deadline = System.currentTimeMillis() + 10_000L;
                    while (!killConfirmed.get() && System.currentTimeMillis() < deadline) {
                        Thread.sleep(200L);
                    }
                }
                if (cancelRequested && killConfirmed.get()) {
                    finalStatus = BuildStatus.Cancel;
                    finalMsg = "cancelled（进程树已确认退出）";
                } else if (cancelRequested) {
                    // 取消意图已登记但没确认杀干净：如实记异常关闭，不假装取消成功，并把残留 pid 写进状态说明
                    finalStatus = BuildStatus.AbnormalShutdown;
                    String pids = StrUtil.nullToEmpty(residualPids.get());
                    finalMsg = StrUtil.format(I18nMessageUtil.get("i18n.pipeline_cancel_not_confirmed.8d03"),
                        StrUtil.isEmpty(pids) ? I18nMessageUtil.get("i18n.pipeline_cancel_unknown_pid.8d04") : pids);
                } else if (result == null) {
                    // 差异构建跳过：终态已在上方写入，不覆盖
                } else if (result.cancelledCount() > 0) {
                    finalStatus = BuildStatus.Cancel;
                    finalMsg = "cancelled";
                } else if (result.isSuccess()) {
                    finalStatus = BuildStatus.Success;
                    finalMsg = "success";
                } else {
                    finalStatus = BuildStatus.Error;
                    finalMsg = result.firstFailure() == null ? "failed" : result.firstFailure().getStageName() + ": " + result.firstFailure().getMessage();
                }
            }
        } catch (Exception e) {
            log.error("流水线运行异常：{}", pipelineId, e);
            // 收尾段从异常行开始：末尾日志不能落在所有阶段区间之外
            pipelineLog.beginSystem("__finish", "运行收尾");
            logRecorder.systemError("运行异常：" + e.getMessage());
            finalStatus = BuildStatus.Error;
            finalMsg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        } finally {
            // 收尾段：终态事件与结束行都写在这一段里，保证整文件被阶段区间铺满（幂等：异常路径可能已开启）
            pipelineLog.beginSystem("__finish", "运行收尾");
            // 终态事件在关闭日志之前触发（否则结果写不进运行日志）：取消后不再登记进程，
            // 避免用户「停止」把收尾通知脚本一起杀掉
            PipelineEvent terminalEvent = finalStatus == BuildStatus.Success ? PipelineEvent.RUN_SUCCESS
                : finalStatus == BuildStatus.Cancel ? PipelineEvent.RUN_CANCELLED : PipelineEvent.RUN_FAILED;
            this.fireEvent(hooks, context, terminalEvent, finalStatus.getCode(),
                finalMsg, run.getTriggerType(), null, null, process -> {
                }, eventRecords);
            this.fireEvent(hooks, context, PipelineEvent.RUN_FINISHED, finalStatus.getCode(),
                finalMsg, run.getTriggerType(), null, null, process -> {
                }, eventRecords);
            handle.stop();
            ExecutionRegistry.unregister(pipelineId);
            this.activeRuns.remove(pipelineId);
            if (result != null) {
                run.setStagesResult(JSON.toJSONString(result.getStages()));
            }
            run.setEndTime(System.currentTimeMillis());
            // 流水线可能在运行期间被删除（历史数据/并发操作）：删除后不再补写索引与日志，避免孤儿文件
            boolean pipelineAlive = pipelineInfoService.getByKey(pipelineId) != null;
            if (pipelineAlive) {
                // 保留策略与产物开关：只在本流水线自身历史内裁剪，且由「本次运行结束」这一用户动作触发。
                // 必须在收尾段结束之前执行：它的清理说明也要落在某个阶段区间里，不能写在所有区间之外。
                this.applyRetention(item, run, logRecorder);
                pipelineLog.endSystem("__finish",
                    finalStatus == BuildStatus.Success ? "SUCCESS" : finalStatus == BuildStatus.Cancel ? "CANCELLED" : "FAILED",
                    finalMsg);
                // 先收尾日志与索引（未结束的段记中断），再取文件大小：两者必须一致
                pipelineLog.finish();
            } else {
                pipelineLog.discard();
                log.info("pipeline[{}] deleted during run, skip log/index finalize", pipelineId);
            }
            run.setLogFileSize(logRecorder.size());
            if (pipelineAlive) {
                pipelineRunService.finish(run, finalStatus, finalMsg, run.getStagesResult(),
                    eventRecords.isEmpty() ? null : JSON.toJSONString(eventRecords));
                pipelineInfoService.updateRunStatus(pipelineId, finalStatus.getCode(), run.getStatusMsg(), run.getId());
            }
            if (reuseWorkspace) {
                // 复用目录不能按运行删除：下一轮还要接着用（保留策略只裁产物与记录）
                log.info("pipeline[{}] reuse workspace enabled, keep shared dir", pipelineId);
            }
            IoUtil.close(logRecorder);
            BaseServerController.removeAll();
        }
    }

    /**
     * 预填源运行的可用产物（重新发布）
     *
     * @param context   运行上下文
     * @param sourceRun 源运行
     * @param log       日志
     * @return 预填的阶段数
     */
    private int prefillArtifacts(PipelineContext context, PipelineRunModel sourceRun, LogRecorder log) {
        Map<String, File> artifacts = PipelineArtifactResolver.resolve(PipelineArtifactStore.create(),
            sourceRun.getPipelineId(), sourceRun.getRunNumber(), sourceRun.getStagesResult());
        for (Map.Entry<String, File> entry : artifacts.entrySet()) {
            context.putArtifact(entry.getKey(), FileUtil.getAbsolutePath(entry.getValue()));
            context.putVariable("PIPELINE_STAGE_" + entry.getKey().toUpperCase() + "_ARTIFACT",
                FileUtil.getAbsolutePath(entry.getValue()));
        }
        log.system(PipelineVariableResolver.message("i18n.pipeline_release_reuse_artifact.7b04",
            "重新发布：复用源运行 #{} 的 {} 个阶段产物", sourceRun.getRunNumber(), artifacts.size()));
        return artifacts.size();
    }

    /**
     * 去掉构建阶段的定义（重新发布用：构建阶段不参与，其余阶段照常）
     *
     * @param definition 原定义
     * @return 过滤后的定义
     */
    private PipelineDefinition withoutExecStages(PipelineDefinition definition) {
        PipelineDefinition copy = new PipelineDefinition();
        copy.setSources(definition.getSources());
        copy.setHooks(definition.getHooks());
        List<PipelineStageDef> stages = new ArrayList<>();
        for (PipelineStageDef stage : definition.getStages()) {
            // 重新发布不重建：构建与命令阶段都跳过，只保留发布/通知
            if (stage != null && stage.getType() != PipelineStageType.BUILD
                && stage.getType() != PipelineStageType.COMMAND) {
                stages.add(stage);
            }
        }
        copy.setStages(stages);
        return copy;
    }

    /**
     * 应用产物开关与保留策略
     * <p>
     * 约束（数据安全）：只处理本流水线的运行记录；运行中的记录由计划器排除；
     * 默认（选项全空）什么都不做；每一步都往运行日志里写明清理了什么，便于用户事后核对。
     * </p>
     *
     * @param item 流水线配置
     * @param run  本次运行
     * @param log  日志
     */
    private void applyRetention(PipelineInfoModel item, PipelineRunModel run, LogRecorder log) {
        PipelineOptions options = item.options();
        try {
            if (!options.keepArtifact()) {
                PipelineArtifactStore.create().deleteRun(item.getId(), run.getRunNumber());
                log.system(PipelineVariableResolver.message("i18n.pipeline_artifact_dropped.7a61",
                    "已按配置删除本次运行产物（保留日志与记录）"));
            }
            if (!options.hasRetention()) {
                return;
            }
            List<PipelineRunModel> runs = pipelineRunService.listByPipeline(item.getId());
            PipelineRunRetention.Plan plan = PipelineRunRetention.plan(runs, options, System.currentTimeMillis());
            if (plan.isEmpty()) {
                return;
            }
            int trimmed = 0;
            for (String runId : plan.trimArtifactRunIds()) {
                PipelineRunModel target = pipelineRunService.getByKey(runId);
                if (target != null && PipelineArtifactStore.create()
                    .deleteRun(target.getPipelineId(), target.getRunNumber())) {
                    trimmed++;
                }
            }
            int deleted = 0;
            for (String runId : plan.deleteRunIds()) {
                PipelineRunModel target = pipelineRunService.getByKey(runId);
                if (target == null) {
                    continue;
                }
                pipelineRunService.deleteRunData(target);
                pipelineRunService.delByKey(runId);
                deleted++;
            }
            log.system(PipelineVariableResolver.message("i18n.pipeline_retention_applied.7a62",
                "保留策略已生效：整条删除 {} 条运行、裁剪 {} 条运行的产物", deleted, trimmed));
        } catch (Exception e) {
            // 清理失败不能影响运行结论（记录已落库），但要留痕
            log.system(PipelineVariableResolver.message("i18n.pipeline_retention_failed.7a63",
                "保留策略清理失败：{}", e.getMessage()));
        }
    }

    /**
     * 差异构建判定（未开启时恒返回 false，行为与升级前一致）
     *
     * @param item       流水线配置
     * @param commits    本次各源提交
     * @param run        运行记录
     * @param workspace  工作区
     * @param pipelineId 流水线 id
     * @param runNumber  运行号
     * @param definition 定义
     * @param logRecorder 日志
     * @return true 表示本次跳过构建
     */
    private boolean skipByDiff(PipelineInfoModel item, Map<String, String> commits, PipelineRunModel run,
                               PipelineWorkspace workspace, String pipelineId, int runNumber,
                               PipelineDefinition definition, LogRecorder logRecorder) {
        PipelineOptions options = item.options();
        if (!options.diffEnabled()) {
            return false;
        }
        String previous = pipelineRunService.lastSuccessCommits(pipelineId, run.getId());
        PipelineDiffGuard.Decision decision = PipelineDiffGuard.decide(options, commits, previous,
            change -> this.changedFiles(workspace, pipelineId, runNumber, definition, change));
        if (decision.skip()) {
            logRecorder.system(PipelineVariableResolver.message("i18n.pipeline_build_skipped_reason.7a32",
                "差异构建：跳过本次构建（原因 {}）", decision.message()));
        }
        return decision.skip();
    }

    /**
     * 取某源两个提交之间的变更文件（相对仓库根、以 / 开头）；取不到返回 null（调用方按「有变更」处理）
     */
    private List<String> changedFiles(PipelineWorkspace workspace, String pipelineId, int runNumber,
                                      PipelineDefinition definition, PipelineDiffGuard.ChangeQuery change) {
        PipelineSource source = null;
        if (definition.getSources() != null) {
            for (PipelineSource item : definition.getSources()) {
                if (item != null && StrUtil.equals(item.getId(), change.sourceId())) {
                    source = item;
                    break;
                }
            }
        }
        if (source == null) {
            return null;
        }
        File dir = workspace.mountDir(pipelineId, runNumber, source);
        List<String> lines = new ArrayList<>();
        try {
            int code = CommandUtil.exec(dir, null, line -> {
                String text = StrUtil.trim(line);
                if (StrUtil.isNotEmpty(text)) {
                    lines.add(FileUtil.normalize(StrUtil.SLASH + text));
                }
            }, "git", "-c", "core.quotepath=false", "diff", "--no-renames", "--name-only",
                change.before(), change.after());
            return code == 0 ? lines : null;
        } catch (Exception e) {
            log.debug("pipeline diff changed files failed: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 阶段结果 → 阶段事件
     *
     * @param stageResult 阶段结果
     * @return 事件（未知状态按失败处理，绝不静默）
     */
    private static PipelineEvent toStageEvent(StageResult stageResult) {
        if (stageResult == null || stageResult.getStatus() == null) {
            return PipelineEvent.STAGE_FAILED;
        }
        switch (stageResult.getStatus()) {
            case SUCCESS:
                return PipelineEvent.STAGE_SUCCESS;
            case SKIPPED:
                return PipelineEvent.STAGE_SKIPPED;
            case CANCELLED:
                return PipelineEvent.STAGE_CANCELLED;
            default:
                return PipelineEvent.STAGE_FAILED;
        }
    }

    /**
     * 触发阶段事件（阶段信息一并带进载荷，脚本/webhook 能区分是哪个阶段）
     */
    private void fireStageEvent(List<PipelineHookDef> hooks, PipelineContext context, PipelineEvent event,
                                PipelineRunModel run, PipelineStageDef stage, StageResult stageResult,
                                List<PipelineEventRecord> eventRecords) {
        String stageStatus = stageResult == null ? null : String.valueOf(stageResult.getStatus());
        this.fireEvent(hooks, context, event,
            run == null ? null : run.getStatus(), run == null ? null : run.getStatusMsg(),
            run == null ? null : run.getTriggerType(), stage, stageStatus, context.getProcessObserver(), eventRecords);
    }

    /**
     * 触发事件并把记录收集到运行记录
     * <p>
     * 事件是旁路能力：任何异常只记日志，不改运行状态、不打断阶段。
     * </p>
     */
    private void fireEvent(List<PipelineHookDef> hooks, PipelineContext context, PipelineEvent event,
                           Integer status, String statusMsg, Integer triggerType,
                           PipelineStageDef stage, String stageStatus, Consumer<Process> processSink,
                           List<PipelineEventRecord> eventRecords) {
        try {
            PipelineHookContext hookContext = new PipelineHookContext();
            hookContext.setEvent(event);
            hookContext.setPipelineContext(context);
            hookContext.setStageId(stage == null ? null : stage.getId());
            hookContext.setStageName(stage == null ? null : stage.getName());
            hookContext.setStageStatus(stageStatus);
            hookContext.setStatus(status);
            hookContext.setStatusMsg(statusMsg);
            hookContext.setTriggerType(triggerType);
            hookContext.setProcessSink(processSink == null ? process -> {
            } : processSink);
            PipelineEventRecord record = this.hookDispatcher.fire(hooks, hookContext);
            if (record != null) {
                synchronized (eventRecords) {
                    eventRecords.add(record);
                }
            }
        } catch (Exception e) {
            log.warn("pipeline hook dispatch error, pipeline:{} event:{}", context.getPipelineId(), event, e);
            context.getLog().error("事件 " + (event == null ? "unknown" : event.getCode()) + " 调度异常：" + e.getMessage());
        }
    }

    /**
     * 注册阶段执行器（首次运行时装配，避免依赖 Spring 初始化顺序）
     */
    private void ensureExecutors() {
        if (StageExecutorRegistry.get(PipelineStageType.BUILD) != null) {
            return;
        }
        PipelineWorkspace workspace = new PipelineWorkspace(new File(JpomApplication.getInstance().getDataPath()));
        // 构建与命令共用一个执行器实例：两者配置面只差产物，产物由 outputs 是否为空决定
        BuildStageExecutor execExecutor = new BuildStageExecutor(commandRunnerResolver::resolve, workspace,
            containerBuildRunner, nodeBuildRunner, variableResolver);
        StageExecutorRegistry.register(PipelineStageType.BUILD, execExecutor);
        StageExecutorRegistry.register(PipelineStageType.COMMAND, execExecutor);
        StageExecutorRegistry.register(new ReleaseStageExecutor(releaseInvoker));
        StageExecutorRegistry.register(new NotifyStageExecutor(notifier));
    }
}