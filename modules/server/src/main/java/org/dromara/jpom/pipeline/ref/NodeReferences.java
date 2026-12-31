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
import org.dromara.jpom.pipeline.model.PipelineDefinition;
import org.dromara.jpom.pipeline.model.PipelineStageDef;
import org.dromara.jpom.service.node.NodeService;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 节点引用：阶段的 {@code nodeId}（在节点上执行构建/命令）
 *
 * @author jpom
 * @since 2.11.16
 */
@Service
public class NodeReferences implements PipelineReferenceProvider {

    private final NodeService nodeService;

    public NodeReferences(NodeService nodeService) {
        this.nodeService = nodeService;
    }

    @Override
    public PipelineReferenceKind kind() {
        return PipelineReferenceKind.NODE;
    }

    @Override
    public Collection<PipelineReference> extract(PipelineDefinition definition) {
        List<PipelineReference> refs = new ArrayList<>();
        if (definition == null || definition.getStages() == null) {
            return refs;
        }
        for (PipelineStageDef stage : definition.getStages()) {
            if (stage == null) {
                continue;
            }
            Map<String, Object> config = stage.getConfig();
            Object raw = config == null ? null : config.get("nodeId");
            String nodeId = raw == null ? null : String.valueOf(raw);
            if (StrUtil.isBlank(nodeId)) {
                continue;
            }
            refs.add(new PipelineReference(kind(), nodeId, PipelineReferenceMessages.stage(stage.getName()),
                PipelineReference.SCOPE_STAGE, stage.getId()));
        }
        return refs;
    }

    @Override
    public boolean exists(String id, HttpServletRequest request) {
        return nodeService.getByKey(id, request) != null;
    }
}
