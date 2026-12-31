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

import org.dromara.jpom.model.enums.BuildReleaseMethod;
import org.dromara.jpom.service.sshproject.SshProjectService;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;

/**
 * SSH 项目引用：发布目标里 method=SSH 项目的目标 id
 *
 * @author jpom
 * @since 2.11.16
 */
@Service
public class SshProjectReferences extends PipelineReferenceTargetProvider {

    private final SshProjectService sshProjectService;

    public SshProjectReferences(SshProjectService sshProjectService) {
        super(BuildReleaseMethod.SshProject.getCode());
        this.sshProjectService = sshProjectService;
    }

    @Override
    public PipelineReferenceKind kind() {
        return PipelineReferenceKind.SSH_PROJECT;
    }

    @Override
    public boolean exists(String id, HttpServletRequest request) {
        return sshProjectService.getByKey(id, request) != null;
    }
}
