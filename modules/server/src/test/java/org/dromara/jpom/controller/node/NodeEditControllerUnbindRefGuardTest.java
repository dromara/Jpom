/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.controller.node;

import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.model.node.NodeScriptCacheModel;
import org.dromara.jpom.model.node.ProjectInfoCacheModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.pipeline.ref.PipelineReferenceFinder;
import org.dromara.jpom.service.dblog.BuildInfoService;
import org.dromara.jpom.service.monitor.MonitorService;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.node.ProjectInfoCacheService;
import org.dromara.jpom.service.node.script.NodeScriptExecuteLogServer;
import org.dromara.jpom.service.node.script.NodeScriptServer;
import org.dromara.jpom.service.outgiving.LogReadServer;
import org.dromara.jpom.service.outgiving.OutGivingServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.servlet.http.HttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 节点「解绑」与「删除」共用同一套引用校验：存在脚本模板/项目/流水线引用时不能解绑，
 * 否则会留下悬空的 nodeIds（脚本模板编辑页只能显示 未知(数据丢失)）
 */
public class NodeEditControllerUnbindRefGuardTest {

    private MockHttpServletRequest request;
    private NodeScriptServer nodeScriptServer;
    private ProjectInfoCacheService projectInfoCacheService;
    private NodeService nodeService;
    private NodeEditController controller;

    @BeforeEach
    public void setUp() {
        TestI18nSupport.init();
        request = new MockHttpServletRequest();
        request.addParameter("workspaceId", "wsA");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        OutGivingServer outGivingServer = mock(OutGivingServer.class);
        MonitorService monitorService = mock(MonitorService.class);
        BuildInfoService buildService = mock(BuildInfoService.class);
        LogReadServer logReadServer = mock(LogReadServer.class);
        projectInfoCacheService = mock(ProjectInfoCacheService.class);
        nodeScriptServer = mock(NodeScriptServer.class);
        NodeScriptExecuteLogServer nodeScriptExecuteLogServer = mock(NodeScriptExecuteLogServer.class);
        PipelineReferenceFinder pipelineReferenceFinder = mock(PipelineReferenceFinder.class);
        nodeService = mock(NodeService.class);
        controller = new NodeEditController(outGivingServer, monitorService, buildService, logReadServer,
            projectInfoCacheService, nodeScriptServer, nodeScriptExecuteLogServer, pipelineReferenceFinder);
        ReflectionTestUtils.setField(controller, "nodeService", nodeService);
        when(outGivingServer.checkNode(any(), any())).thenReturn(false);
        when(logReadServer.checkNode(any(), any())).thenReturn(false);
        when(monitorService.checkNode(any())).thenReturn(false);
        when(buildService.countBuildNodeUsage(any(), any())).thenReturn(0);
        when(buildService.checkNode(any(), any())).thenReturn(false);
        when(projectInfoCacheService.getCheckUserWorkspace(any())).thenReturn("wsA");
        when(nodeScriptServer.getCheckUserWorkspace(any())).thenReturn("wsA");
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

    /**
     * 节点上还存在脚本模板缓存：解绑必须被拒，且不能删节点行
     */
    @Test
    public void testUnbindRejectsWhenScriptTemplateExists() {
        when(nodeScriptServer.exists(any(NodeScriptCacheModel.class))).thenReturn(true);
        assertThrows(IllegalStateException.class, () -> controller.unbind("node-a", request));
        verify(nodeService, never()).delByKey(anyString(), any(HttpServletRequest.class));
    }

    /**
     * 节点上还存在项目缓存：解绑必须被拒
     */
    @Test
    public void testUnbindRejectsWhenProjectExists() {
        when(projectInfoCacheService.exists(any(ProjectInfoCacheModel.class))).thenReturn(true);
        assertThrows(IllegalStateException.class, () -> controller.unbind("node-a", request));
        verify(nodeService, never()).delByKey(anyString(), any(HttpServletRequest.class));
    }

    /**
     * 无任何引用：解绑照常删除节点
     */
    @Test
    public void testUnbindDeletesNodeWhenNoReference() {
        when(nodeScriptServer.exists(any(NodeScriptCacheModel.class))).thenReturn(false);
        when(projectInfoCacheService.exists(any(ProjectInfoCacheModel.class))).thenReturn(false);
        when(nodeService.delByKey(eq("node-a"), any(HttpServletRequest.class))).thenReturn(1);
        assertDoesNotThrow(() -> controller.unbind("node-a", request));
        verify(nodeService).delByKey(eq("node-a"), any(HttpServletRequest.class));
    }
}
