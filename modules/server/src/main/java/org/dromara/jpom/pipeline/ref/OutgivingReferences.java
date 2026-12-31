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
import org.dromara.jpom.service.outgiving.OutGivingServer;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 节点分发引用：发布目标里 method=节点分发的目标 id
 *
 * @author jpom
 * @since 2.11.16
 */
@Service
public class OutgivingReferences extends PipelineReferenceTargetProvider {

    private final OutGivingServer outGivingServer;

    public OutgivingReferences(OutGivingServer outGivingServer) {
        super(BuildReleaseMethod.Outgiving.getCode());
        this.outGivingServer = outGivingServer;
    }

    @Override
    public PipelineReferenceKind kind() {
        return PipelineReferenceKind.OUTGIVING;
    }

    @Override
    public boolean exists(String id, HttpServletRequest request) {
        return outGivingServer.getByKey(id, request) != null;
    }
}
