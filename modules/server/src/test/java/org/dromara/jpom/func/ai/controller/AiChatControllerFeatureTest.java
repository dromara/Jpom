/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.ai.controller;

import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.permission.SystemPermission;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

/**
 * Jpom 助手接口权限点与审计开关的静态契约回归
 * <p>
 * 对话接口必须声明独立权限点 AI_CHAT（fail-closed，经 PermissionInterceptor 校验），
 * 状态接口只读、不记审计；send/stop 不自动记操作日志（审计由服务端模型调用后单独写入，不含消息正文）。
 *
 * @author jpom
 */
public class AiChatControllerFeatureTest {

    private static Method method(Class<?> clazz, String name) throws NoSuchMethodException {
        for (Method method : clazz.getDeclaredMethods()) {
            if (method.getName().equals(name)) {
                return method;
            }
        }
        throw new NoSuchMethodException(name);
    }

    @Test
    public void testChatControllerDeclaresFeature() throws Exception {
        Feature classFeature = AiChatController.class.getAnnotation(Feature.class);
        Assertions.assertNotNull(classFeature);
        Assertions.assertEquals(ClassFeature.AI_CHAT, classFeature.cls());
        // 状态接口：登录即可，不记审计
        Feature status = method(AiChatController.class, "status").getAnnotation(Feature.class);
        Assertions.assertEquals(MethodFeature.NULL, status.method());
        Assertions.assertFalse(status.log());
        // 发消息：AI_CHAT 权限点 + 不自动记审计（避免消息正文进操作日志）
        Feature send = method(AiChatController.class, "send").getAnnotation(Feature.class);
        Assertions.assertEquals(MethodFeature.AI_CHAT, send.method());
        Assertions.assertFalse(send.log());
        // 停止：AI_CHAT 权限点
        Feature stop = method(AiChatController.class, "stop").getAnnotation(Feature.class);
        Assertions.assertEquals(MethodFeature.AI_CHAT, stop.method());
        // 会话列表与消息：不记录响应（消息正文不进操作日志）
        Assertions.assertFalse(method(AiChatController.class, "sessionList").getAnnotation(Feature.class).logResponse());
        Assertions.assertFalse(method(AiChatController.class, "sessionMessages").getAnnotation(Feature.class).logResponse());
        // 删除会话：记录操作日志（显式删除留痕）
        Feature delete = method(AiChatController.class, "sessionDelete").getAnnotation(Feature.class);
        Assertions.assertEquals(MethodFeature.AI_CHAT, delete.method());
        Assertions.assertTrue(delete.log());
        // 调用日志：LIST 权限、不记录响应（避免正文进操作日志）
        Feature callList = method(AiChatController.class, "callList").getAnnotation(Feature.class);
        Assertions.assertEquals(MethodFeature.LIST, callList.method());
        Assertions.assertFalse(callList.logResponse());
        Assertions.assertNotNull(method(AiChatController.class, "callList").getAnnotation(SystemPermission.class));
    }

    @Test
    public void testConfigControllerRequiresSuperAdmin() throws Exception {
        Assertions.assertNotNull(AiConfigController.class.getAnnotation(SystemPermission.class));
        Feature classFeature = AiConfigController.class.getAnnotation(Feature.class);
        Assertions.assertEquals(ClassFeature.SYSTEM_CONFIG, classFeature.cls());
        Feature save = method(AiConfigController.class, "save").getAnnotation(Feature.class);
        Assertions.assertEquals(MethodFeature.EDIT, save.method());
        Assertions.assertFalse(save.logResponse());
    }
}
