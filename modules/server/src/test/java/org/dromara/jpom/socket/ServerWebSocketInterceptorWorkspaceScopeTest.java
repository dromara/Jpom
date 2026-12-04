/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.socket;

import cn.hutool.core.util.StrUtil;
import cn.hutool.extra.spring.SpringUtil;
import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.common.ServerConst;
import org.dromara.jpom.common.interceptor.IpInterceptor;
import org.dromara.jpom.common.interceptor.LoginInterceptor;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.configuration.WebConfig;
import org.dromara.jpom.func.assets.model.MachineNodeModel;
import org.dromara.jpom.func.assets.model.MachineSshModel;
import org.dromara.jpom.func.assets.server.MachineNodeServer;
import org.dromara.jpom.func.assets.server.MachineSshServer;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.data.SshModel;
import org.dromara.jpom.model.user.UserBindWorkspaceModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.node.ssh.SshService;
import org.dromara.jpom.service.user.UserBindWorkspaceService;
import org.dromara.jpom.service.user.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.socket.WebSocketHandler;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * WebSocket 握手的功能权限口径回归：
 * <p>
 * 只有工作空间数据（{@code BaseWorkspaceModel}）参与工作空间功能权限校验；
 * 资产入口（例如资产页点「终端」，只带 machineSshId）与系统级入口（系统日志、自由脚本）没有工作空间，
 * 属于系统管理员运维入口——系统管理员必须放行，普通用户必须被拒，且不得再去查 {@code "null-<METHOD>"} 绑定。
 */
public class ServerWebSocketInterceptorWorkspaceScopeTest {

    private static final String SAME_ORIGIN = "http://127.0.0.1:2122";
    private static final String HOST = "127.0.0.1:2122";
    private static final String WORKSPACE_A = "W-A";
    private static final String WORKSPACE_B = "W-B";

    private ServerWebSocketInterceptor interceptor;
    private UserService userService;
    private UserBindWorkspaceService userBindWorkspaceService;
    private SshService sshService;
    private MachineSshServer machineSshServer;
    private NodeService nodeService;
    private MachineNodeServer machineNodeServer;

    @BeforeEach
    public void setUp() {
        TestI18nSupport.init();
        userService = mock(UserService.class);
        userBindWorkspaceService = mock(UserBindWorkspaceService.class);
        sshService = mock(SshService.class);
        machineSshServer = mock(MachineSshServer.class);
        nodeService = mock(NodeService.class);
        machineNodeServer = mock(MachineNodeServer.class);
        when(machineSshServer.getByKey(anyString(), anyBoolean())).thenReturn(new MachineSshModel());
        IpInterceptor ipInterceptor = mock(IpInterceptor.class);
        when(ipInterceptor.checkAccess(any())).thenReturn(true);
        // 资产服务、空间服务从容器取（SpringUtil 静态持有），这里注入 mock
        ApplicationContext applicationContext = mock(ApplicationContext.class);
        when(applicationContext.getBean(MachineSshServer.class)).thenReturn(machineSshServer);
        when(applicationContext.getBean(SshService.class)).thenReturn(sshService);
        ReflectionTestUtils.setField(SpringUtil.class, "beanFactory", null);
        ReflectionTestUtils.setField(SpringUtil.class, "applicationContext", applicationContext);
        interceptor = new ServerWebSocketInterceptor(userService,
            nodeService,
            userBindWorkspaceService,
            machineNodeServer,
            ipInterceptor,
            new WebConfig());
    }

    @AfterEach
    public void tearDown() {
        ReflectionTestUtils.setField(SpringUtil.class, "applicationContext", null);
        ReflectionTestUtils.setField(SpringUtil.class, "beanFactory", null);
    }

    private UserModel loginUser(int systemUser) {
        UserModel userModel = new UserModel("u1");
        userModel.setStatus(1);
        userModel.setSystemUser(systemUser);
        when(userService.getByKey(anyString())).thenReturn(userModel);
        return userModel;
    }

    private Map<String, Object> handshake(UserModel userModel, String... params) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/socket");
        request.addHeader("Host", HOST);
        request.addHeader("Origin", SAME_ORIGIN);
        for (int i = 0; i + 1 < params.length; i += 2) {
            request.addParameter(params[i], params[i + 1]);
        }
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(LoginInterceptor.SESSION_NAME, userModel);
        request.setSession(session);
        Map<String, Object> attributes = new HashMap<>();
        interceptor.beforeHandshake(new ServletServerHttpRequest(request),
            mock(ServerHttpResponse.class), mock(WebSocketHandler.class), attributes);
        return attributes;
    }

    private static UserBindWorkspaceModel.PermissionResult success() {
        return UserBindWorkspaceModel.PermissionResult.builder()
            .state(UserBindWorkspaceModel.PermissionResultEnum.SUCCESS)
            .build();
    }

    private static UserBindWorkspaceModel.PermissionResult fail() {
        return UserBindWorkspaceModel.PermissionResult.builder()
            .state(UserBindWorkspaceModel.PermissionResultEnum.FAIL)
            .msg(I18nMessageUtil.get("i18n.no_management_permission2.35d4"))
            .build();
    }

    /**
     * AC-1 资产页终端（只带 machineSshId）+ 系统管理员：必须放行，且不得查工作空间绑定。
     */
    @Test
    public void testAssetTerminalAllowedForSystemUser() throws Exception {
        UserModel userModel = this.loginUser(1);
        Map<String, Object> attributes = this.handshake(userModel,
            "type", "ssh", "nodeId", "system", "machineSshId", "m1", "id", "", "workspaceId", WORKSPACE_A);
        assertTrue(StrUtil.isEmpty((String) attributes.get("permissionMsg")), "系统管理员打开资产页终端必须放行");
        verify(userBindWorkspaceService, never()).checkPermission(any(), anyString());
    }

    /**
     * AC-2 资产页终端 + 普通用户：拒绝，提示资产管理权限。
     */
    @Test
    public void testAssetTerminalRejectedForNormalUser() throws Exception {
        UserModel userModel = this.loginUser(0);
        Map<String, Object> attributes = this.handshake(userModel,
            "type", "ssh", "nodeId", "system", "machineSshId", "m1", "id", "", "workspaceId", WORKSPACE_A);
        assertNotNull(attributes.get("permissionMsg"));
        assertEquals(I18nMessageUtil.get("i18n.no_asset_management_permission.739e"), attributes.get("permissionMsg"));
    }

    /**
     * AC-3 系统级入口（系统日志，无数据工作空间）：系统管理员放行、普通用户拒绝。
     */
    @Test
    public void testSystemLevelEntryForSystemUser() throws Exception {
        UserModel userModel = this.loginUser(1);
        Map<String, Object> attributes = this.handshake(userModel, "type", "systemLog", "nodeId", "system");
        assertTrue(StrUtil.isEmpty((String) attributes.get("permissionMsg")), "系统管理员使用系统级入口必须放行");
        verify(userBindWorkspaceService, never()).checkPermission(any(), anyString());
    }

    @Test
    public void testSystemLevelEntryRejectedForNormalUser() throws Exception {
        UserModel userModel = this.loginUser(0);
        Map<String, Object> attributes = this.handshake(userModel, "type", "systemLog", "nodeId", "system");
        assertEquals(I18nMessageUtil.get("i18n.no_server_management_permission.ee19"), attributes.get("permissionMsg"));
    }

    /**
     * AC-4 空间内入口（带 id）：沿用工作空间功能权限校验，已授权放行、未授权拒绝。
     */
    @Test
    public void testWorkspaceDataEntryFollowsWorkspacePermission() throws Exception {
        UserModel userModel = this.loginUser(1);
        SshModel sshModel = new SshModel();
        sshModel.setId("s1");
        sshModel.setWorkspaceId(WORKSPACE_A);
        sshModel.setMachineSshId("m1");
        when(sshService.getByKey(eq("s1"), any(UserModel.class))).thenReturn(sshModel);
        UserBindWorkspaceModel.PermissionResult granted = success();
        when(userBindWorkspaceService.checkPermission(any(), eq(WORKSPACE_A + "-EXECUTE"))).thenReturn(granted);
        Map<String, Object> attributes = this.handshake(userModel,
            "type", "ssh", "nodeId", "system", "id", "s1", "machineSshId", "m1", "workspaceId", WORKSPACE_A);
        assertTrue(StrUtil.isEmpty((String) attributes.get("permissionMsg")));
        verify(userBindWorkspaceService).checkPermission(any(), eq(WORKSPACE_A + "-EXECUTE"));

        UserBindWorkspaceModel.PermissionResult deniedResult = fail();
        when(userBindWorkspaceService.checkPermission(any(), eq(WORKSPACE_A + "-EXECUTE"))).thenReturn(deniedResult);
        Map<String, Object> denied = this.handshake(userModel,
            "type", "ssh", "nodeId", "system", "id", "s1", "machineSshId", "m1", "workspaceId", WORKSPACE_A);
        assertNotNull(denied.get("permissionMsg"), "空间内入口未授权必须仍然拒绝");
    }

    /**
     * AC-5 数据工作空间与操作工作空间不一致：仍然拒绝。
     */
    @Test
    public void testWorkspaceMismatchStillRejected() throws Exception {
        UserModel userModel = this.loginUser(1);
        SshModel sshModel = new SshModel();
        sshModel.setId("s1");
        sshModel.setWorkspaceId(WORKSPACE_A);
        sshModel.setMachineSshId("m1");
        when(sshService.getByKey(eq("s1"), any(UserModel.class))).thenReturn(sshModel);
        Map<String, Object> attributes = this.handshake(userModel,
            "type", "ssh", "nodeId", "system", "id", "s1", "machineSshId", "m1", "workspaceId", WORKSPACE_B);
        assertEquals(I18nMessageUtil.get("i18n.data_workspace_mismatch.ae1d"), attributes.get("permissionMsg"));
    }

    /**
     * AC-6 全局共享数据但取不到操作工作空间：给出明确提示，不得拼接 "null-执行" 去查绑定。
     */
    @Test
    public void testGlobalDataWithoutWorkspaceFailsClosed() throws Exception {
        UserModel userModel = this.loginUser(1);
        SshModel sshModel = new SshModel();
        sshModel.setId("s1");
        sshModel.setWorkspaceId(ServerConst.WORKSPACE_GLOBAL);
        sshModel.setMachineSshId("m1");
        when(sshService.getByKey(eq("s1"), any(UserModel.class))).thenReturn(sshModel);
        Map<String, Object> attributes = this.handshake(userModel,
            "type", "ssh", "nodeId", "system", "id", "s1", "machineSshId", "m1");
        assertEquals(I18nMessageUtil.get("i18n.no_workspace_found_for_data.ac0f"), attributes.get("permissionMsg"));
        verify(userBindWorkspaceService, never()).checkPermission(any(), anyString());
    }

    /**
     * AC-8 系统级入口按 handler 类型判定：插件端日志（nodeId=节点）系统管理员放行，
     * 且节点不再按工作空间过滤（系统管理员可看任意节点的插件端日志）。
     */
    @Test
    public void testAgentLogAllowedForSystemUserOnAnyNode() throws Exception {
        UserModel userModel = this.loginUser(1);
        NodeModel nodeModel = new NodeModel("n1", WORKSPACE_A);
        when(nodeService.getByKey(eq("n1"))).thenReturn(nodeModel);
        Map<String, Object> attributes = this.handshake(userModel, "type", "agentLog", "nodeId", "n1");
        assertTrue(StrUtil.isEmpty((String) attributes.get("permissionMsg")), "系统管理员看任意节点插件端日志必须放行");
        verify(nodeService, never()).getByKey(anyString(), any(UserModel.class));
        verify(userBindWorkspaceService, never()).checkPermission(any(), anyString());
    }

    /**
     * AC-8 同入口普通用户：即使节点在他自己的空间里，也必须按系统管理员口径拒绝。
     */
    @Test
    public void testAgentLogRejectedForNormalUser() throws Exception {
        UserModel userModel = this.loginUser(0);
        NodeModel nodeModel = new NodeModel("n1", WORKSPACE_A);
        when(nodeService.getByKey(eq("n1"), any(UserModel.class))).thenReturn(nodeModel);
        Map<String, Object> attributes = this.handshake(userModel, "type", "agentLog", "nodeId", "n1");
        assertEquals(I18nMessageUtil.get("i18n.no_server_management_permission.ee19"), attributes.get("permissionMsg"));
    }

    /**
     * AC-8 自由脚本（机器资产）：系统管理员放行，不查工作空间绑定。
     */
    @Test
    public void testFreeScriptAllowedForSystemUser() throws Exception {
        UserModel userModel = this.loginUser(1);
        when(nodeService.getByKey(eq("n1"))).thenReturn(new NodeModel("n1", WORKSPACE_A));
        when(machineNodeServer.getByKey(eq("m1"))).thenReturn(new MachineNodeModel());
        Map<String, Object> attributes = this.handshake(userModel,
            "type", "freeScript", "nodeId", "n1", "machineId", "m1");
        assertTrue(StrUtil.isEmpty((String) attributes.get("permissionMsg")), "系统管理员执行机器自由脚本必须放行");
        verify(userBindWorkspaceService, never()).checkPermission(any(), anyString());
    }
}
