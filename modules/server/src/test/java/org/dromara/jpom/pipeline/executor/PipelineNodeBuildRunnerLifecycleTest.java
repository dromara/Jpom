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

import org.dromara.jpom.build.BuildExtraModule;
import org.dromara.jpom.build.BuildRunner;
import org.dromara.jpom.build.BuildRunnerOwner;
import org.dromara.jpom.build.TaskData;
import org.dromara.jpom.model.data.RepositoryModel;
import org.dromara.jpom.pipeline.engine.PipelineContext;
import org.dromara.jpom.pipeline.engine.PipelineLog;
import org.dromara.jpom.service.dblog.RepositoryService;
import org.dromara.jpom.service.share.RepositoryAccessService;
import org.dromara.jpom.util.LogRecorder;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 节点构建生命周期契约：派发配额与事件流连接必须在任何路径归还
 * <p>
 * 背景：节点构建的 {@link RemoteBuildRunner} 在准备阶段占一个服务端派发配额并开一条日志事件流，
 * {@link BuildRunner#close()} 约定由编排层调用。流水线节点构建此前漏了这一步，一次构建就把配额永久占住，
 * 同一机器后续构建（在线构建与流水线）会一直排队到 30 分钟超时。本用例锁住「正常 / 阶段失败 / 阶段抛异常
 * 三种路径都必须 close」。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public class PipelineNodeBuildRunnerLifecycleTest {

    private static final class RecordingRunner implements BuildRunner {
        private final List<String> calls = new ArrayList<>();
        private final String errorStage;
        private final RuntimeException boom;

        RecordingRunner(String errorStage) {
            this(errorStage, null);
        }

        RecordingRunner(String errorStage, RuntimeException boom) {
            this.errorStage = errorStage;
            this.boom = boom;
        }

        @Override
        public String startReady() {
            return this.stage("startReady");
        }

        @Override
        public String pull() {
            return this.stage("pull");
        }

        @Override
        public String executeCommand() {
            return this.stage("executeCommand");
        }

        @Override
        public String packageFile() {
            return this.stage("packageFile");
        }

        @Override
        public void close() {
            this.calls.add("close");
        }

        @Override
        public boolean cancel(String reason) {
            return true;
        }

        private String stage(String name) {
            this.calls.add(name);
            if (this.boom != null && name.equals(this.errorStage)) {
                throw this.boom;
            }
            return name.equals(this.errorStage) ? name + "-failed" : null;
        }
    }

    @Test
    public void allStagesRunThenClose() {
        RecordingRunner runner = new RecordingRunner(null);
        Assertions.assertNull(PipelineNodeBuildRunner.runAndClose(runner));
        Assertions.assertEquals(Arrays.asList("startReady", "pull", "executeCommand", "packageFile", "close"),
            runner.calls);
    }

    @Test
    public void firstErrorStopsLaterStagesButStillCloses() {
        RecordingRunner runner = new RecordingRunner("pull");
        Assertions.assertEquals("pull-failed", PipelineNodeBuildRunner.runAndClose(runner));
        Assertions.assertEquals(Arrays.asList("startReady", "pull", "close"), runner.calls);
    }

    @Test
    public void exceptionInStageStillCloses() {
        RecordingRunner runner = new RecordingRunner("executeCommand", new IllegalStateException("boom"));
        Assertions.assertThrows(IllegalStateException.class, () -> PipelineNodeBuildRunner.runAndClose(runner));
        Assertions.assertEquals(Arrays.asList("startReady", "pull", "executeCommand", "close"), runner.calls);
    }

    /**
     * run() 级别的契约：只换执行器，不真的连节点。验证「收尾一定 close、取消回调被清空、返回错误原样上抛」。
     */
    @Test
    public void runClosesRunnerAndClearsCancelHook() throws Exception {
        RepositoryService repositoryService = Mockito.mock(RepositoryService.class);
        RepositoryAccessService repositoryAccessService = Mockito.mock(RepositoryAccessService.class);
        RepositoryModel repositoryModel = new RepositoryModel();
        repositoryModel.setId("repo1");
        Mockito.when(repositoryService.getByKey("repo1", false)).thenReturn(repositoryModel);

        RecordingRunner fake = new RecordingRunner("pull");
        PipelineNodeBuildRunner nodeBuildRunner = new PipelineNodeBuildRunner(repositoryService, repositoryAccessService) {
            @Override
            BuildRunner createRunner(BuildRunnerOwner owner, TaskData taskData, BuildExtraModule extra,
                                     LogRecorder logRecorder, String jobId, String nodeId) {
                return fake;
            }
        };
        PipelineContext context = new PipelineContext();
        context.setPipelineId("p1");
        context.setPipelineName("流水线");
        context.setWorkspaceId("w1");
        context.setRunNumber(7);
        String error = nodeBuildRunner.run(context, "s1", "node1", "repo1", "branch:main", "echo hi",
            null, null, PipelineLog.NOOP);
        Assertions.assertEquals("pull-failed", error);
        Assertions.assertEquals(Arrays.asList("startReady", "pull", "close"), fake.calls);
        Assertions.assertNull(context.getStageCancel(), "收尾必须清空取消回调，避免运行结束后还被下发取消");
    }

    @Test
    public void runClosesRunnerWhenStageThrows() throws Exception {
        RepositoryService repositoryService = Mockito.mock(RepositoryService.class);
        RepositoryAccessService repositoryAccessService = Mockito.mock(RepositoryAccessService.class);
        RepositoryModel repositoryModel = new RepositoryModel();
        repositoryModel.setId("repo1");
        Mockito.when(repositoryService.getByKey("repo1", false)).thenReturn(repositoryModel);

        RecordingRunner fake = new RecordingRunner("startReady", new IllegalStateException("boom"));
        PipelineNodeBuildRunner nodeBuildRunner = new PipelineNodeBuildRunner(repositoryService, repositoryAccessService) {
            @Override
            BuildRunner createRunner(BuildRunnerOwner owner, TaskData taskData, BuildExtraModule extra,
                                     LogRecorder logRecorder, String jobId, String nodeId) {
                return fake;
            }
        };
        PipelineContext context = new PipelineContext();
        context.setPipelineId("p1");
        context.setWorkspaceId("w1");
        context.setRunNumber(8);
        Assertions.assertThrows(IllegalStateException.class,
            () -> nodeBuildRunner.run(context, "s1", "node1", "repo1", "branch:main", "echo hi",
                null, null, PipelineLog.NOOP));
        Assertions.assertEquals(Arrays.asList("startReady", "close"), fake.calls);
        Assertions.assertNull(context.getStageCancel(), "阶段抛异常也必须摘掉取消回调，避免向已关闭的执行器下发取消");
    }
}
