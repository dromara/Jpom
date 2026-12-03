/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.share;

import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.model.data.RepositoryModel;
import org.dromara.jpom.pipeline.engine.PipelineWorkspace;
import org.dromara.jpom.pipeline.model.PipelineInfoModel;
import org.dromara.jpom.pipeline.model.PipelineSource;
import org.dromara.jpom.pipeline.repo.PipelineSourceFetcher;
import org.dromara.jpom.pipeline.repo.PipelineSourceSync;
import org.dromara.jpom.pipeline.repo.SourceFetchResult;
import org.dromara.jpom.pipeline.service.PipelineInfoService;
import org.dromara.jpom.service.dblog.RepositoryService;
import org.dromara.jpom.service.system.WorkspaceService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 流水线仓库源与工作空间共享的行为级回归
 * <p>
 * 共享撤销后，在线构建会被拒绝，但流水线运行是另一条取码路径（后台线程、没有请求上下文）。
 * 这里固定住「撤销后拒绝、仍共享时通过」两种行为：修复前 {@code findRepository} 只按 id 查仓库，
 * 撤销共享后仍会用来源空间的仓库凭据拉代码。
 * </p>
 *
 * @author jpom
 */
class PipelineSourceShareVisibilityTest {

    private static final String PIPELINE_ID = "pipeline-1";
    private static final String REPO_ID = "repo-shared";
    private static final String SOURCE_WORKSPACE = "ws-a";
    private static final String RUN_WORKSPACE = "ws-b";

    @TempDir
    File tempDir;

    private RepositoryService repositoryService;
    private WorkspaceShareService workspaceShareService;
    private PipelineInfoService pipelineInfoService;
    private PipelineSourceSync sourceSync;
    private final AtomicInteger fetchCount = new AtomicInteger();

    @BeforeEach
    void setUp() {
        TestI18nSupport.init();
        repositoryService = Mockito.mock(RepositoryService.class);
        workspaceShareService = Mockito.mock(WorkspaceShareService.class);
        WorkspaceService workspaceService = Mockito.mock(WorkspaceService.class);

        RepositoryModel repository = new RepositoryModel();
        repository.setId(REPO_ID);
        repository.setName("示例仓库");
        repository.setWorkspaceId(SOURCE_WORKSPACE);
        Mockito.when(repositoryService.getByKey(REPO_ID, false)).thenReturn(repository);

        PipelineInfoModel pipeline = new PipelineInfoModel();
        pipeline.setId(PIPELINE_ID);
        pipeline.setWorkspaceId(RUN_WORKSPACE);
        pipelineInfoService = Mockito.mock(PipelineInfoService.class);
        Mockito.when(pipelineInfoService.getByKey(PIPELINE_ID, false)).thenReturn(pipeline);

        ShareableRegistry registry = new ShareableRegistry(
            Collections.singletonList(new RepositoryShareable(repositoryService)));
        RepositoryAccessService accessService = new RepositoryAccessService(repositoryService, workspaceShareService,
            workspaceService, registry);

        PipelineSourceFetcher fetcher = new PipelineSourceFetcher() {
            @Override
            public String label() {
                return "test";
            }

            @Override
            public boolean supports(RepositoryModel repositoryModel) {
                return true;
            }

            @Override
            public SourceFetchResult fetch(PipelineSource source, RepositoryModel repositoryModel, File mountDir,
                                           File cacheRoot, PipelineSourceSync.LogSink log) {
                fetchCount.incrementAndGet();
                // 拉取实现能拿到仓库对象＝凭据可用，这正是「撤销后不得再跑」要挡住的路径
                Assertions.assertEquals(SOURCE_WORKSPACE, repositoryModel.getWorkspaceId());
                return new SourceFetchResult("commit-1");
            }
        };
        sourceSync = new PipelineSourceSync(repositoryService, accessService, pipelineInfoService,
            Collections.singletonList(fetcher));
    }

    private PipelineSource source() {
        PipelineSource source = new PipelineSource();
        source.setId("backend");
        source.setRepoId(REPO_ID);
        source.setRef("branch:main");
        source.setMount("backend");
        return source;
    }

    private PipelineSourceSync.LogSink logSink() {
        return new PipelineSourceSync.LogSink() {
            @Override
            public void info(String message) {
            }

            @Override
            public PrintWriter writer() {
                return new PrintWriter(new StringWriter());
            }
        };
    }

    @Test
    void revokedShareRejectsSource() {
        Mockito.when(workspaceShareService.isShared(RepositoryShareable.SHARE_TYPE, REPO_ID, RUN_WORKSPACE))
            .thenReturn(false);
        PipelineWorkspace workspace = new PipelineWorkspace(tempDir);
        List<PipelineSource> sources = Collections.singletonList(this.source());
        List<File> dirs = workspace.mountDirs(PIPELINE_ID, 1, sources);

        IllegalStateException error = Assertions.assertThrows(IllegalStateException.class,
            () -> sourceSync.sync(workspace, PIPELINE_ID, sources, dirs, this.logSink()),
            "共享撤销后流水线不得继续拉代码");
        Assertions.assertTrue(error.getMessage().contains("i18n.repository_share_revoked"),
            "必须提示共享已撤销：" + error.getMessage());
        Assertions.assertEquals(0, fetchCount.get(), "拒绝后不得调用任何拉取实现");
    }

    @Test
    void stillSharedSourceSyncs() throws Exception {
        Mockito.when(workspaceShareService.isShared(RepositoryShareable.SHARE_TYPE, REPO_ID, RUN_WORKSPACE))
            .thenReturn(true);
        PipelineWorkspace workspace = new PipelineWorkspace(tempDir);
        List<PipelineSource> sources = Collections.singletonList(this.source());
        List<File> dirs = workspace.mountDirs(PIPELINE_ID, 1, sources);

        Map<String, String> commits = sourceSync.sync(workspace, PIPELINE_ID, sources, dirs, this.logSink());
        Assertions.assertEquals("commit-1", commits.get("backend"));
        Assertions.assertEquals(1, fetchCount.get());
    }

    @Test
    void ownerWorkspaceSourceSyncsWithoutShare() throws Exception {
        Mockito.when(workspaceShareService.isShared(RepositoryShareable.SHARE_TYPE, REPO_ID, RUN_WORKSPACE))
            .thenReturn(false);
        PipelineInfoModel ownPipeline = new PipelineInfoModel();
        ownPipeline.setId(PIPELINE_ID);
        ownPipeline.setWorkspaceId(SOURCE_WORKSPACE);
        Mockito.when(pipelineInfoService.getByKey(PIPELINE_ID, false)).thenReturn(ownPipeline);

        PipelineWorkspace workspace = new PipelineWorkspace(tempDir);
        List<PipelineSource> sources = Collections.singletonList(this.source());
        List<File> dirs = workspace.mountDirs(PIPELINE_ID, 1, sources);

        Map<String, String> commits = sourceSync.sync(workspace, PIPELINE_ID, sources, dirs, this.logSink());
        Assertions.assertEquals("commit-1", commits.get("backend"), "归属空间自己的仓库不受共享状态影响");
        Assertions.assertEquals(1, fetchCount.get());
    }
}