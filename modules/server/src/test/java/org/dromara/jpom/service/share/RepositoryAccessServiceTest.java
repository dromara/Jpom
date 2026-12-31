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

import cn.hutool.db.Page;
import cn.hutool.db.sql.Direction;
import cn.hutool.db.sql.Order;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.model.data.RepositoryModel;
import org.dromara.jpom.model.data.WorkspaceModel;
import org.dromara.jpom.service.dblog.RepositoryService;
import org.dromara.jpom.service.system.WorkspaceService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * 仓库共享可见性、共享目标与列表短路的行为级测试
 *
 * @author jpom
 */
class RepositoryAccessServiceTest {

    private RepositoryService repositoryService;
    private WorkspaceShareService workspaceShareService;
    private WorkspaceService workspaceService;
    private RepositoryAccessService accessService;

    @BeforeEach
    void setUp() {
        repositoryService = Mockito.mock(RepositoryService.class);
        workspaceShareService = Mockito.mock(WorkspaceShareService.class);
        workspaceService = Mockito.mock(WorkspaceService.class);
        ShareableRegistry registry = new ShareableRegistry(
            Collections.singletonList(new RepositoryShareable(repositoryService)));
        accessService = new RepositoryAccessService(repositoryService, workspaceShareService, workspaceService, registry);
    }

    private RepositoryModel repository(String id, String workspaceId) {
        RepositoryModel repositoryModel = new RepositoryModel();
        repositoryModel.setId(id);
        repositoryModel.setWorkspaceId(workspaceId);
        repositoryModel.setName(id);
        return repositoryModel;
    }

    @Test
    void visibleForOwnerGlobalAndShared() {
        String workspace = "ws-b";
        Assertions.assertTrue(accessService.visible(repository("r1", "ws-b"), workspace), "本空间仓库应可见");
        Assertions.assertTrue(accessService.visible(repository("r2", "GLOBAL"), workspace), "全局仓库应可见");
        Mockito.when(workspaceShareService.isShared(RepositoryShareable.SHARE_TYPE, "r3", workspace))
            .thenReturn(true);
        Assertions.assertTrue(accessService.visible(repository("r3", "ws-a"), workspace), "共享仓库应可见");
        Mockito.when(workspaceShareService.isShared(RepositoryShareable.SHARE_TYPE, "r4", workspace))
            .thenReturn(false);
        Assertions.assertFalse(accessService.visible(repository("r4", "ws-a"), workspace), "未共享仓库不可见");
        Assertions.assertFalse(accessService.visible(null, workspace), "空仓库不可见");
        Assertions.assertFalse(accessService.visible(repository("r1", "ws-b"), null), "空工作空间不可见");
    }

    @Test
    void getVisibleFallsBackToSharedRepository() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(repositoryService.getCheckUserWorkspace(request)).thenReturn("ws-b");
        Mockito.when(repositoryService.getByKey("r3", request, true)).thenReturn(null);
        Mockito.when(workspaceShareService.isShared(RepositoryShareable.SHARE_TYPE, "r3", "ws-b")).thenReturn(true);
        RepositoryModel shared = repository("r3", "ws-a");
        Mockito.when(repositoryService.getByKey("r3", true)).thenReturn(shared);
        Assertions.assertSame(shared, accessService.getVisible("r3", request, true));
        //
        Mockito.when(workspaceShareService.isShared(RepositoryShareable.SHARE_TYPE, "r4", "ws-b")).thenReturn(false);
        Assertions.assertNull(accessService.getVisible("r4", request, true), "未共享时不能回退查询");
    }

    @Test
    void buildFailsAfterShareRevoked() {
        RepositoryModel shared = repository("r3", "ws-a");
        Mockito.when(repositoryService.getByKey("r3", false)).thenReturn(shared);
        Mockito.when(workspaceShareService.isShared(RepositoryShareable.SHARE_TYPE, "r3", "ws-b")).thenReturn(false);
        Assertions.assertThrows(IllegalStateException.class,
            () -> accessService.assertVisibleForBuild("r3", "ws-b"), "撤销共享后构建必须失败");
        Mockito.when(workspaceShareService.isShared(RepositoryShareable.SHARE_TYPE, "r3", "ws-c")).thenReturn(true);
        Assertions.assertDoesNotThrow(() -> accessService.assertVisibleForBuild("r3", "ws-c"));
    }

    @Test
    void sharedListShortCircuitsWhenNothingShared() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(repositoryService.getCheckUserWorkspace(request)).thenReturn("ws-b");
        Mockito.when(repositoryService.parsePage(Mockito.anyMap())).thenReturn(new Page(1, 10));
        Mockito.when(workspaceShareService.sharedIds(RepositoryShareable.SHARE_TYPE, "ws-b"))
            .thenReturn(new LinkedHashSet<>());
        PageResultDto<RepositoryModel> pageResult = accessService.listSharedTo(request);
        Assertions.assertEquals(0, pageResult.getTotal());
        Assertions.assertTrue(pageResult.isEmpty());
        // 空集合必须短路，不能走到 id:in 查询
        Mockito.verify(repositoryService, Mockito.never()).listPage(Mockito.any(), Mockito.any(Page.class), Mockito.anyBoolean());
    }

    @Test
    void sharedListUsesSharedIdsOnly() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(repositoryService.getCheckUserWorkspace(request)).thenReturn("ws-b");
        Mockito.when(repositoryService.parsePage(Mockito.anyMap())).thenReturn(new Page(1, 10));
        Mockito.when(workspaceShareService.sharedIds(RepositoryShareable.SHARE_TYPE, "ws-b"))
            .thenReturn(new LinkedHashSet<>(Collections.singletonList("r3")));
        PageResultDto<RepositoryModel> expected = new PageResultDto<>(1, 10, 1);
        expected.setResult(Collections.singletonList(repository("r3", "ws-a")));
        Mockito.when(repositoryService.listPage(Mockito.any(), Mockito.any(Page.class), Mockito.eq(true)))
            .thenReturn(expected);
        PageResultDto<RepositoryModel> pageResult = accessService.listSharedTo(request);
        Assertions.assertEquals(1, pageResult.getTotal());
        Assertions.assertEquals("r3", pageResult.getResult().get(0).getId());
    }

    @Test
    void getVisibleKeepsWorkspaceConditionAndRawCredentials() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        RepositoryModel own = repository("r1", "ws-b");
        Mockito.when(repositoryService.getByKey("r1", request, false)).thenReturn(own);
        Assertions.assertSame(own, accessService.getVisible("r1", request, false));
        // 必须带工作空间条件且不脱敏：脱敏后交给 git 插件就是空凭证
        Mockito.verify(repositoryService).getByKey("r1", request, false);
        Mockito.verify(repositoryService, Mockito.never()).getByKey("r1", false);
    }

    @Test
    void shareTargetsSkipSelfAndRejectUnknownWorkspace() {
        RepositoryModel repositoryModel = repository("r1", "ws-a");
        Mockito.when(workspaceService.getByKey("ws-a")).thenReturn(new WorkspaceModel());
        accessService.updateShareTargets(repositoryModel, Collections.singletonList("ws-a"), "user");
        Mockito.verify(workspaceShareService).updateTargets(Mockito.eq(RepositoryShareable.SHARE_TYPE), Mockito.eq("r1"), Mockito.eq("ws-a"),
            Mockito.argThat(targets -> targets.isEmpty()), Mockito.eq("user"));
        Mockito.when(workspaceService.getByKey("ws-x")).thenReturn(null);
        Assertions.assertThrows(IllegalStateException.class,
            () -> accessService.updateShareTargets(repositoryModel, Collections.singletonList("ws-x"), "user"),
            "目标工作空间不存在必须拒绝");
        Mockito.when(workspaceService.getByKey("ws-b")).thenReturn(new WorkspaceModel());
        Mockito.clearInvocations(workspaceShareService);
        accessService.updateShareTargets(repositoryModel, Collections.singletonList("ws-b"), "user");
        Mockito.verify(workspaceShareService).updateTargets(Mockito.eq(RepositoryShareable.SHARE_TYPE), Mockito.eq("r1"), Mockito.eq("ws-a"),
            Mockito.anyCollection(), Mockito.eq("user"));
    }

    @Test
    void shareOwnerNamesMapsWorkspaceName() {
        Mockito.when(workspaceShareService.ownerWorkspaceMap(RepositoryShareable.SHARE_TYPE, Collections.singletonList("r3")))
            .thenReturn(Collections.singletonMap("r3", "ws-a"));
        WorkspaceModel workspaceModel = new WorkspaceModel();
        workspaceModel.setName("空间A");
        Mockito.when(workspaceService.getByKey("ws-a")).thenReturn(workspaceModel);
        Map<String, String> names = accessService.shareOwnerNames(Collections.singletonList("r3"));
        Assertions.assertEquals("空间A", names.get("r3"));
    }

    @Test
    void assertOwnerForWriteRoutesThroughShareableAdapter() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(repositoryService.getCheckUserWorkspace(request)).thenReturn("ws-a");
        Mockito.when(repositoryService.getByKey("r1", false)).thenReturn(repository("r1", "ws-a"));
        Mockito.when(repositoryService.getByKeyAndGlobal("r1", request)).thenReturn(repository("r1", "ws-a"));
        Assertions.assertDoesNotThrow(() -> accessService.assertOwnerForWrite("r1", request));
        // 归属判定来自共享适配器：放行后仍要由适配器校验全局数据的创建人/管理员
        Mockito.verify(repositoryService).getByKeyAndGlobal("r1", request);
    }

    @Test
    void assertOwnerForWriteRejectsSharedWithReadonlyMessage() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(repositoryService.getCheckUserWorkspace(request)).thenReturn("ws-b");
        Mockito.when(repositoryService.getByKey("r3", false)).thenReturn(repository("r3", "ws-a"));
        Mockito.when(workspaceShareService.isShared(RepositoryShareable.SHARE_TYPE, "r3", "ws-b")).thenReturn(true);
        IllegalStateException error = Assertions.assertThrows(IllegalStateException.class,
            () -> accessService.assertOwnerForWrite("r3", request), "被共享方必须只能读");
        Assertions.assertTrue(error.getMessage().contains("i18n.repository_shared_readonly"),
            "只读提示要能看懂：" + error.getMessage());
        Mockito.verify(repositoryService, Mockito.never()).getByKeyAndGlobal("r3", request);
    }

    @Test
    void assertOwnerForWriteHidesForeignRepositoryExistence() {
        HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
        Mockito.when(repositoryService.getCheckUserWorkspace(request)).thenReturn("ws-b");
        Mockito.when(repositoryService.getByKey("r4", false)).thenReturn(repository("r4", "ws-a"));
        Mockito.when(workspaceShareService.isShared(RepositoryShareable.SHARE_TYPE, "r4", "ws-b")).thenReturn(false);
        IllegalArgumentException error = Assertions.assertThrows(IllegalArgumentException.class,
            () -> accessService.assertOwnerForWrite("r4", request), "他空间仓库必须按数据不存在处理");
        Assertions.assertFalse(error.getMessage().contains("r4"), "报错不得回显仓库 id");
    }

    @Test
    void safeOrderFieldAcceptsColumnName() {
        // 共享列表与「我的仓库」同口径支持排序：合法列名原样返回，由方言包裹后进 SQL
        Assertions.assertEquals("name", RepositoryAccessService.safeOrderField("name"));
        Assertions.assertEquals("sortValue", RepositoryAccessService.safeOrderField("%sortValue%"));
        Assertions.assertEquals("modifyTimeMillis", RepositoryAccessService.safeOrderField("modifyTimeMillis"));
    }

    @Test
    void safeOrderFieldRejectsInjection() {
        Assertions.assertNull(RepositoryAccessService.safeOrderField(null), "空值不排序");
        Assertions.assertNull(RepositoryAccessService.safeOrderField(""), "空串不排序");
        Assertions.assertNull(RepositoryAccessService.safeOrderField("name;DELETE FROM USER_INFO"), "带分隔符必须拒绝");
        Assertions.assertNull(RepositoryAccessService.safeOrderField("name desc"), "带空格必须拒绝");
        Assertions.assertNull(RepositoryAccessService.safeOrderField("(select 1)"), "子查询必须拒绝");
    }
}