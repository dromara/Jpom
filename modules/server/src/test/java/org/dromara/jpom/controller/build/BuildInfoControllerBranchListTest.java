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
import org.dromara.jpom.model.data.RepositoryModel;
import org.dromara.jpom.service.share.RepositoryAccessService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 校验构建分支列表接口：
 * <ol>
 *     <li>仓库解析统一走可见性服务，跨工作空间与不可见仓库必须拒绝</li>
 *     <li>解析结果必须保留原始凭证（fill=false），否则交给 git 插件后认证失败</li>
 * </ol>
 *
 * @author jpom
 */
public class BuildInfoControllerBranchListTest {

    private BuildInfoController createController(RepositoryAccessService repositoryAccessService) {
        TestI18nSupport.init();
        return new BuildInfoController(null, null, null, null, null, null, null, null, null, null, null, null, null,
            repositoryAccessService, null);
    }

    @Test
    public void testRejectForeignRepositoryId() {
        RepositoryAccessService repositoryAccessService = mock(RepositoryAccessService.class);
        MockHttpServletRequest request = new MockHttpServletRequest();
        when(repositoryAccessService.getVisible("foreign-repo", request, false)).thenReturn(null);
        BuildInfoController controller = this.createController(repositoryAccessService);
        assertThrows(IllegalArgumentException.class, () -> controller.branchList("foreign-repo", request));
        verify(repositoryAccessService).getVisible("foreign-repo", request, false);
    }

    /**
     * 当前工作空间（或共享给当前工作空间）的仓库可以解析，确认不破坏正常流程。
     * 使用 SVN 仓库（repoType=1）让业务校验在进入 git 插件前失败，便于断言已越过可见性查询。
     */
    @Test
    public void testWorkspaceRepositoryIdResolvedWithCredentials() {
        RepositoryAccessService repositoryAccessService = mock(RepositoryAccessService.class);
        MockHttpServletRequest request = new MockHttpServletRequest();
        RepositoryModel repositoryModel = new RepositoryModel();
        repositoryModel.setRepoType(1);
        repositoryModel.setPassword("token-value");
        repositoryModel.setRsaPrv("ssh-key-placeholder");
        when(repositoryAccessService.getVisible("own-repo", request, false)).thenReturn(repositoryModel);
        BuildInfoController controller = this.createController(repositoryAccessService);
        assertThrows(IllegalStateException.class, () -> controller.branchList("own-repo", request));
        verify(repositoryAccessService).getVisible("own-repo", request, false);
    }
}
