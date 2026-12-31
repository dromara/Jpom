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
import org.dromara.jpom.service.node.ssh.SshService;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;

/**
 * SSH 条目引用：发布目标里 method=SSH 的目标 id
 *
 * @author jpom
 * @since 2.11.16
 */
@Service
public class SshReferences extends PipelineReferenceTargetProvider {

    private final SshService sshService;

    public SshReferences(SshService sshService) {
        super(BuildReleaseMethod.Ssh.getCode());
        this.sshService = sshService;
    }

    @Override
    public PipelineReferenceKind kind() {
        return PipelineReferenceKind.SSH;
    }

    @Override
    public boolean exists(String id, HttpServletRequest request) {
        return sshService.getByKey(id, request, false) != null;
    }
}
