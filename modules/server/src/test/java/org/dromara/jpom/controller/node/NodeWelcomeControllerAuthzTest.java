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

import cn.keepbx.jpom.IJsonMessage;
import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.common.interceptor.LoginInterceptor;
import org.dromara.jpom.configuration.NodeConfig;
import org.dromara.jpom.func.assets.model.MachineNodeStatLogModel;
import org.dromara.jpom.func.assets.server.MachineNodeStatLogServer;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.permission.SystemPermission;
import org.dromara.jpom.system.ServerConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import jakarta.servlet.http.HttpServletRequest;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 节点统计接口的「节点语义 / 机器资产语义」分界
 * <p>
 * 未绑定节点（只传 machineId）时读的是整机数据，与机器资产控制器同一口径，只允许系统管理员；
 * 带 nodeId 时由拦截器校验节点所属工作空间，普通用户可用。
 * </p>
 *
 * @author jpom
 */
public class NodeWelcomeControllerAuthzTest {

    private MockHttpServletRequest request;
    private MachineNodeStatLogServer statLogServer;
    private NodeWelcomeController controller;

    @BeforeEach
    public void setUp() {
        TestI18nSupport.init();
        request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        ServerConfig serverConfig = mock(ServerConfig.class);
        when(serverConfig.getNode()).thenReturn(mock(NodeConfig.class));
        statLogServer = mock(MachineNodeStatLogServer.class);
        controller = new NodeWelcomeController(statLogServer, serverConfig);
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

    /**
     * 普通用户只传 machineId：机器级数据，拒绝
     */
    @Test
    public void testMachineScopeDeniedForNormalUser() {
        login(false);
        // Assert.state → IllegalStateException（全局异常处理映射为 405 业务错误，不会触发前端退出登录）
        assertThrows(IllegalStateException.class, () -> controller.nodeMonitorJson("machine-id"));
    }

    /**
     * 系统管理员只传 machineId：允许
     */
    @Test
    public void testMachineScopeAllowedForSystemUser() {
        login(true);
        assertDoesNotThrow(() -> controller.nodeMonitorJson("machine-id"));
    }

    /**
     * 普通用户带自己工作空间的 nodeId：节点级监控继续可用
     */
    @Test
    public void testNodeScopeAllowedForNormalUser() {
        login(false);
        NodeModel node = new NodeModel("node-1");
        node.setWorkspaceId("workspace-a");
        request.setAttribute("node", node);
        assertDoesNotThrow(() -> controller.nodeMonitorJson(null));
    }

    /**
     * 节点没有 machineId 时不得退化成无条件查询（返回全表最近记录）
     */
    @Test
    public void testNodeWithoutMachineIdReturnsEmpty() {
        login(false);
        NodeModel node = new NodeModel("node-1");
        node.setWorkspaceId("workspace-a");
        request.setAttribute("node", node);
        IJsonMessage<List<MachineNodeStatLogModel>> result = controller.nodeMonitorJson("attacker-machine");
        assertTrue(result.getData() == null || result.getData().isEmpty());
        // 反证：删掉空 machineId 的 guard 后这里一定会查库，verifyNoInteractions 立刻失败
        verifyNoInteractions(statLogServer);
    }

    /**
     * 注解契约：机器级端点必须带 @SystemPermission；kill 保持「仅系统权限」（method = NULL）
     */
    @Test
    public void testEndpointAnnotations() throws Exception {
        Method[] machineMethods = {
            NodeWelcomeController.class.getMethod("getProcessList", HttpServletRequest.class, String.class),
            NodeWelcomeController.class.getMethod("machineInfo", String.class),
            NodeWelcomeController.class.getMethod("diskInfo", HttpServletRequest.class, String.class),
            NodeWelcomeController.class.getMethod("hwDiskInfo", HttpServletRequest.class, String.class),
            NodeWelcomeController.class.getMethod("networkInterfaces", HttpServletRequest.class, String.class),
        };
        for (Method method : machineMethods) {
            assertNotNull(method.getAnnotation(SystemPermission.class), method.getName() + " 缺少 @SystemPermission");
        }
        Method kill = NodeWelcomeController.class.getMethod("kill", HttpServletRequest.class, String.class);
        assertNotNull(kill.getAnnotation(SystemPermission.class));
        Feature feature = kill.getAnnotation(Feature.class);
        assertNotNull(feature);
        assertEquals(MethodFeature.NULL, feature.method());
    }

    /**
     * 判定矩阵（反证：把 machineScopeAllowed 改回「始终 true」上面两个拒绝用例即失败）
     */
    @Test
    public void testMachineScopeMatrix() {
        UserModel normal = mock(UserModel.class);
        UserModel system = mock(UserModel.class);
        when(system.isSystemUser()).thenReturn(true);
        NodeModel node = new NodeModel("node-1");
        assertFalse(NodeWelcomeController.machineScopeAllowed(null, normal));
        assertFalse(NodeWelcomeController.machineScopeAllowed(null, null));
        assertTrue(NodeWelcomeController.machineScopeAllowed(null, system));
        assertTrue(NodeWelcomeController.machineScopeAllowed(node, normal));
    }
}
