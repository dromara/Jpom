/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.ref;

import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.model.enums.BuildReleaseMethod;
import org.dromara.jpom.service.node.ProjectInfoCacheService;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 项目引用：发布目标里 method=项目的 {@code nodeId:projectId}
 *
 * @author jpom
 * @since 2.11.16
 */
@Service
public class ProjectReferences extends PipelineReferenceTargetProvider {

    private final ProjectInfoCacheService projectInfoCacheService;

    public ProjectReferences(ProjectInfoCacheService projectInfoCacheService) {
        super(BuildReleaseMethod.Project.getCode());
        this.projectInfoCacheService = projectInfoCacheService;
    }

    @Override
    public PipelineReferenceKind kind() {
        return PipelineReferenceKind.PROJECT;
    }

    @Override
    public boolean exists(String id, HttpServletRequest request) {
        // 项目在节点上，目标 id 由前端拼成 nodeId:projectId，这里按第一个冒号切分
        int index = StrUtil.indexOf(id, ':');
        if (index <= 0 || index >= id.length() - 1) {
            return false;
        }
        String nodeId = StrUtil.subPre(id, index);
        String projectId = StrUtil.subSuf(id, index + 1);
        return projectInfoCacheService.exists(projectInfoCacheService.getCheckUserWorkspace(request), nodeId, projectId);
    }
}
