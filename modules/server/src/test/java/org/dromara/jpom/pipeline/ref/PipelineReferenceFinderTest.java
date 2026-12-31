/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.ref;

import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.func.assets.server.ScriptLibraryServer;
import org.dromara.jpom.model.data.RepositoryModel;
import org.dromara.jpom.pipeline.model.PipelineDefinition;
import org.dromara.jpom.pipeline.model.PipelineInfoModel;
import org.dromara.jpom.pipeline.service.PipelineInfoService;
import org.dromara.jpom.service.dblog.RepositoryService;
import org.dromara.jpom.service.share.RepositoryAccessService;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.node.ProjectInfoCacheService;
import org.dromara.jpom.service.node.ssh.SshService;
import org.dromara.jpom.service.outgiving.OutGivingServer;
import org.dromara.jpom.service.script.ScriptServer;
import org.dromara.jpom.service.sshproject.SshProjectService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 流水线引用完整性测试
 * <p>
 * 覆盖 8 类引用（仓库 / 节点 / 项目 / SSH / SSH 项目 / 分发 / 脚本 / 脚本库）的两个方向：
 * 删除端能否发现引用、保存端能否发现失效引用。测试只 mock 实体查询，引用提取走真实实现。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public class PipelineReferenceFinderTest {

    private static final String SOURCES = "[{\"id\":\"src1\",\"repoId\":\"repo1\",\"mount\":\"src\",\"ref\":\"branch:main\"}]";
    private static final String BUILD_STAGE = "[{\"id\":\"s1\",\"name\":\"构建\",\"type\":\"BUILD\",\"config\":{\"run\":\"echo hi\"}}]";

    private PipelineInfoService pipelineInfoService;
    private RepositoryService repositoryService;
    private NodeService nodeService;
    private ProjectInfoCacheService projectInfoCacheService;
    private SshService sshService;
    private SshProjectService sshProjectService;
    private OutGivingServer outGivingServer;
    private ScriptServer scriptServer;
    private ScriptLibraryServer scriptLibraryServer;
    private PipelineReferenceFinder finder;
    private RepositoryAccessService repositoryAccessService;

    @BeforeEach
    public void setUp() {
        TestI18nSupport.init();
        pipelineInfoService = Mockito.mock(PipelineInfoService.class);
        repositoryService = Mockito.mock(RepositoryService.class);
        repositoryAccessService = Mockito.mock(RepositoryAccessService.class);
        nodeService = Mockito.mock(NodeService.class);
        projectInfoCacheService = Mockito.mock(ProjectInfoCacheService.class);
        sshService = Mockito.mock(SshService.class);
        sshProjectService = Mockito.mock(SshProjectService.class);
        outGivingServer = Mockito.mock(OutGivingServer.class);
        scriptServer = Mockito.mock(ScriptServer.class);
        scriptLibraryServer = Mockito.mock(ScriptLibraryServer.class);
        finder = new PipelineReferenceFinder(pipelineInfoService, Arrays.asList(
            new RepositoryReferences(repositoryService, repositoryAccessService),
            new NodeReferences(nodeService),
            new ProjectReferences(projectInfoCacheService),
            new SshReferences(sshService),
            new SshProjectReferences(sshProjectService),
            new OutgivingReferences(outGivingServer),
            new ScriptReferences(scriptServer),
            new ScriptLibraryReferences(scriptLibraryServer)));
    }

    private PipelineInfoModel pipeline(String name, String sourcesJson, String stagesJson, String hooksJson) {
        PipelineInfoModel model = new PipelineInfoModel();
        model.setId("pid-" + name);
        model.setName(name);
        model.setSourcesJson(sourcesJson);
        model.setStagesJson(stagesJson);
        model.setHooksJson(hooksJson);
        return model;
    }

    private void givenAll(List<PipelineInfoModel> list) {
        Mockito.when(pipelineInfoService.list()).thenReturn(list);
        Mockito.when(pipelineInfoService.listByWorkspace(Mockito.any())).thenReturn(list);
    }

    private String releaseStage(int method, String targetId) {
        return "[{\"id\":\"r1\",\"name\":\"发布\",\"type\":\"RELEASE\",\"config\":{\"targets\":[{\"method\":" + method
            + ",\"id\":\"" + targetId + "\"}]}}]";
    }

    private String notifyStage(String scriptLibraryId) {
        return "[{\"id\":\"n1\",\"name\":\"通知\",\"type\":\"NOTIFY\",\"config\":{\"scripts\":[\"" + scriptLibraryId + "\"]}}]";
    }

    private String nodeStage(String nodeId) {
        return "[{\"id\":\"s1\",\"name\":\"构建\",\"type\":\"BUILD\",\"config\":{\"run\":\"echo hi\",\"nodeId\":\""
            + nodeId + "\",\"repoId\":\"repo1\"}}]";
    }

    @Test
    public void sourceRepositoryIsFoundOnDelete() {
        givenAll(Collections.singletonList(pipeline("p1", SOURCES, BUILD_STAGE, null)));
        List<String> names = finder.referencingNames(PipelineReferenceKind.REPOSITORY, "repo1", null);
        Assertions.assertEquals(Collections.singletonList("p1"), names);

        IllegalStateException error = Assertions.assertThrows(IllegalStateException.class,
            () -> finder.assertNotReferenced(PipelineReferenceKind.REPOSITORY, "repo1", null));
        // 提示走的是「被引用的实体类型 + 流水线名」这条文案
        // （单测的 MessageSource 直接回 key 且不展开占位，具体措辞由 i18n 四语言测试守）
        Assertions.assertTrue(error.getMessage().contains("i18n.pipeline_referenced_cannot_delete"), error.getMessage());
    }

    @Test
    public void unreferencedRepositoryCanBeDeleted() {
        givenAll(Collections.singletonList(pipeline("p1", SOURCES, BUILD_STAGE, null)));
        // 反证：引用检查若退化成「一律拒绝」或「一律放行」，下面两条断言会分别失败
        finder.assertNotReferenced(PipelineReferenceKind.REPOSITORY, "other", null);
        Assertions.assertTrue(finder.referencingNames(PipelineReferenceKind.REPOSITORY, "other", null).isEmpty());
    }

    @Test
    public void allKindsAreCovered() {
        givenAll(Collections.singletonList(pipeline("p1", SOURCES, BUILD_STAGE, null)));
        Assertions.assertEquals(1, finder.referencingNames(PipelineReferenceKind.REPOSITORY, "repo1", null).size());

        givenAll(Collections.singletonList(pipeline("p2", null, nodeStage("node1"), null)));
        Assertions.assertEquals(1, finder.referencingNames(PipelineReferenceKind.NODE, "node1", null).size());
        Assertions.assertEquals(1, finder.referencingNames(PipelineReferenceKind.REPOSITORY, "repo1", null).size());

        givenAll(Collections.singletonList(pipeline("p3", null, releaseStage(2, "node1:proj1"), null)));
        Assertions.assertEquals(1, finder.referencingNames(PipelineReferenceKind.PROJECT, "node1:proj1", null).size());

        givenAll(Collections.singletonList(pipeline("p4", null, releaseStage(3, "ssh1"), null)));
        Assertions.assertEquals(1, finder.referencingNames(PipelineReferenceKind.SSH, "ssh1", null).size());

        givenAll(Collections.singletonList(pipeline("p5", null, releaseStage(7, "sshp1"), null)));
        Assertions.assertEquals(1, finder.referencingNames(PipelineReferenceKind.SSH_PROJECT, "sshp1", null).size());

        givenAll(Collections.singletonList(pipeline("p6", null, releaseStage(1, "og1"), null)));
        Assertions.assertEquals(1, finder.referencingNames(PipelineReferenceKind.OUTGIVING, "og1", null).size());

        String hooks = "[{\"type\":\"script\",\"scriptId\":\"script1\",\"events\":[\"run_failed\"]}]";
        givenAll(Collections.singletonList(pipeline("p7", null, BUILD_STAGE, hooks)));
        Assertions.assertEquals(1, finder.referencingNames(PipelineReferenceKind.SCRIPT, "script1", null).size());

        givenAll(Collections.singletonList(pipeline("p8", null, notifyStage("lib1"), null)));
        Assertions.assertEquals(1, finder.referencingNames(PipelineReferenceKind.SCRIPT_LIBRARY, "lib1", null).size());
    }

    @Test
    public void missingRepositoryIsReportedWithPosition() {
        Mockito.when(repositoryService.getByKey(Mockito.eq("repo1"), Mockito.nullable(HttpServletRequest.class), Mockito.anyBoolean()))
            .thenReturn(null);
        PipelineDefinition definition = PipelineDefinition.of(SOURCES, BUILD_STAGE, null);
        List<String> missing = finder.missingReferences(definition, null);
        Assertions.assertEquals(1, missing.size(), String.valueOf(missing));
        Assertions.assertTrue(missing.get(0).contains("i18n.pipeline_ref_missing"), missing.get(0));

        // 结构化定位：界面据此把失效标到第 1 个仓库源上
        List<PipelineReference> issues = finder.issues(definition, null);
        Assertions.assertEquals(1, issues.size());
        Assertions.assertEquals(PipelineReference.SCOPE_SOURCE, issues.get(0).getScope());
        Assertions.assertEquals("src1", issues.get(0).getLocator());
        Assertions.assertEquals("repo1", issues.get(0).getId());
        Assertions.assertEquals(PipelineReferenceKind.REPOSITORY, issues.get(0).getKind());
        // 位置文案带源标识（这里不展开 i18n 文案，只确认是「仓库源」那条 key）
        Assertions.assertTrue(issues.get(0).getWhere().contains("i18n.pipeline_ref_where_source"), issues.get(0).getWhere());
    }

    @Test
    public void existingRepositoryPassesSaveCheck() {
        // request 为 null 时走无空间口径的降级查询
        Mockito.when(repositoryService.getByKey(Mockito.eq("repo1"), Mockito.anyBoolean()))
            .thenReturn(new RepositoryModel());
        PipelineDefinition definition = PipelineDefinition.of(SOURCES, BUILD_STAGE, null);
        Assertions.assertTrue(finder.missingReferences(definition, null).isEmpty());
    }

    @Test
    public void nodeBuildStageWithoutNodeIsReported() {
        Mockito.when(nodeService.getByKey(Mockito.eq("node1"), Mockito.nullable(HttpServletRequest.class))).thenReturn(null);
        // request 为 null 时走无空间口径的降级查询
        Mockito.when(repositoryService.getByKey(Mockito.eq("repo1"), Mockito.anyBoolean()))
            .thenReturn(new RepositoryModel());
        PipelineDefinition definition = PipelineDefinition.of(null, nodeStage("node1"), null);
        List<String> missing = finder.missingReferences(definition, null);
        Assertions.assertEquals(1, missing.size(), String.valueOf(missing));
        List<PipelineReference> issues = finder.issues(definition, null);
        Assertions.assertEquals(1, issues.size());
        Assertions.assertEquals(PipelineReference.SCOPE_STAGE, issues.get(0).getScope());
        Assertions.assertEquals(PipelineReferenceKind.NODE, issues.get(0).getKind());
        Assertions.assertEquals("node1", issues.get(0).getId());
    }

    @Test
    public void projectTargetIsSplitIntoNodeAndProject() {
        Mockito.when(projectInfoCacheService.getCheckUserWorkspace(Mockito.nullable(HttpServletRequest.class))).thenReturn("DEFAULT");
        Mockito.when(projectInfoCacheService.exists("DEFAULT", "node1", "proj1")).thenReturn(true);
        Mockito.when(projectInfoCacheService.exists("DEFAULT", "node1", "proj2")).thenReturn(false);
        PipelineDefinition ok = PipelineDefinition.of(null, releaseStage(2, "node1:proj1"), null);
        Assertions.assertTrue(finder.missingReferences(ok, null).isEmpty());
        PipelineDefinition bad = PipelineDefinition.of(null, releaseStage(2, "node1:proj2"), null);
        Assertions.assertEquals(1, finder.missingReferences(bad, null).size());
        // 非法格式（没有冒号）必须判为失效，而不是放行
        PipelineDefinition malformed = PipelineDefinition.of(null, releaseStage(2, "no-colon"), null);
        Assertions.assertEquals(1, finder.missingReferences(malformed, null).size());
    }

    @Test
    public void issuesAllReturnsOnlyBrokenPipelines() {
        PipelineInfoModel good = pipeline("good", null, releaseStage(2, "node1:proj1"), null);
        PipelineInfoModel bad = pipeline("bad", SOURCES, BUILD_STAGE, null);
        Mockito.when(projectInfoCacheService.getCheckUserWorkspace(Mockito.nullable(HttpServletRequest.class))).thenReturn("DEFAULT");
        Mockito.when(projectInfoCacheService.exists("DEFAULT", "node1", "proj1")).thenReturn(true);
        Mockito.when(repositoryService.getByKey(Mockito.eq("repo1"), Mockito.nullable(HttpServletRequest.class), Mockito.anyBoolean()))
            .thenReturn(null);
        givenAll(Arrays.asList(good, bad));
        Map<String, List<PipelineReference>> result = finder.issuesAll(null);
        Assertions.assertEquals(1, result.size(), String.valueOf(result.keySet()));
        Assertions.assertTrue(result.containsKey("pid-bad"));
    }

    @Test
    public void existenceIsCachedWithinOnePass() {
        PipelineInfoModel bad = pipeline("bad", SOURCES, BUILD_STAGE, null);
        givenAll(Arrays.asList(bad, bad));
        Mockito.when(repositoryService.getByKey(Mockito.eq("repo1"), Mockito.anyBoolean()))
            .thenReturn(null);
        finder.issuesAll(null);
        // 两条流水线引用同一个仓库，只查一次库
        Mockito.verify(repositoryService, Mockito.times(1))
            .getByKey(Mockito.eq("repo1"), Mockito.anyBoolean());
    }

    @Test
    public void noProvidersMeansNoCheck() {
        // 装配点语义：引用检查完全由 provider 提供，删掉实现即失去保护（反证用）
        PipelineReferenceFinder empty = new PipelineReferenceFinder(pipelineInfoService,
            new ArrayList<>());
        givenAll(Collections.singletonList(pipeline("p1", SOURCES, BUILD_STAGE, null)));
        empty.assertNotReferenced(PipelineReferenceKind.REPOSITORY, "repo1", null);
        Assertions.assertTrue(empty.missingReferences(PipelineDefinition.of(SOURCES, BUILD_STAGE, null), null).isEmpty());
    }

    @Test
    public void unknownDefinitionDoesNotThrow() {
        Assertions.assertTrue(finder.missingReferences(null, null).isEmpty());
        Assertions.assertTrue(finder.referencingNames(PipelineReferenceKind.REPOSITORY, null, null).isEmpty());
        finder.assertNotReferenced(PipelineReferenceKind.REPOSITORY, "", null);
    }

    @Test
    public void dirtyValuesAreReported() {
        // 历史脏值：通知阶段的脚本库写成字符串 None、发布目标写成不存在的 SSH id
        Mockito.when(scriptLibraryServer.getByKey(Mockito.eq("None"), Mockito.anyBoolean())).thenReturn(null);
        Mockito.when(sshService.getByKey(Mockito.eq("no-such-ssh-id"), Mockito.nullable(HttpServletRequest.class), Mockito.anyBoolean()))
            .thenReturn(null);
        PipelineDefinition definition = PipelineDefinition.of(null,
            "[{\"id\":\"r1\",\"name\":\"发布\",\"type\":\"RELEASE\",\"config\":{\"targets\":[{\"method\":3,\"id\":\"no-such-ssh-id\"}]}},"
                + "{\"id\":\"n1\",\"name\":\"通知\",\"type\":\"NOTIFY\",\"config\":{\"scripts\":[\"None\"]}}]", null);
        List<String> missing = finder.missingReferences(definition, null);
        Assertions.assertEquals(2, missing.size(), String.valueOf(missing));
        List<PipelineReferenceKind> kinds = new ArrayList<>();
        for (PipelineReference ref : finder.issues(definition, null)) {
            kinds.add(ref.getKind());
        }
        Assertions.assertTrue(kinds.contains(PipelineReferenceKind.SSH), String.valueOf(kinds));
        Assertions.assertTrue(kinds.contains(PipelineReferenceKind.SCRIPT_LIBRARY), String.valueOf(kinds));
    }
}
