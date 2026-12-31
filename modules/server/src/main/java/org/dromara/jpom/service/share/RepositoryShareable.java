/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.share;

import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.model.data.RepositoryModel;
import org.dromara.jpom.service.dblog.RepositoryService;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 仓库资源的共享适配器
 *
 * @author jpom
 */
@Component
public class RepositoryShareable implements ShareableResource {

    /**
     * 仓库资源类型标识
     */
    public static final String SHARE_TYPE = "repository";

    private final RepositoryService repositoryService;

    public RepositoryShareable(RepositoryService repositoryService) {
        this.repositoryService = repositoryService;
    }

    @Override
    public String shareType() {
        return SHARE_TYPE;
    }

    @Override
    public String ownerWorkspaceId(String resourceId) {
        if (StrUtil.isEmpty(resourceId)) {
            return null;
        }
        RepositoryModel repositoryModel = repositoryService.getByKey(resourceId, false);
        return repositoryModel == null ? null : repositoryModel.getWorkspaceId();
    }

    @Override
    public void assertOwner(String resourceId, HttpServletRequest request) {
        // 全局数据要求创建人或系统管理员，普通数据要求归属当前工作空间
        repositoryService.getByKeyAndGlobal(resourceId, request);
    }
}
