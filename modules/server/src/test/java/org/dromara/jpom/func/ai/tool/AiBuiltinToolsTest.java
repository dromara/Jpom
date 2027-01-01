/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.ai.tool;

import cn.hutool.db.Entity;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.data.WorkspaceModel;
import org.dromara.jpom.model.node.ProjectInfoCacheModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.node.ProjectInfoCacheService;
import org.dromara.jpom.service.system.WorkspaceService;
import org.dromara.jpom.service.user.UserBindWorkspaceService;
import org.dromara.jpom.service.user.UserService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.Collections;

/**
 * 内置工具的权限跟随当前登录用户（fail-closed）回归
 *
 * @author jpom
 */
public class AiBuiltinToolsTest {

    private final UserService userService = Mockito.mock(UserService.class);
    private final UserBindWorkspaceService bindService = Mockito.mock(UserBindWorkspaceService.class);
    private final WorkspaceService workspaceService = Mockito.mock(WorkspaceService.class);
    private final NodeService nodeService = Mockito.mock(NodeService.class);
    private final ProjectInfoCacheService projectService = Mockito.mock(ProjectInfoCacheService.class);
    private final ToolSupport support = new ToolSupport(userService, bindService, workspaceService);

    private static WorkspaceModel workspace(String id, String name) {
        WorkspaceModel model = new WorkspaceModel();
        model.setId(id);
        model.setName(name);
        return model;
    }

    private static ToolCallContext ctx(String userId) {
        return new ToolCallContext(userId, "WS1", "session-1");
    }

    private void mockUser(String userId, String parent) {
        UserModel user = new UserModel(userId);
        if (parent != null) {
            user.setParent(parent);
        }
        Mockito.when(userService.getByKey(userId)).thenReturn(user);
    }

    @Test
    public void testWorkspaceToolScopedToCurrentUser() {
        mockUser("u1", null);
        UserModel user = userService.getByKey("u1");
        Mockito.when(bindService.listUserWorkspaceInfo(user)).thenReturn(Arrays.asList(workspace("WS1", "工作空间1"), workspace("WS2", "工作空间2")));
        JpomWorkspaceTool tool = new JpomWorkspaceTool(support);
        String out = tool.execute(ctx("u1"), new JSONObject());
        Assertions.assertTrue(out.contains("\"ok\":true"), out);
        Assertions.assertTrue(out.contains("WS1") && out.contains("WS2"), out);
        Assertions.assertFalse(out.contains("WS3"), out);
    }

    @Test
    public void testUnknownUserDenied() {
        Mockito.when(userService.getByKey("ghost")).thenReturn(null);
        JpomWorkspaceTool tool = new JpomWorkspaceTool(support);
        String out = tool.execute(ctx("ghost"), new JSONObject());
        Assertions.assertTrue(out.contains("\"ok\":false"), out);
        Assertions.assertTrue(out.contains("未找到当前登录用户"), out);
    }

    @Test
    public void testSuperAdminSeesAllWorkspaces() {
        mockUser("sys", UserModel.SYSTEM_ADMIN);
        Mockito.when(workspaceService.list()).thenReturn(Arrays.asList(workspace("WS1", "A"), workspace("WS2", "B"), workspace("WS3", "C")));
        JpomWorkspaceTool tool = new JpomWorkspaceTool(support);
        String out = tool.execute(ctx("sys"), new JSONObject());
        Assertions.assertTrue(out.contains("WS1") && out.contains("WS2") && out.contains("WS3"), out);
    }

    @Test
    public void testNodeToolRejectsInaccessibleWorkspace() {
        mockUser("u1", null);
        UserModel user = userService.getByKey("u1");
        Mockito.when(bindService.exists(user, "WS2")).thenReturn(false);
        JpomNodeTool tool = new JpomNodeTool(support, nodeService);
        JSONObject args = new JSONObject();
        args.put("workspaceId", "WS2");
        String out = tool.execute(ctx("u1"), args);
        Assertions.assertTrue(out.contains("\"ok\":false"), out);
        Assertions.assertTrue(out.contains("无权限访问该工作空间"), out);
        Mockito.verifyNoInteractions(nodeService);
    }

    @Test
    public void testNodeToolListsAccessibleWorkspaceNodes() {
        mockUser("u1", null);
        UserModel user = userService.getByKey("u1");
        Mockito.when(bindService.exists(user, "WS1")).thenReturn(true);
        NodeModel node = new NodeModel();
        node.setId("n1");
        node.setName("节点1");
        node.setWorkspaceId("WS1");
        Mockito.when(nodeService.listByEntity(Mockito.any(Entity.class))).thenReturn(Collections.singletonList(node));
        JpomNodeTool tool = new JpomNodeTool(support, nodeService);
        JSONObject args = new JSONObject();
        args.put("workspaceId", "WS1");
        String out = tool.execute(ctx("u1"), args);
        Assertions.assertTrue(out.contains("\"ok\":true"), out);
        Assertions.assertTrue(out.contains("节点1"), out);
    }

    @Test
    public void testProjectToolRejectsForeignNode() {
        mockUser("u1", null);
        UserModel user = userService.getByKey("u1");
        Mockito.when(bindService.exists(user, "WS2")).thenReturn(false);
        NodeModel node = new NodeModel();
        node.setId("n2");
        node.setWorkspaceId("WS2");
        Mockito.when(nodeService.getByKey("n2")).thenReturn(node);
        JpomProjectTool tool = new JpomProjectTool(support, nodeService, projectService);
        JSONObject args = new JSONObject();
        args.put("nodeId", "n2");
        String out = tool.execute(ctx("u1"), args);
        Assertions.assertTrue(out.contains("\"ok\":false"), out);
        Assertions.assertTrue(out.contains("无权限访问该节点"), out);
        Mockito.verifyNoInteractions(projectService);
    }

    @Test
    public void testProjectToolListsAccessibleProjects() {
        mockUser("u1", null);
        UserModel user = userService.getByKey("u1");
        Mockito.when(bindService.exists(user, "WS1")).thenReturn(true);
        NodeModel node = new NodeModel();
        node.setId("n1");
        node.setWorkspaceId("WS1");
        Mockito.when(nodeService.getByKey("n1")).thenReturn(node);
        ProjectInfoCacheModel project = new ProjectInfoCacheModel();
        project.setId("p1");
        project.setName("项目1");
        project.setNodeId("n1");
        project.setWorkspaceId("WS1");
        Mockito.when(projectService.listByEntity(Mockito.any(Entity.class))).thenReturn(Collections.singletonList(project));
        JpomProjectTool tool = new JpomProjectTool(support, nodeService, projectService);
        JSONObject args = new JSONObject();
        args.put("nodeId", "n1");
        String out = tool.execute(ctx("u1"), args);
        Assertions.assertTrue(out.contains("\"ok\":true"), out);
        Assertions.assertTrue(out.contains("项目1"), out);
    }
}