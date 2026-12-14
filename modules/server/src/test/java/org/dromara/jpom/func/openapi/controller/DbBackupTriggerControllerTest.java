/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.openapi.controller;

import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.dblog.BackupInfoService;
import org.dromara.jpom.service.system.SystemParametersServer;
import org.dromara.jpom.service.user.TriggerTokenLogServer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;

import java.util.concurrent.CompletableFuture;

/**
 * 系统备份触发器执行端的签发人校验
 * <p>
 * 这个入口没有登录态（{@code @NotLogin}），只能靠 token 台账里记录的签发人判断「谁有权让它执行」：
 * 签发人失去系统管理权限后必须拒绝；升级前签发、台账里没有签发人的旧地址保持可用（升级说明第 5 条）。
 * 删除签发人时会同时清空系统参数里的 token，执行端必须拒绝空 token 而不是抛空指针。
 * </p>
 */
public class DbBackupTriggerControllerTest {

    private static final String TOKEN = "0123456789abcdef0123456789abcdef";

    private DbBackupTriggerController controller(String configToken, UserModel issuer) {
        BackupInfoService backupInfoService = Mockito.mock(BackupInfoService.class);
        Mockito.when(backupInfoService.triggerBackup()).thenReturn(CompletableFuture.completedFuture(null));
        SystemParametersServer systemParametersServer = Mockito.mock(SystemParametersServer.class);
        Mockito.when(systemParametersServer.getConfig(ArgumentMatchers.eq(TriggerTokenLogServer.BACKUP_DB_TOKEN_NAME),
            ArgumentMatchers.eq(String.class))).thenReturn(configToken);
        TriggerTokenLogServer tokenLogServer = Mockito.mock(TriggerTokenLogServer.class);
        Mockito.when(tokenLogServer.getUserByToken(ArgumentMatchers.eq(TOKEN),
            ArgumentMatchers.eq(TriggerTokenLogServer.TYPE_SYSTEM_BACKUP))).thenReturn(issuer);
        return new DbBackupTriggerController(backupInfoService, systemParametersServer, tokenLogServer);
    }

    private static UserModel user(boolean systemUser) {
        UserModel userModel = new UserModel();
        userModel.setId(systemUser ? "admin-1" : "user-2");
        userModel.setParent(systemUser ? UserModel.SYSTEM_ADMIN : "group-1");
        // systemUser 字段是「系统管理员」开关（1=是），与 parent（权限组）不是一回事
        userModel.setSystemUser(systemUser ? 1 : 0);
        return userModel;
    }

    /**
     * 签发人仍是系统管理员：放行
     */
    @Test
    public void triggerAllowsSystemAdminIssuer() {
        DbBackupTriggerController controller = controller(TOKEN, user(true));
        Assertions.assertDoesNotThrow(() -> controller.trigger(TOKEN, null, null));
    }

    /**
     * 签发人被撤销系统管理权限：拒绝
     */
    @Test
    public void triggerRejectsIssuerWithoutSystemPermission() {
        DbBackupTriggerController controller = controller(TOKEN, user(false));
        IllegalStateException exception = Assertions.assertThrows(IllegalStateException.class,
            () -> controller.trigger(TOKEN, null, null));
        Assertions.assertTrue(exception.getMessage().contains("trigger_execute_permission_denied"), exception.getMessage());
    }

    /**
     * 升级前签发的旧 token（台账无签发人）：保持可用
     */
    @Test
    public void triggerKeepsWorkingForLegacyTokenWithoutIssuer() {
        DbBackupTriggerController controller = controller(TOKEN, null);
        Assertions.assertDoesNotThrow(() -> controller.trigger(TOKEN, null, null));
    }

    /**
     * 签发人被删除后系统参数被清空：拒绝，且不能抛空指针
     */
    @Test
    public void triggerRejectsWhenConfiguredTokenIsCleared() {
        DbBackupTriggerController controller = controller("", user(true));
        IllegalStateException exception = Assertions.assertThrows(IllegalStateException.class,
            () -> controller.trigger(TOKEN, null, null));
        Assertions.assertNotNull(exception.getMessage());
    }

    /**
     * token 不匹配：拒绝
     */
    @Test
    public void triggerRejectsWrongToken() {
        DbBackupTriggerController controller = controller("ffffffffffffffffffffffffffffffff", user(true));
        Assertions.assertThrows(IllegalStateException.class, () -> controller.trigger(TOKEN, null, null));
    }
}
