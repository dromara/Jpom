/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.controller.build;

import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.configuration.BuildExtConfig;
import org.dromara.jpom.model.data.BuildInfoModel;
import org.dromara.jpom.model.data.RepositoryModel;
import org.dromara.jpom.model.enums.BuildMode;
import org.dromara.jpom.service.dblog.BuildInfoService;
import org.dromara.jpom.service.share.RepositoryAccessService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import jakarta.servlet.http.HttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 容器安装的服务端不能使用本地构建：保存入口的服务端校验
 * <p>
 * 前端只在向导里把「本地构建」单选置灰，默认值与接口直传仍可能带 {@code buildMode=0}；
 * 服务端必须拒绝新建或从其它构建方式切到本地构建，同时保留存量本地构建的兼容（边界：只读旧数据不改方式）。
 * </p>
 *
 * @author jpom
 */
public class BuildInfoControllerDockerLocalBuildTest {

    private static final String REPO_ID = "repo-1";
    private static final String BUILD_ID = "build-1";
    private static final String EXPECTED_KEY = "i18n.container_local_build_unsupported.7c1e";

    private MockHttpServletRequest request;
    private BuildInfoService buildInfoService;
    private RepositoryAccessService repositoryAccessService;

    @BeforeEach
    public void setUp() {
        TestI18nSupport.init();
        request = new MockHttpServletRequest();
        buildInfoService = mock(BuildInfoService.class);
        repositoryAccessService = mock(RepositoryAccessService.class);
        RepositoryModel repositoryModel = new RepositoryModel();
        // SVN 分支：不需要再走 GIT 分支校验
        repositoryModel.setRepoType(1);
        when(repositoryAccessService.getVisible(REPO_ID, request, true)).thenReturn(repositoryModel);
    }

    private BuildInfoController createController(boolean inDocker) {
        return new BuildInfoController(null, null, null, buildInfoService, null, null, null, null,
            mock(BuildExtConfig.class), null, null, null, null, repositoryAccessService, null) {
            @Override
            protected boolean inDocker() {
                return inDocker;
            }
        };
    }

    private void doUpdate(BuildInfoController controller, String id, int buildMode) {
        controller.updateBuild(id, "build-name", REPO_ID, "target", "echo ok", 0,
            null, null, null, null, null, null, buildMode, null, null, null, null, request);
    }

    /**
     * 反证：容器部署新建本地构建必须被拒（改回无校验实现时这里不会抛异常）
     */
    @Test
    public void testDockerRejectsNewLocalBuild() {
        BuildInfoController controller = createController(true);
        IllegalStateException error = assertThrows(IllegalStateException.class,
            () -> doUpdate(controller, "", BuildMode.Local.getCode()));
        assertTrue(error.getMessage().contains(EXPECTED_KEY), error.getMessage());
        verify(buildInfoService, never()).insert(any(BuildInfoModel.class));
    }

    /**
     * 容器部署下，存量本地构建仍可编辑保存（向下兼容）
     */
    @Test
    public void testDockerKeepsExistingLocalBuildEditable() {
        BuildInfoModel existing = new BuildInfoModel();
        existing.setId(BUILD_ID);
        existing.setBuildMode(BuildMode.Local.getCode());
        when(buildInfoService.getByKey(BUILD_ID, request)).thenReturn(existing);
        BuildInfoController controller = createController(true);
        controller.updateBuild(BUILD_ID, "build-name", REPO_ID, "target", "echo ok", 0,
            null, null, null, null, null, null, BuildMode.Local.getCode(), null, null, null, null, request);
        verify(buildInfoService).updateById(eq(existing), eq((HttpServletRequest) request));
    }

    /**
     * 容器部署下，已有容器构建不允许改成本地构建
     */
    @Test
    public void testDockerRejectsSwitchingToLocalBuild() {
        BuildInfoModel existing = new BuildInfoModel();
        existing.setId(BUILD_ID);
        existing.setBuildMode(BuildMode.Container.getCode());
        when(buildInfoService.getByKey(BUILD_ID, request)).thenReturn(existing);
        BuildInfoController controller = createController(true);
        IllegalStateException error = assertThrows(IllegalStateException.class,
            () -> doUpdate(controller, BUILD_ID, BuildMode.Local.getCode()));
        assertTrue(error.getMessage().contains(EXPECTED_KEY), error.getMessage());
        verify(buildInfoService, never()).updateById(any(BuildInfoModel.class), any(HttpServletRequest.class));
    }

    /**
     * 非容器部署保持原行为：新建本地构建照常保存
     */
    @Test
    public void testNonDockerAllowsNewLocalBuild() {
        BuildInfoController controller = createController(false);
        controller.updateBuild("", "build-name", REPO_ID, "target", "echo ok", 0,
            null, null, null, null, null, null, BuildMode.Local.getCode(), null, null, null, null, request);
        verify(buildInfoService).insert(any(BuildInfoModel.class));
    }

    /**
     * 非容器部署，更新已存在的本地构建照常保存
     */
    @Test
    public void testNonDockerKeepsExistingLocalBuildEditable() {
        BuildInfoModel existing = new BuildInfoModel();
        existing.setId(BUILD_ID);
        existing.setBuildMode(BuildMode.Local.getCode());
        when(buildInfoService.getByKey(BUILD_ID, request)).thenReturn(existing);
        BuildInfoController controller = createController(false);
        controller.updateBuild(BUILD_ID, "build-name", REPO_ID, "target", "echo ok", 0,
            null, null, null, null, null, null, BuildMode.Local.getCode(), null, null, null, null, request);
        verify(buildInfoService).updateById(eq(existing), eq(request));
    }
}