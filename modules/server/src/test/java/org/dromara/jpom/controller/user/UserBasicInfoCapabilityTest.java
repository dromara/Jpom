/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND,
 * INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR
 * PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.controller.user;

import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.configuration.UserConfig;
import org.dromara.jpom.func.system.service.ClusterInfoService;
import org.dromara.jpom.func.user.server.UserLoginLogServer;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.dblog.DbBuildHistoryLogService;
import org.dromara.jpom.service.dblog.DbUserOperateLogService;
import org.dromara.jpom.service.system.SystemParametersServer;
import org.dromara.jpom.service.user.UserBindWorkspaceService;
import org.dromara.jpom.service.user.UserService;
import org.dromara.jpom.system.ServerConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 用户基础信息接口下发能力集合（capabilities）的回归测试。
 */
public class UserBasicInfoCapabilityTest {

    @AfterEach
    public void clearUser() {
        BaseServerController.removeAll();
    }

    @Test
    @SuppressWarnings("unchecked")
    public void userBasicInfoContainsWorkspaceCapabilities() {
        SystemParametersServer systemParametersServer = Mockito.mock(SystemParametersServer.class);
        UserBindWorkspaceService userBindWorkspaceService = Mockito.mock(UserBindWorkspaceService.class);
        UserService userService = Mockito.mock(UserService.class);
        ServerConfig serverConfig = Mockito.mock(ServerConfig.class);
        Mockito.when(serverConfig.getUser()).thenReturn(new UserConfig());
        UserModel user = new UserModel("user-1");
        user.setName("tester");
        user.setPermissionGroup("group-1");
        BaseServerController.resetInfo(user);
        Mockito.when(userService.getByKey("user-1", false)).thenReturn(user);
        Mockito.when(userService.hasBindMfa("user-1")).thenReturn(false);
        Map<String, List<String>> capabilities = new HashMap<>();
        capabilities.put("DEFAULT", Arrays.asList("EDIT", "LIST"));
        Mockito.when(userBindWorkspaceService.capabilities(user)).thenReturn(capabilities);
        UserBasicInfoController controller = new UserBasicInfoController(
            systemParametersServer,
            userBindWorkspaceService,
            userService,
            serverConfig,
            Mockito.mock(UserLoginLogServer.class),
            Mockito.mock(DbUserOperateLogService.class),
            Mockito.mock(ClusterInfoService.class),
            Mockito.mock(DbBuildHistoryLogService.class));
        Map<String, Object> data = controller.getUserBasicInfo().getData();
        Assertions.assertNotNull(data);
        Map<String, Object> capability = (Map<String, Object>) data.get("capabilities");
        Assertions.assertNotNull(capability);
        Map<String, List<String>> workspaces = (Map<String, List<String>>) capability.get("workspaces");
        Assertions.assertEquals(Arrays.asList("EDIT", "LIST"), workspaces.get("DEFAULT"));
    }
}
