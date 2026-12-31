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

import cn.hutool.db.Entity;
import cn.keepbx.jpom.IJsonMessage;
import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.model.data.RepositoryModel;
import org.dromara.jpom.model.enums.GitProtocolEnum;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.pipeline.ref.PipelineReferenceFinder;
import org.dromara.jpom.pipeline.ref.PipelineReferenceKind;
import org.dromara.jpom.service.dblog.BuildInfoService;
import org.dromara.jpom.service.dblog.RepositoryService;
import org.dromara.jpom.service.share.RepositoryAccessService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 仓库列表/导出接口工作空间隔离回归（2026-11-08 审计 P2-1 / P3）。
 *
 * @author jpom
 */
public class RepositoryControllerWorkspaceTest {

    private RepositoryService repositoryService;
    private BuildInfoService buildInfoService;
    private PipelineReferenceFinder pipelineReferenceFinder;
    private RepositoryAccessService repositoryAccessService;
    private RepositoryController controller;

    @BeforeEach
    public void setUp() {
        TestI18nSupport.init();
        repositoryService = mock(RepositoryService.class);
        buildInfoService = mock(BuildInfoService.class);
        pipelineReferenceFinder = mock(PipelineReferenceFinder.class);
        repositoryAccessService = mock(RepositoryAccessService.class);
        controller = new RepositoryController(repositoryService, buildInfoService, pipelineReferenceFinder,
            repositoryAccessService);
    }

    @AfterEach
    public void tearDown() {
        BaseServerController.removeAll();
    }

    private void loginAs(String userId, int systemUser) {
        UserModel userModel = new UserModel();
        userModel.setId(userId);
        userModel.setSystemUser(systemUser);
        BaseServerController.resetInfo(userModel);
    }

    private RepositoryModel repositoryRequest() {
        RepositoryModel req = new RepositoryModel();
        req.setId("repo1");
        req.setName("示例仓库");
        // SVN 走不到 git 插件分支，单测不需要插件环境
        req.setRepoType(RepositoryModel.RepoType.Svn.getCode());
        req.setProtocol(GitProtocolEnum.HTTP.getCode());
        req.setGitUrl("https://example.com/repo.git");
        req.setTimeout(10);
        return req;
    }

    private long countWorkspaceKeys(Map<String, String> paramMap) {
        return paramMap.keySet().stream()
            .filter(key -> key.replace("%", "").replace(":in", "").equalsIgnoreCase("workspaceId"))
            .count();
    }

    /**
     * P2-1：仓库导出必须强制当前空间 + GLOBAL，客户端同字段参数（plain/:in/%）不得覆盖。
     */
    @Test
    public void testExportForcesWorkspaceAndRejectsClientOverride() throws Exception {
        when(repositoryService.getCheckUserWorkspace(any())).thenReturn("wsA");
        when(repositoryService.listPage(anyMap(), eq(false))).thenReturn(new PageResultDto<>(1, 10, 0));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addParameter("workspaceId", "wsB");
        request.addParameter("workspaceId:in", "wsB");
        request.addParameter("%workspaceId%", "wsB");
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.exportRepositoryList(request, response);

        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        verify(repositoryService).listPage(captor.capture(), eq(false));
        Map<String, String> paramMap = captor.getValue();
        assertEquals("wsA,GLOBAL", paramMap.get("workspaceId:in"),
            "仓库导出必须强制当前空间 + GLOBAL：" + paramMap);
        assertFalse(paramMap.containsKey("workspaceId"),
            "客户端 plain workspaceId 必须被剔除：" + paramMap);
        assertEquals(1, countWorkspaceKeys(paramMap),
            "工作空间条件必须唯一来自服务端：" + paramMap);
        assertEquals("1", paramMap.get("page"));
    }

    /**
     * P3：仓库分组下拉必须按当前工作空间过滤（listGroup(request)），不再返回全表分组。
     */
    @Test
    public void testListGroupUsesRequestWorkspace() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(repositoryService.listGroup(request)).thenReturn(Arrays.asList("g1", "g2"));

        IJsonMessage<List<String>> message = controller.getBuildGroupAll(request);

        assertNotNull(message);
        verify(repositoryService).listGroup(request);
    }

    /**
     * 非系统管理员提交共享目标时必须被忽略：既不能改共享，也不能因为「没传值」把已有共享清空。
     */
    @Test
    public void testNonSystemUserSharingTargetsIgnored() {
        loginAs("normal-user", 0);
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(repositoryService.exists(any(Entity.class))).thenReturn(false);

        controller.editRepository(repositoryRequest(), "ws-b", request);

        verify(repositoryAccessService, never()).updateShareTargets(any(), any(), anyString());
        verify(repositoryService).updateById(any(RepositoryModel.class));
    }

    /**
     * 系统管理员提交共享目标：照常落库，参数不能被吞掉。
     */
    @Test
    public void testSystemUserSharingTargetsApplied() {
        loginAs("admin-user", 1);
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(repositoryService.exists(any(Entity.class))).thenReturn(false);

        controller.editRepository(repositoryRequest(), "ws-b,ws-c", request);

        ArgumentCaptor<Collection<String>> captor = ArgumentCaptor.forClass(Collection.class);
        verify(repositoryAccessService).updateShareTargets(any(RepositoryModel.class), captor.capture(), eq("admin-user"));
        assertEquals(Arrays.asList("ws-b", "ws-c"), captor.getValue());
    }

    /**
     * 删除前必须先校验归属：不可见（他空间仓库）时直接「数据不存在」，不进入引用检查。
     */
    @Test
    public void testDeleteRejectsInvisibleRepositoryBeforeReferenceScan() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(repositoryAccessService.getOwnerRepository("foreign-repo", request))
            .thenThrow(new IllegalArgumentException("i18n.data_does_not_exist.b201"));

        assertThrows(IllegalArgumentException.class, () -> controller.delRepository("foreign-repo", request));

        verify(pipelineReferenceFinder, never()).assertNotReferenced(any(), anyString(), any());
        verify(repositoryService, never()).delByKey(anyString());
    }

    /**
     * 归属校验必须先于引用检查执行，否则报错文案会泄露其它工作空间的流水线名称。
     */
    @Test
    public void testDeleteChecksOwnershipBeforeReferenceScan() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        RepositoryModel owner = new RepositoryModel();
        owner.setId("repo1");
        when(repositoryAccessService.getOwnerRepository("repo1", request)).thenReturn(owner);

        // 方法尾部要清理 rsa 私钥文件（依赖 JpomApplication 静态实例）：未起 Spring 上下文时会在此抛出异常，
        // 已起上下文（同一 JVM 里跑过 @SpringBootTest）时则正常返回；这里只关心「调用顺序」，两种结果都接受，
        // 避免把单测绑到应用启动状态上
        try {
            controller.delRepository("repo1", request);
        } catch (RuntimeException ignored) {
            // 未初始化运行环境时的预期异常
        }

        InOrder inOrder = inOrder(repositoryAccessService, buildInfoService, pipelineReferenceFinder, repositoryService);
        inOrder.verify(repositoryAccessService).getOwnerRepository("repo1", request);
        inOrder.verify(buildInfoService).exists(any(Entity.class));
        inOrder.verify(pipelineReferenceFinder)
            .assertNotReferenced(eq(PipelineReferenceKind.REPOSITORY), eq("repo1"), isNull());
        inOrder.verify(repositoryService).delByKey("repo1");
    }
}