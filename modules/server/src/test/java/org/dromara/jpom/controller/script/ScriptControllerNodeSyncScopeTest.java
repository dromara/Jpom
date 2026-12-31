/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.controller.script;

import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.script.ScriptModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.pipeline.ref.PipelineReferenceFinder;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.node.script.NodeScriptServer;
import org.dromara.jpom.service.script.ScriptExecuteLogServer;
import org.dromara.jpom.service.script.ScriptServer;
import org.dromara.jpom.service.system.WorkspaceService;
import org.dromara.jpom.service.user.TriggerUrlAssembler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 脚本模板同步的节点归属回归（跨工作空间授权绕过，VC-CVD-02496）
 * <p>
 * {@code POST /script/save.json} 的 {@code nodeIds} 是批量入口，不在权限拦截器只认单个 {@code nodeId}
 * 的节点归属校验范围内，因此必须由控制器自己按「当前请求工作空间」解析节点：
 * 跨工作空间的节点 id 必须在落库与向节点转发之前被拒绝。
 * </p>
 *
 * @author jpom
 */
public class ScriptControllerNodeSyncScopeTest {

    private MockHttpServletRequest request;
    private ScriptServer scriptServer;
    private NodeScriptServer nodeScriptServer;
    private NodeService nodeService;
    private ScriptController controller;

    @BeforeEach
    public void setUp() {
        TestI18nSupport.init();
        request = new MockHttpServletRequest();
        request.addParameter("workspaceId", "wsA");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        scriptServer = mock(ScriptServer.class);
        nodeScriptServer = mock(NodeScriptServer.class);
        nodeService = mock(NodeService.class);
        controller = new ScriptController(scriptServer,
            nodeScriptServer,
            mock(ScriptExecuteLogServer.class),
            mock(TriggerUrlAssembler.class),
            mock(WorkspaceService.class),
            mock(PipelineReferenceFinder.class));
        ReflectionTestUtils.setField(controller, "nodeService", nodeService);
        when(scriptServer.covertGlobalWorkspace(any())).thenReturn("wsA");
        // 超级管理员：不进入用户-工作空间绑定的 Spring 查询（节点归属仍由 request 作用域查询约束）
        UserModel userModel = new UserModel();
        userModel.setId("user-a");
        userModel.setSystemUser(1);
        BaseServerController.resetInfo(userModel);
    }

    @AfterEach
    public void tearDown() {
        BaseServerController.removeAll();
        RequestContextHolder.resetRequestAttributes();
    }

    private NodeModel node(String id, String workspaceId) {
        NodeModel nodeModel = new NodeModel(id);
        nodeModel.setWorkspaceId(workspaceId);
        nodeModel.setOpenStatus(1);
        return nodeModel;
    }

    /**
     * 跨工作空间节点：保存必须在落库前拒绝，且不产生任何转发
     */
    @Test
    public void testSaveRejectsForeignWorkspaceNode() {
        // 模拟真实库：节点行存在（无条件按主键能查到），但请求作用域查询（带当前工作空间）查不到
        when(nodeService.getByKey(eq("node-b"))).thenReturn(node("node-b", "wsB"));
        when(nodeService.getByKey(eq("node-b"), any(HttpServletRequest.class))).thenReturn(null);
        assertThrows(IllegalArgumentException.class,
            () -> controller.save(null, "echo cross-workspace", "poc-script", null, null, null, "node-b", request));
        verify(scriptServer, never()).insert(any(ScriptModel.class));
        verify(scriptServer, never()).updateById(any(ScriptModel.class), any(HttpServletRequest.class));
        verify(nodeScriptServer, never()).syncNode(any());
    }

    /**
     * 归属校验必须走 request 作用域的查询口径；改回无条件的按主键查询本用例失败
     */
    @Test
    public void testSaveUsesWorkspaceScopedNodeLookup() {
        when(nodeService.getByKey(eq("node-a"), any(HttpServletRequest.class))).thenReturn(node("node-a", "wsA"));
        try {
            // 放行后进入转发环节：单测无 Spring 上下文，转发本身必然失败，这里只断言查询口径与落库顺序
            controller.save(null, "echo ok", "poc-script", null, null, null, "node-a", request);
        } catch (RuntimeException ignored) {
            // 转发阶段依赖节点/机器运行环境，单元测试不覆盖
        }
        verify(nodeService).getByKey(eq("node-a"), any(HttpServletRequest.class));
        verify(nodeService, never()).getByKey(eq("node-a"));
        verify(scriptServer).insert(any(ScriptModel.class));
    }

    /**
     * 删除同步：历史数据里残留的跨空间绑定只跳过，不让整个删除流程因一处脏数据失败
     */
    @Test
    public void testSyncDelScriptSkipsForeignWorkspaceNode() {
        when(nodeService.getByKey(eq("node-b"))).thenReturn(node("node-b", "wsB"));
        when(nodeService.getByKey(eq("node-b"), any(HttpServletRequest.class))).thenReturn(null);
        ScriptModel scriptModel = new ScriptModel();
        scriptModel.setId("script-1");
        Collection<String> delNode = Collections.singletonList("node-b");
        assertDoesNotThrow(() -> ReflectionTestUtils.invokeMethod(controller, "syncDelNodeScript", scriptModel, delNode, request));
        verify(nodeScriptServer, never()).syncNode(any());
    }

    /**
     * 指定工作空间口径的重载：同空间放行、跨空间拒绝、节点不存在拒绝
     */
    @Test
    public void testRequireWorkspaceNodesWithWorkspaceId() {
        when(nodeService.getByKey(eq("node-a"))).thenReturn(node("node-a", "wsA"));
        when(nodeService.getByKey(eq("node-b"))).thenReturn(node("node-b", "wsB"));
        when(nodeService.getByKey(eq("node-missing"))).thenReturn(null);

        @SuppressWarnings("unchecked")
        List<NodeModel> nodes = (List<NodeModel>) ReflectionTestUtils.invokeMethod(controller, "requireWorkspaceNodes", "node-a", "wsA");
        assertEquals(1, nodes.size());
        assertEquals("node-a", nodes.get(0).getId());

        assertThrows(IllegalStateException.class,
            () -> ReflectionTestUtils.invokeMethod(controller, "requireWorkspaceNodes", "node-b", "wsA"));
        assertThrows(IllegalStateException.class,
            () -> ReflectionTestUtils.invokeMethod(controller, "requireWorkspaceNodes", "node-missing", "wsA"));
    }

    /**
     * 未绑定节点（nodeIds 为空）不受影响
     */
    @Test
    public void testEmptyNodeIdsAllowed() {
        assertDoesNotThrow(() -> ReflectionTestUtils.invokeMethod(controller, "requireWorkspaceNodes", "", "wsA"));
        assertDoesNotThrow(() -> ReflectionTestUtils.invokeMethod(controller, "requireWorkspaceNodes", (String) null, request));
    }
}
