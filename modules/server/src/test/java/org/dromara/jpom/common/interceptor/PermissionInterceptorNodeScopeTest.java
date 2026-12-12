/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.common.interceptor;

import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.exception.PermissionException;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.node.NodeService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 节点归属校验（审计 F3 / N-02）
 * <p>
 * `addNode` 是全部 node 级接口的唯一收口点：普通用户携带别人工作空间的 nodeId 必须被拒绝，
 * 系统管理员/超级管理员保留跨节点能力（资产页按机器维度运维）。
 * </p>
 *
 * @author jpom
 */
public class PermissionInterceptorNodeScopeTest {

    private MockHttpServletRequest request;
    private MockHttpServletResponse response;
    private NodeService nodeService;
    private PermissionInterceptor interceptor;

    @BeforeEach
    public void setUp() {
        TestI18nSupport.init();
        request = new MockHttpServletRequest();
        response = new MockHttpServletResponse();
        response.setCharacterEncoding("UTF-8");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        nodeService = mock(NodeService.class);
        interceptor = new PermissionInterceptor();
        ReflectionTestUtils.setField(interceptor, "nodeService", nodeService);
    }

    @AfterEach
    public void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    private UserModel login(boolean systemUser) {
        UserModel user = mock(UserModel.class);
        when(user.isSystemUser()).thenReturn(systemUser);
        when(user.isSuperSystemUser()).thenReturn(false);
        request.getSession().setAttribute(LoginInterceptor.SESSION_NAME, user);
        return user;
    }

    private NodeModel node(String id, String workspaceId) {
        NodeModel node = new NodeModel(id);
        node.setWorkspaceId(workspaceId);
        node.setOpenStatus(1);
        return node;
    }

    /**
     * 普通用户携带别的工作空间的 nodeId：拒绝，响应带原因
     */
    @Test
    public void testForeignNodeDeniedForNormalUser() throws Exception {
        login(false);
        NodeModel nodeB = node("node-b", "workspace-b");
        when(nodeService.getByKey("node-b")).thenReturn(nodeB);
        doThrow(new PermissionException("没有对应的工作空间权限")).when(nodeService).checkUserWorkspace("workspace-b");
        request.setParameter("nodeId", "node-b");
        assertFalse(interceptor.addNode(request, response));
        // 响应体是 JSON（中文被转义），按字段断言
        JSONObject body = JSONObject.parseObject(response.getContentAsString());
        assertEquals(302, body.getIntValue("code"));
        assertTrue(body.getString("msg").contains("没有对应的工作空间权限"));
    }

    /**
     * 普通用户携带自己工作空间的 nodeId：放行并写入 request 属性
     */
    @Test
    public void testOwnNodeAllowedForNormalUser() {
        login(false);
        NodeModel nodeA = node("node-a", "workspace-a");
        when(nodeService.getByKey("node-a")).thenReturn(nodeA);
        request.setParameter("nodeId", "node-a");
        assertTrue(interceptor.addNode(request, response));
        assertSame(nodeA, request.getAttribute("node"));
        verify(nodeService).checkUserWorkspace("workspace-a");
    }

    /**
     * 系统管理员：不做工作空间校验（资产页跨空间运维）
     */
    @Test
    public void testSystemUserSkipsWorkspaceCheck() {
        login(true);
        NodeModel nodeB = node("node-b", "workspace-b");
        when(nodeService.getByKey("node-b")).thenReturn(nodeB);
        request.setParameter("nodeId", "node-b");
        assertTrue(interceptor.addNode(request, response));
        verify(nodeService, never()).checkUserWorkspace(anyString());
    }

    /**
     * 不带 nodeId：直接放行（不影响其余接口）
     */
    @Test
    public void testNoNodeIdPassThrough() {
        login(false);
        assertTrue(interceptor.addNode(request, response));
        verify(nodeService, never()).getByKey(anyString());
    }

    /**
     * 判定矩阵（反证：把 needNodeWorkspaceCheck 改回「始终 false」越权用例即失败）
     */
    @Test
    public void testNeedNodeWorkspaceCheckMatrix() {
        UserModel normal = mock(UserModel.class);
        UserModel system = mock(UserModel.class);
        UserModel superUser = mock(UserModel.class);
        when(system.isSystemUser()).thenReturn(true);
        when(superUser.isSuperSystemUser()).thenReturn(true);
        assertTrue(PermissionInterceptor.needNodeWorkspaceCheck(normal));
        assertFalse(PermissionInterceptor.needNodeWorkspaceCheck(system));
        assertFalse(PermissionInterceptor.needNodeWorkspaceCheck(superUser));
        assertFalse(PermissionInterceptor.needNodeWorkspaceCheck(null));
    }
}
