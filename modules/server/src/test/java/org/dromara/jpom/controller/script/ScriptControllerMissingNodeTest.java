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

import cn.keepbx.jpom.IJsonMessage;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 脚本模板分发节点：节点记录已不存在（悬空绑定）时必须保持可编辑、可移除；
 * 只有「节点仍在、但属于其它工作空间」才禁止在本空间改绑定。
 */
public class ScriptControllerMissingNodeTest {

    private MockHttpServletRequest request;
    private ScriptServer scriptServer;
    private NodeService nodeService;
    private WorkspaceService workspaceService;
    private ScriptController controller;

    @BeforeEach
    public void setUp() {
        TestI18nSupport.init();
        request = new MockHttpServletRequest();
        request.addParameter("workspaceId", "wsA");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        scriptServer = mock(ScriptServer.class);
        nodeService = mock(NodeService.class);
        workspaceService = mock(WorkspaceService.class);
        controller = new ScriptController(scriptServer,
            mock(NodeScriptServer.class),
            mock(ScriptExecuteLogServer.class),
            mock(TriggerUrlAssembler.class),
            workspaceService,
            mock(PipelineReferenceFinder.class));
        ReflectionTestUtils.setField(controller, "nodeService", nodeService);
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

    private ScriptModel script(String nodeIds) {
        ScriptModel model = new ScriptModel();
        model.setId("script-1");
        model.setWorkspaceId("GLOBAL");
        model.setNodeIds(nodeIds);
        return model;
    }

    /**
     * 悬空绑定：nodeMissing 标记 + nodeId 下发，prohibitSync 必须为 false（整块只读就无法移除）
     */
    @Test
    public void testMissingNodeBindingIsEditable() {
        when(scriptServer.getCheckUserWorkspace(any())).thenReturn("wsA");
        when(scriptServer.getByKeyAndGlobal(eq("script-1"), any(HttpServletRequest.class))).thenReturn(script("node-missing"));
        when(nodeService.getByKey("node-missing")).thenReturn(null);

        IJsonMessage<JSONObject> message = controller.get("script-1", request);
        JSONObject data = message.getData();
        assertFalse(data.getBoolean("prohibitSync"), "节点已不存在的悬空绑定必须保持可编辑");
        JSONArray nodeList = data.getJSONArray("nodeList");
        assertEquals(1, nodeList.size());
        JSONObject node = nodeList.getJSONObject(0);
        assertEquals(Boolean.TRUE, node.getBoolean("nodeMissing"));
        assertEquals("node-missing", node.getString("nodeId"));
    }

    /**
     * 节点仍在但属于其它工作空间：既有只读语义不变
     */
    @Test
    public void testForeignWorkspaceNodeStillProhibitSync() {
        NodeModel nodeModel = new NodeModel("node-b");
        nodeModel.setName("node-b");
        nodeModel.setWorkspaceId("wsB");
        nodeModel.setOpenStatus(1);
        when(scriptServer.getCheckUserWorkspace(any())).thenReturn("wsA");
        when(scriptServer.getByKeyAndGlobal(eq("script-1"), any(HttpServletRequest.class))).thenReturn(script("node-b"));
        when(nodeService.getByKey("node-b")).thenReturn(nodeModel);

        IJsonMessage<JSONObject> message = controller.get("script-1", request);
        JSONObject data = message.getData();
        assertTrue(data.getBoolean("prohibitSync"));
        JSONObject node = data.getJSONArray("nodeList").getJSONObject(0);
        assertNull(node.getBoolean("nodeMissing"));
    }
}
