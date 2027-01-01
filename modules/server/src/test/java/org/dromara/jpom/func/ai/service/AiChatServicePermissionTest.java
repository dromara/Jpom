/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.ai.service;

import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.user.UserBindWorkspaceService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/**
 * Jpom 助手权限（fail-closed）与入口状态回归
 *
 * @author jpom
 */
public class AiChatServicePermissionTest {

    private static AiChatService service(AiConfigService configService, UserBindWorkspaceService bindService) {
        return new AiChatService(Mockito.mock(AiChatSessionService.class),
            Mockito.mock(AiChatMessageService.class),
            configService,
            new AiRateLimiter(),
            bindService,
            Mockito.mock(AiChatRunner.class));
    }

    @Test
    public void testSuperAdminPermitted() {
        UserBindWorkspaceService bindService = Mockito.mock(UserBindWorkspaceService.class);
        AiChatService service = service(Mockito.mock(AiConfigService.class), bindService);
        UserModel user = new UserModel("admin");
        user.setParent(UserModel.SYSTEM_ADMIN);
        Assertions.assertTrue(service.permitted(user, "DEFAULT"));
        Mockito.verifyNoInteractions(bindService);
    }

    @Test
    public void testNormalUserRequiresAiChatPermission() {
        UserBindWorkspaceService bindService = Mockito.mock(UserBindWorkspaceService.class);
        AiChatService service = service(Mockito.mock(AiConfigService.class), bindService);
        UserModel user = Mockito.mock(UserModel.class);
        Mockito.when(user.isSuperSystemUser()).thenReturn(false);
        Mockito.when(user.getId()).thenReturn("user-1");
        Mockito.when(bindService.exists(user, "DEFAULT-AI_CHAT")).thenReturn(true);
        Assertions.assertTrue(service.permitted(user, "DEFAULT"));
        Mockito.when(bindService.exists(user, "WS2-AI_CHAT")).thenReturn(false);
        Assertions.assertFalse(service.permitted(user, "WS2"));
        Assertions.assertFalse(service.permitted(null, "DEFAULT"));
    }

    @Test
    public void testStatusUsesServerExplicitFields() {
        AiConfigService configService = Mockito.mock(AiConfigService.class);
        Mockito.when(configService.isEnabled()).thenReturn(true);
        Mockito.when(configService.isConfigured()).thenReturn(false);
        UserBindWorkspaceService bindService = Mockito.mock(UserBindWorkspaceService.class);
        AiChatService service = service(configService, bindService);
        UserModel user = Mockito.mock(UserModel.class);
        Mockito.when(user.isSuperSystemUser()).thenReturn(true);
        JSONObject status = service.status(user, "DEFAULT");
        Assertions.assertTrue(status.getBooleanValue("enabled"));
        Assertions.assertFalse(status.getBooleanValue("configured"));
        Assertions.assertTrue(status.getBooleanValue("permitted"));
    }
}
