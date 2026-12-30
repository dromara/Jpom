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
package org.dromara.jpom.service.user;

import cn.hutool.extra.spring.SpringUtil;
import org.dromara.jpom.db.DbExtConfig;
import org.dromara.jpom.db.StorageServiceFactory;
import org.dromara.jpom.model.data.WorkspaceModel;
import org.dromara.jpom.model.user.UserBindWorkspaceModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.service.system.WorkspaceService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.context.MessageSource;
import org.springframework.context.support.GenericApplicationContext;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 能力下发（user-basic-info.capabilities）回归测试。
 * <p>
 * 前端按能力禁用定时执行与触发地址入口，能力数据必须：
 * 超级管理员拥有全部工作空间全部方法；普通用户只含绑定关系中存在的方法；未绑定的工作空间为空列表。
 * </p>
 */
public class UserBindWorkspaceCapabilityTest {

    @BeforeAll
    public static void initContext() {
        DbExtConfig dbExtConfig = Mockito.mock(DbExtConfig.class);
        Mockito.when(dbExtConfig.getMode()).thenReturn(DbExtConfig.Mode.H2);
        StorageServiceFactory.getInstance().setMode(DbExtConfig.Mode.H2);
        MessageSource messageSource = Mockito.mock(MessageSource.class);
        Mockito.when(messageSource.getMessage(Mockito.anyString(), Mockito.any(), Mockito.any(Locale.class)))
            .thenAnswer(invocation -> invocation.getArgument(0));
        GenericApplicationContext applicationContext = new GenericApplicationContext();
        applicationContext.getBeanFactory().registerSingleton("messageSource", messageSource);
        applicationContext.getBeanFactory().registerSingleton("dbExtConfig", dbExtConfig);
        applicationContext.refresh();
        new SpringUtil().setApplicationContext(applicationContext);
    }

    private static WorkspaceModel workspace(String id) {
        WorkspaceModel model = new WorkspaceModel();
        model.setId(id);
        return model;
    }

    private static UserBindWorkspaceModel bind(String userId, String workspaceId) {
        UserBindWorkspaceModel model = new UserBindWorkspaceModel();
        model.setUserId(userId);
        model.setWorkspaceId(workspaceId);
        model.setId(UserBindWorkspaceModel.getId(userId, workspaceId));
        return model;
    }

    @Test
    public void superSystemUserHasAllMethodsOnAllWorkspaces() {
        WorkspaceService workspaceService = Mockito.mock(WorkspaceService.class);
        Mockito.when(workspaceService.list()).thenReturn(Arrays.asList(workspace("DEFAULT"), workspace("WS2")));
        UserBindWorkspaceService service = new UserBindWorkspaceService(workspaceService, Mockito.mock(UserPermissionGroupServer.class));
        UserModel user = new UserModel("sys");
        user.setParent(UserModel.SYSTEM_ADMIN);
        Map<String, List<String>> capabilities = service.capabilities(user);
        Assertions.assertEquals(2, capabilities.size());
        for (List<String> methods : capabilities.values()) {
            for (MethodFeature feature : MethodFeature.values()) {
                if (feature == MethodFeature.NULL) {
                    continue;
                }
                Assertions.assertTrue(methods.contains(feature.name()), feature.name());
            }
        }
    }

    @Test
    public void ordinaryUserOnlyHasBoundMethods() {
        WorkspaceService workspaceService = Mockito.mock(WorkspaceService.class);
        Mockito.when(workspaceService.list()).thenReturn(Arrays.asList(workspace("WS1"), workspace("WS2")));
        UserBindWorkspaceService service = Mockito.spy(new UserBindWorkspaceService(workspaceService, Mockito.mock(UserPermissionGroupServer.class)));
        UserModel user = new UserModel("user-1");
        user.setPermissionGroup("group-1");
        String editId = UserBindWorkspaceModel.getId("group-1", "WS1-EDIT");
        String executeId = UserBindWorkspaceModel.getId("group-1", "WS1-EXECUTE");
        Mockito.doAnswer(invocation -> {
            Collection<String> ids = invocation.getArgument(0);
            List<UserBindWorkspaceModel> result = new ArrayList<>();
            if (ids.contains(editId)) {
                result.add(bind("group-1", "WS1-EDIT"));
            }
            if (ids.contains(executeId)) {
                result.add(bind("group-1", "WS1-EXECUTE"));
            }
            return result;
        }).when(service).listById(ArgumentMatchers.<Collection<String>>any());

        Map<String, List<String>> capabilities = service.capabilities(user);
        Assertions.assertEquals(Arrays.asList("EDIT", "EXECUTE"), capabilities.get("WS1"));
        Assertions.assertTrue(capabilities.get("WS2").isEmpty());
    }

    @Test
    public void nullUserReturnsEmptyCapabilities() {
        WorkspaceService workspaceService = Mockito.mock(WorkspaceService.class);
        UserBindWorkspaceService service = new UserBindWorkspaceService(workspaceService, Mockito.mock(UserPermissionGroupServer.class));
        Assertions.assertTrue(service.capabilities(null).isEmpty());
    }
}
