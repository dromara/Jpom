/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.common;

import cn.hutool.extra.spring.SpringUtil;
import org.dromara.jpom.model.user.UserBindWorkspaceModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.user.UserBindWorkspaceService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.context.ApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;

import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Field;

/**
 * 定时执行闸门判定
 * <p>
 * 语义：EDIT 负责编写，EXECUTE 负责「让它自己跑」。表达式规范化后一致时不校验（EDIT 用户改正文不受影响），
 * 关闭定时（有 → 无）也不校验（降低风险方向），只有「从无到有」与「换成另一个表达式」需要执行权限。
 * </p>
 */
public class ScheduledExecutionGateTest {

    private static ApplicationContext originalApplicationContext;
    private static boolean applicationContextSaved;

    @AfterEach
    public void clearUser() {
        BaseServerController.removeAll();
        restoreApplicationContext();
    }

    /**
     * 闸门本身必须能拒：非超管用户在工作空间没有 EXECUTE 时，从无到有开启定时必须抛错。
     * 只断言纯判定函数的用例无法发现「调用点被删掉」，本条覆盖到真实方法。
     */
    @Test
    public void requireExecuteForScheduledExecutionRejectsOrdinaryUser() {
        UserModel ordinary = new UserModel();
        ordinary.setId("user-2");
        ordinary.setParent("group-1");
        BaseServerController.resetInfo(ordinary);
        injectPermissionChecker(false);
        GateProbe probe = new GateProbe();
        IllegalStateException exception = Assertions.assertThrows(IllegalStateException.class,
            () -> probe.gate(new MockHttpServletRequest(), "0 0 1 * * ?", null));
        Assertions.assertTrue(exception.getMessage().contains("no workspace execute"), exception.getMessage());
    }

    /**
     * 超级管理员豁免：同样的入参不抛错
     */
    @Test
    public void requireExecuteForScheduledExecutionAllowsSuperSystemUser() {
        UserModel superUser = new UserModel();
        superUser.setId("sys");
        superUser.setParent(UserModel.SYSTEM_ADMIN);
        BaseServerController.resetInfo(superUser);
        injectPermissionChecker(false);
        GateProbe probe = new GateProbe();
        Assertions.assertDoesNotThrow(() -> probe.gate(new MockHttpServletRequest(), "0 0 1 * * ?", null));
    }

    /**
     * 表达式未变时完全不校验（不依赖任何权限上下文）
     */
    @Test
    public void requireExecuteForScheduledExecutionSkipsUnchangedCron() {
        BaseServerController.removeAll();
        GateProbe probe = new GateProbe();
        Assertions.assertDoesNotThrow(() -> probe.gate(new MockHttpServletRequest(), "0 0 1 * * ?", "0 0 1 * * ?"));
        Assertions.assertDoesNotThrow(() -> probe.gate(new MockHttpServletRequest(), null, "0 0 1 * * ?"));
    }

    /**
     * 已定时/已启用触发器的数据：修改可执行内容时，没有 EXECUTE 的普通用户必须被拒
     */
    @Test
    public void requireExecuteForAutoRunnableContentRejectsOrdinaryUser() {
        UserModel ordinary = new UserModel();
        ordinary.setId("user-2");
        ordinary.setParent("group-1");
        BaseServerController.resetInfo(ordinary);
        injectPermissionChecker(false);
        GateProbe probe = new GateProbe();
        IllegalStateException exception = Assertions.assertThrows(IllegalStateException.class,
            () -> probe.contentGate(new MockHttpServletRequest(), true, true));
        Assertions.assertTrue(exception.getMessage().contains("no workspace execute"), exception.getMessage());
    }

    /**
     * 超级管理员豁免
     */
    @Test
    public void requireExecuteForAutoRunnableContentAllowsSuperSystemUser() {
        UserModel superUser = new UserModel();
        superUser.setId("sys");
        superUser.setParent(UserModel.SYSTEM_ADMIN);
        BaseServerController.resetInfo(superUser);
        injectPermissionChecker(false);
        GateProbe probe = new GateProbe();
        Assertions.assertDoesNotThrow(() -> probe.contentGate(new MockHttpServletRequest(), true, true));
    }

    /**
     * 内容未变或本就没有自动执行路径时不校验（EDIT 用户改名称/描述不受影响）
     */
    @Test
    public void requireExecuteForAutoRunnableContentSkipsUnchangedOrNotAuto() {
        BaseServerController.removeAll();
        GateProbe probe = new GateProbe();
        Assertions.assertDoesNotThrow(() -> probe.contentGate(new MockHttpServletRequest(), true, false));
        Assertions.assertDoesNotThrow(() -> probe.contentGate(new MockHttpServletRequest(), false, true));
    }

    private static void injectPermissionChecker(boolean allowed) {
        UserBindWorkspaceService workspaceService = Mockito.mock(UserBindWorkspaceService.class);
        Mockito.when(workspaceService.checkPermission(ArgumentMatchers.any(), ArgumentMatchers.any()))
            .thenAnswer(invocation -> UserBindWorkspaceModel.PermissionResult.builder()
                .state(allowed
                    ? UserBindWorkspaceModel.PermissionResultEnum.SUCCESS
                    : UserBindWorkspaceModel.PermissionResultEnum.FAIL)
                .msg(allowed ? null : "no workspace execute")
                .build());
        ApplicationContext context = Mockito.mock(ApplicationContext.class);
        Mockito.when(context.getBean(UserBindWorkspaceService.class)).thenReturn(workspaceService);
        applyApplicationContext(context);
    }

    /**
     * 单测里替换 SpringUtil 的静态容器，必须在 {@code @AfterEach} 还原，否则会污染其它用例
     */
    private static void applyApplicationContext(ApplicationContext context) {
        try {
            Field field = SpringUtil.class.getDeclaredField("applicationContext");
            field.setAccessible(true);
            if (!applicationContextSaved) {
                originalApplicationContext = (ApplicationContext) field.get(null);
                applicationContextSaved = true;
            }
            field.set(null, context);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void restoreApplicationContext() {
        if (!applicationContextSaved) {
            return;
        }
        try {
            Field field = SpringUtil.class.getDeclaredField("applicationContext");
            field.setAccessible(true);
            field.set(null, originalApplicationContext);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        } finally {
            applicationContextSaved = false;
        }
    }

    /**
     * 暴露 protected 闸门方法
     */
    private static class GateProbe extends BaseServerController {
        private void gate(HttpServletRequest request, String incomingCron, String currentCron) {
            this.requireExecuteForScheduledExecution(request, incomingCron, currentCron);
        }

        private void contentGate(HttpServletRequest request, boolean autoRunnable, boolean contentChanged) {
            this.requireExecuteForAutoRunnableContent(request, autoRunnable, contentChanged);
        }
    }

    @Test
    public void emptyToEmptyIsNotChanged() {
        Assertions.assertFalse(BaseServerController.isScheduledExecutionChanged(null, null));
        Assertions.assertFalse(BaseServerController.isScheduledExecutionChanged("", ""));
        Assertions.assertFalse(BaseServerController.isScheduledExecutionChanged(null, ""));
        Assertions.assertFalse(BaseServerController.isScheduledExecutionChanged("   ", null));
    }

    @Test
    public void enabledToDisabledIsNotChanged() {
        Assertions.assertFalse(BaseServerController.isScheduledExecutionChanged(null, "0 0 1 * * ?"));
        Assertions.assertFalse(BaseServerController.isScheduledExecutionChanged("", "0 0 1 * * ?"));
        // ! 前缀是关闭语义
        Assertions.assertFalse(BaseServerController.isScheduledExecutionChanged("!0 0 1 * * ?", "0 0 1 * * ?"));
    }

    @Test
    public void sameCronIsNotChanged() {
        Assertions.assertFalse(BaseServerController.isScheduledExecutionChanged("0 0 1 * * ?", "0 0 1 * * ?"));
    }

    @Test
    public void disabledToEnabledRequiresExecute() {
        Assertions.assertTrue(BaseServerController.isScheduledExecutionChanged("0 0 1 * * ?", null));
        Assertions.assertTrue(BaseServerController.isScheduledExecutionChanged("0 0 1 * * ?", ""));
    }

    @Test
    public void changedCronRequiresExecute() {
        Assertions.assertTrue(BaseServerController.isScheduledExecutionChanged("0 0 2 * * ?", "0 0 1 * * ?"));
    }
}
