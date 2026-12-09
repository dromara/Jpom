/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.controller.system;

import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.data.WorkspaceEnvVarModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.system.WorkspaceEnvVarService;
import org.dromara.jpom.service.user.TriggerUrlAssembler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Collection;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 工作空间环境变量的节点归属回归（与脚本模板同步同族的批量 nodeIds 入口）
 * <p>
 * {@code nodeIds} 必须属于变量所在工作空间，且校验发生在落库之前：跨空间节点不能让变量
 * 先落库、再在向节点同步时失败，留下「库里有、节点上没有」的半写状态。
 * </p>
 *
 * @author jpom
 */
public class WorkspaceEnvVarControllerNodeScopeTest {

    private WorkspaceEnvVarService workspaceEnvVarService;
    private NodeService nodeService;
    private WorkspaceEnvVarController controller;

    @BeforeEach
    public void setUp() {
        TestI18nSupport.init();
        MockHttpServletRequest request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        workspaceEnvVarService = mock(WorkspaceEnvVarService.class);
        nodeService = mock(NodeService.class);
        controller = new WorkspaceEnvVarController(workspaceEnvVarService, mock(TriggerUrlAssembler.class));
        ReflectionTestUtils.setField(controller, "nodeService", nodeService);
        UserModel userModel = new UserModel();
        userModel.setId("admin");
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
     * 跨工作空间节点：编辑必须在落库前拒绝
     */
    @Test
    public void testEditRejectsForeignWorkspaceNode() {
        when(nodeService.getByKey(eq("node-b"))).thenReturn(node("node-b", "wsB"));
        assertThrows(IllegalStateException.class,
            () -> controller.edit(null, "wsA", "JPOM_ENV", "value", "desc", "0", "node-b"));
        verify(workspaceEnvVarService, never()).insert(any(WorkspaceEnvVarModel.class));
        verify(workspaceEnvVarService, never()).updateById(any(WorkspaceEnvVarModel.class));
    }

    /**
     * 同工作空间节点：正常放行（转发阶段依赖运行环境，单测只断言落库）
     */
    @Test
    public void testEditAllowsSameWorkspaceNode() {
        when(nodeService.getByKey(eq("node-a"))).thenReturn(node("node-a", "wsA"));
        try {
            controller.edit(null, "wsA", "JPOM_ENV", "value", "desc", "0", "node-a");
        } catch (RuntimeException ignored) {
            // 向节点转发依赖插件端运行环境，单元测试不覆盖
        }
        verify(workspaceEnvVarService).insert(any(WorkspaceEnvVarModel.class));
    }

    /**
     * 节点不存在（历史脏数据）：拒绝编辑，但不再以空指针形式失败
     */
    @Test
    public void testEditRejectsMissingNode() {
        when(nodeService.getByKey(eq("node-missing"))).thenReturn(null);
        assertThrows(IllegalStateException.class,
            () -> controller.edit(null, "wsA", "JPOM_ENV", "value", "desc", "0", "node-missing"));
        verify(workspaceEnvVarService, never()).insert(any(WorkspaceEnvVarModel.class));
    }

    /**
     * 删除同步：节点已被删除时跳过，不抛空指针
     */
    @Test
    public void testSyncDelEnvVarSkipsMissingNode() {
        when(nodeService.getByKey(eq("node-missing"))).thenReturn(null);
        Collection<String> delNode = Collections.singletonList("node-missing");
        assertDoesNotThrow(
            () -> ReflectionTestUtils.invokeMethod(controller, "syncDelNodeEnvVar", "JPOM_ENV", delNode, "wsA"));
    }
}
