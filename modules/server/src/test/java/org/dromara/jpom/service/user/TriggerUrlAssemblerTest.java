/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.user;

import cn.keepbx.jpom.model.BaseIdModel;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.Const;
import org.dromara.jpom.common.ServerConst;
import org.dromara.jpom.common.ServerOpenApi;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.service.ITriggerToken;
import org.dromara.jpom.service.user.UserBindWorkspaceService;
import cn.hutool.extra.spring.SpringUtil;
import org.dromara.jpom.model.user.UserBindWorkspaceModel;
import org.springframework.context.ApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletRequest;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;

/**
 * 触发器统一收口点回归测试。
 * <p>
 * 事故背景：B-041 修「构建 / 脚本 / SSH 命令」三处触发器入口 id 不存在时的 500 空指针时发现，
 * 同一族 10 个入口用了 4 种不同的收口方式（`getByKeyOrThrow` / 服务层断言 / 控制器断言 / 下游断言），
 * 新增第 11 个入口必然再写一套。改为统一走 {@link TriggerUrlAssembler} 后，本测试守住三条不变量：
 * </p>
 * <ol>
 *     <li>查不到一律抛业务异常（全局处理器映射 405），不再把 null 交给调用方；</li>
 *     <li>token 首次生成与重置进同一段代码，且每次都写入审计表（restToken 只调用一次）；</li>
 *     <li>响应 key 与历史逐字一致（构建 4 个地址 + id/token、无 id 的全局 token）——回归时改 key 必须先改测试。</li>
 * </ol>
 *
 * @author jpom
 * @since 2026/11/25
 */
public class TriggerUrlAssemblerTest {

    private static ApplicationContext originalApplicationContext;
    private static boolean applicationContextSaved;

    private final TriggerTokenLogServer tokenLogServer = Mockito.mock(TriggerTokenLogServer.class);

    private final TriggerUrlAssembler assembler = new TriggerUrlAssembler(tokenLogServer);

    /**
     * 签发闸门需要「当前登录用户」：这里用超级管理员账号（系统管理员对功能权限豁免），
     * 让测试聚焦在 token 生成/重置/地址装配本身；权限拒绝路径由调度闸门的纯判定用例覆盖。
     */
    @BeforeEach
    public void setUpUser() {
        UserModel userModel = new UserModel();
        userModel.setId("user-1");
        userModel.setParent(UserModel.SYSTEM_ADMIN);
        BaseServerController.resetInfo(userModel);
    }

    @AfterEach
    public void clearUser() {
        BaseServerController.removeAll();
        restoreApplicationContext();
    }

    /**
     * 单测里替换 SpringUtil 的静态容器，必须在 {@code @AfterEach} 还原，否则会污染其它用例
     */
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

    private MockHttpServletRequest request() {
        return new MockHttpServletRequest("POST", "/build/trigger/url");
    }

    /**
     * 查不到数据必须抛业务异常（响应 405），不得返回 null 让调用方解引用
     */
    @Test
    public void requireShouldThrowWhenMissing() {
        IllegalArgumentException exception = Assertions.assertThrows(IllegalArgumentException.class,
            () -> assembler.require(() -> null, "没有对应数据"));
        Assertions.assertEquals("没有对应数据", exception.getMessage());
    }

    /**
     * 构建触发器：key 集合与历史逐字一致，token 首次生成时落审计表并写回实体
     */
    @Test
    public void issueShouldKeepBuildResponseKeys() {
        Mockito.when(tokenLogServer.restToken(ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any()))
            .thenReturn("tk-new");
        FakeTokenService service = new FakeTokenService("BUILD_INFO");

        Map<String, String> map = assembler.issue(service, "build-1", null, "",
            "user-1", buildUrls(), request());

        Assertions.assertEquals("tk-new", map.get("token"));
        Assertions.assertEquals("build-1", map.get("id"));
        Assertions.assertEquals("/api/build2/build-1/tk-new", map.get("triggerBuildUrl"));
        Assertions.assertEquals("/api/build_batch", map.get("batchTriggerBuildUrl"));
        Assertions.assertEquals("/api/build_status", map.get("batchBuildStatusUrl"));
        Assertions.assertEquals("/api/build_log", map.get("buildLogUrl"));
        Assertions.assertEquals(
            Arrays.asList("triggerBuildUrl", "batchTriggerBuildUrl", "batchBuildStatusUrl", "buildLogUrl", "id", "token"),
            new ArrayList<>(map.keySet()));
        // token 写回只发生一次，且写回的值与响应一致
        Assertions.assertEquals(1, service.writeCount);
        Assertions.assertEquals("tk-new", service.lastWrittenToken);
        Mockito.verify(tokenLogServer, Mockito.times(1))
            .restToken(ArgumentMatchers.isNull(), ArgumentMatchers.eq("BUILD_INFO"), ArgumentMatchers.eq("build-1"),
                ArgumentMatchers.eq("user-1"), ArgumentMatchers.eq(Const.WORKSPACE_DEFAULT_ID));
    }

    /**
     * 已有 token 且不重置：不得生成新 token（否则用户已配好的地址会失效）
     */
    @Test
    public void issueShouldReuseTokenWithoutReset() {
        FakeTokenService service = new FakeTokenService("BUILD_INFO");
        Map<String, String> map = assembler.issue(service, "build-1", "tk-old", "",
            "user-1", buildUrls(), request());

        Assertions.assertEquals("tk-old", map.get("token"));
        Assertions.assertEquals("/api/build2/build-1/tk-old", map.get("triggerBuildUrl"));
        Assertions.assertEquals(0, service.writeCount);
        Mockito.verify(tokenLogServer, Mockito.never())
            .restToken(ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any());
    }

    /**
     * 重置：必须重新生成并写回
     */
    @Test
    public void issueShouldResetTokenWhenRestNotEmpty() {
        Mockito.when(tokenLogServer.restToken(ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any()))
            .thenReturn("tk-reset");
        FakeTokenService service = new FakeTokenService("BUILD_INFO");
        Map<String, String> map = assembler.issue(service, "build-1", "tk-old", "rest",
            "user-1", buildUrls(), request());

        Assertions.assertEquals("tk-reset", map.get("token"));
        Assertions.assertEquals(1, service.writeCount);
        Mockito.verify(tokenLogServer, Mockito.times(1))
            .restToken(ArgumentMatchers.eq("tk-old"), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any());
    }

    /**
     * 文件存储：别名地址只有配置了别名才输出（历史行为，不能因为统一收口点而多出空地址）
     */
    @Test
    public void issueShouldSkipAliasUrlWhenAliasEmpty() {
        Mockito.when(tokenLogServer.restToken(ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any()))
            .thenReturn("tk-store");
        FakeTokenService service = new FakeTokenService("FILE_STORAGE");
        TriggerUrls urls = TriggerUrls.builder()
            .add("triggerDownloadUrl", ServerOpenApi.FILE_STORAGE_DOWNLOAD)
            .addAlias("triggerAliasDownloadUrl", ServerOpenApi.FILE_STORAGE_DOWNLOAD)
            .build();

        Map<String, String> noAlias = assembler.issue(service, "store-1", "tk-store", "", "user-1", urls, request(), null);
        Assertions.assertEquals("/api/file-storage/download/store-1/tk-store", noAlias.get("triggerDownloadUrl"));
        Assertions.assertFalse(noAlias.containsKey("triggerAliasDownloadUrl"));

        Map<String, String> withAlias = assembler.issue(service, "store-1", "tk-store", "", "user-1", urls, request(), "alias-1");
        Assertions.assertEquals("/api/file-storage/download/alias-1/tk-store", withAlias.get("triggerAliasDownloadUrl"));
    }

    /**
     * 系统备份这类全局 token：没有实体 id，响应只有地址与 token
     */
    @Test
    public void issueGlobalShouldNotEmitDataId() {
        ArrayList<String> saved = new ArrayList<>();
        Map<String, String> map = assembler.issueGlobal(null, "", saved::add,
            TriggerUrls.builder().add("triggerUrl", ServerOpenApi.BACKUP_TRIGGER_URL).withoutDataId().build(), request());

        Assertions.assertEquals(1, saved.size());
        Assertions.assertEquals(saved.get(0), map.get("token"));
        Assertions.assertFalse(map.containsKey("id"));
        Assertions.assertEquals("/api/backup-db/" + saved.get(0), map.get("triggerUrl"));

        // 已有 token 且不重置：不再调用 saver
        ArrayList<String> saved2 = new ArrayList<>();
        assembler.issueGlobal("tk-exists", "", saved2::add,
            TriggerUrls.builder().add("triggerUrl", ServerOpenApi.BACKUP_TRIGGER_URL).withoutDataId().build(), request());
        Assertions.assertTrue(saved2.isEmpty());
    }

    /**
     * 执行端二次校验：系统级数据（无工作空间）只认系统管理员，普通用户必须被拒
     */
    @Test
    public void requireExecutePermissionRejectsOrdinaryUserForSystemLevelData() {
        UserModel ordinary = new UserModel();
        ordinary.setId("user-2");
        BaseServerController.resetInfo(ordinary);
        FakeTokenService service = new FakeTokenService("SYSTEM_BACKUP");
        IllegalStateException exception = Assertions.assertThrows(IllegalStateException.class,
            () -> assembler.requireExecutePermission(service, "backup-1", "tk-1", ordinary, request()));
        Assertions.assertTrue(exception.getMessage().contains("服务端管理权限") || exception.getMessage().contains("server"),
            exception.getMessage());
    }

    /**
     * 超级管理员对功能权限豁免：执行端二次校验直接放行
     */
    @Test
    public void requireExecutePermissionAllowsSuperSystemUser() {
        UserModel superUser = new UserModel();
        superUser.setParent(UserModel.SYSTEM_ADMIN);
        Assertions.assertDoesNotThrow(() -> assembler.requireExecutePermission(new FakeTokenService("SYSTEM_BACKUP"), "backup-1", "tk-1", superUser, request()));
    }

    /**
     * 声明 NULL 的类型不做执行端二次校验（否则普通用户下载地址会被误拒）
     */
    @Test
    public void requireExecutePermissionSkipsNullMethodType() {
        UserModel ordinary = new UserModel();
        ordinary.setId("user-2");
        BaseServerController.resetInfo(ordinary);
        Assertions.assertDoesNotThrow(() -> assembler.requireExecutePermission(new NullMethodTokenService(), "store-1", "tk-1", ordinary, request()));
    }

    /**
     * 系统级触发器地址（系统备份）：普通用户签发必须被拒
     */
    @Test
    public void issueGlobalRejectsOrdinaryUser() {
        UserModel ordinary = new UserModel();
        ordinary.setId("user-2");
        BaseServerController.resetInfo(ordinary);
        ArrayList<String> saved = new ArrayList<>();
        IllegalStateException exception = Assertions.assertThrows(IllegalStateException.class,
            () -> assembler.issueGlobal(null, "", saved::add,
                TriggerUrls.builder().add("triggerUrl", ServerOpenApi.BACKUP_TRIGGER_URL).withoutDataId().build(), request()));
        Assertions.assertFalse(exception.getMessage().isEmpty());
        Assertions.assertTrue(saved.isEmpty());
    }

    /**
     * 只读写数据的触发器（文件存储/静态存储/环境变量）声明 NULL 时必须零校验，
     * 否则会误伤既有「普通用户取下载地址」的用法
     */
    @Test
    public void issueShouldSkipPermissionCheckForNullMethodType() {
        BaseServerController.removeAll();
        Mockito.when(tokenLogServer.restToken(ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any()))
            .thenReturn("tk-store");
        NullMethodTokenService service = new NullMethodTokenService();
        Map<String, String> map = assembler.issue(service, "store-1", null, "", "user-1",
            TriggerUrls.builder().add("triggerDownloadUrl", ServerOpenApi.FILE_STORAGE_DOWNLOAD).build(), request());
        Assertions.assertEquals("tk-store", map.get("token"));
    }

    /**
     * 签发闸门：非超管用户在工作空间没有 EXECUTE 时必须被拒（删掉 issue 首行闸门后本条会失败）
     */
    @Test
    public void issueShouldRejectWhenWorkspaceExecuteMissing() {
        UserModel ordinary = new UserModel();
        ordinary.setId("user-2");
        ordinary.setParent("group-1");
        BaseServerController.resetInfo(ordinary);
        mockPermissionChecker(false);
        FakeTokenService service = new FakeTokenService("BUILD_INFO");
        IllegalStateException exception = Assertions.assertThrows(IllegalStateException.class,
            () -> assembler.issue(service, "build-1", null, "", "user-2", buildUrls(), request()));
        Assertions.assertTrue(exception.getMessage().contains("no workspace execute"), exception.getMessage());
    }

    /**
     * 签发闸门：工作空间有 EXECUTE 时放行，并把「签发授权空间」写进 token 台账
     */
    @Test
    public void issueShouldPersistAuthorizedWorkspace() {
        UserModel ordinary = new UserModel();
        ordinary.setId("user-2");
        ordinary.setParent("group-1");
        BaseServerController.resetInfo(ordinary);
        mockPermissionChecker(true);
        Mockito.when(tokenLogServer.restToken(ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(),
            ArgumentMatchers.any(), ArgumentMatchers.any())).thenReturn("tk-new");
        FakeTokenService service = new FakeTokenService("BUILD_INFO");

        Map<String, String> map = assembler.issue(service, "build-1", null, "", "user-2", buildUrls(), request());

        Assertions.assertEquals("tk-new", map.get("token"));
        Mockito.verify(tokenLogServer).restToken(ArgumentMatchers.isNull(), ArgumentMatchers.eq("BUILD_INFO"),
            ArgumentMatchers.eq("build-1"), ArgumentMatchers.eq("user-2"),
            ArgumentMatchers.eq(Const.WORKSPACE_DEFAULT_ID));
    }

    /**
     * 执行端 GLOBAL 数据：按签发时记录的授权空间复核，调用方改 workspaceId 参数不能改变判定结果
     */
    @Test
    public void executeShouldUseIssuedWorkspaceInsteadOfRequestParameter() {
        UserModel ordinary = new UserModel();
        ordinary.setId("user-2");
        ordinary.setParent("group-1");
        BaseServerController.resetInfo(ordinary);
        Mockito.when(tokenLogServer.getWorkspaceIdByToken("tk-1", "SCRIPT")).thenReturn("WS-A");
        ApplicationContext context = mockPermissionChecker(true);
        MockHttpServletRequest request = request();
        // 调用方尝试把 workspaceId 改成自己仍有权限的空间
        request.setParameter(Const.WORKSPACE_ID_REQ_HEADER, "WS-B");

        GlobalTokenService service = new GlobalTokenService();
        Assertions.assertDoesNotThrow(() -> assembler.requireExecutePermission(service, "script-1", "tk-1", ordinary, request));

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(context.getBean(UserBindWorkspaceService.class), Mockito.atLeastOnce()).checkPermission(
            ArgumentMatchers.any(), captor.capture());
        Assertions.assertEquals("WS-A-EXECUTE", captor.getValue());
    }

    /**
     * 执行端：签发人撤销 EXECUTE 后旧地址必须被拒，且提示是执行端文案
     */
    @Test
    public void executeShouldRejectAfterPermissionRevoked() {
        UserModel ordinary = new UserModel();
        ordinary.setId("user-2");
        ordinary.setParent("group-1");
        BaseServerController.resetInfo(ordinary);
        Mockito.when(tokenLogServer.getWorkspaceIdByToken("tk-1", "SCRIPT")).thenReturn("WS-A");
        mockPermissionChecker(false);
        GlobalTokenService service = new GlobalTokenService();
        IllegalStateException exception = Assertions.assertThrows(IllegalStateException.class,
            () -> assembler.requireExecutePermission(service, "script-1", "tk-1", ordinary, request()));
        Assertions.assertTrue(exception.getMessage().contains("no workspace execute"), exception.getMessage());
    }

    private ApplicationContext mockPermissionChecker(boolean allowed) {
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
        // Hutool 5.8 的 SpringUtil#setApplicationContext 是实例方法，单测里通过静态字段注入替身容器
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
        return context;
    }

    /**
     * GLOBAL 工作空间的数据服务替身：triggerWorkspaceId 返回 GLOBAL
     */
    private static final class GlobalTokenService extends FakeTokenService {
        GlobalTokenService() {
            super("SCRIPT");
        }

        @Override
        public String triggerWorkspaceId(String dataId) {
            return ServerConst.WORKSPACE_GLOBAL;
        }
    }

    private TriggerUrls buildUrls() {
        return TriggerUrls.builder()
            .add("triggerBuildUrl", ServerOpenApi.BUILD_TRIGGER_BUILD2)
            .add("batchTriggerBuildUrl", ServerOpenApi.BUILD_TRIGGER_BUILD_BATCH)
            .add("batchBuildStatusUrl", ServerOpenApi.BUILD_TRIGGER_STATUS)
            .add("buildLogUrl", ServerOpenApi.BUILD_TRIGGER_LOG)
            .build();
    }

    /**
     * 声明「不需要执行权限」的触发器服务替身（文件存储/静态存储/环境变量一类）
     */
    private static final class NullMethodTokenService implements ITriggerToken {
        @Override
        public String typeName() {
            return "FILE_STORAGE";
        }

        @Override
        public String getDataDesc() {
            return "file storage";
        }

        @Override
        public boolean exists(String dataId) {
            return true;
        }

        @Override
        public BaseIdModel getByKey(String keyValue) {
            return null;
        }

        @Override
        public MethodFeature triggerIssueMethod() {
            return MethodFeature.NULL;
        }

        @Override
        public void updateTriggerToken(String id, String triggerToken) {
        }
    }

    /**
     * 记录 token 写回的服务替身
     */
    private static class FakeTokenService implements ITriggerToken {
        private final String type;
        private int writeCount;
        private String lastWrittenToken;

        private FakeTokenService(String type) {
            this.type = type;
        }

        @Override
        public String typeName() {
            return type;
        }

        @Override
        public String getDataDesc() {
            return type;
        }

        @Override
        public boolean exists(String dataId) {
            return true;
        }

        @Override
        public BaseIdModel getByKey(String keyValue) {
            return null;
        }

        @Override
        public void updateTriggerToken(String id, String triggerToken) {
            this.writeCount++;
            this.lastWrittenToken = triggerToken;
        }
    }
}
