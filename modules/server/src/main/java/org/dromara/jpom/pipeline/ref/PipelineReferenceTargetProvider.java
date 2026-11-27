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
import org.dromara.jpom.pipeline.model.PipelineStageType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 发布目标类引用的公共实现
 * <p>
 * 发布阶段的 {@code targets} 是「方式码 + 目标 id」的数组，方式码决定这个 id 指向哪类实体
 * （项目 / SSH / SSH 项目 / 节点分发）。四个子类只声明自己负责的方式码，解析逻辑留在这里，
 * 避免四份几乎相同的 JSON 遍历。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public abstract class PipelineReferenceTargetProvider implements PipelineReferenceProvider {

    private final int method;

    protected PipelineReferenceTargetProvider(int method) {
        this.method = method;
    }

    @Override
    public Collection<PipelineReference> extract(PipelineDefinition definition) {
        List<PipelineReference> refs = new ArrayList<>();
        if (definition == null || definition.getStages() == null) {
            return refs;
        }
        for (PipelineStageDef stage : definition.getStages()) {
            if (stage == null || stage.getType() != PipelineStageType.RELEASE) {
                continue;
            }
            Map<String, Object> config = stage.getConfig();
            Object raw = config == null ? null : config.get("targets");
            if (!(raw instanceof Collection)) {
                continue;
            }
            String where = PipelineReferenceMessages.stage(stage.getName());
            String stageId = stage.getId();
            for (Object item : (Collection<?>) raw) {
                if (!(item instanceof Map)) {
                    continue;
                }
                Map<?, ?> target = (Map<?, ?>) item;
                Integer targetMethod = PipelineReferenceMessages.toInt(target.get("method"));
                if (targetMethod == null || targetMethod != method) {
                    continue;
                }
                String id = target.get("id") == null ? null : String.valueOf(target.get("id"));
                if (StrUtil.isNotBlank(id)) {
                    refs.add(new PipelineReference(this.kind(), id, where,
                        PipelineReference.SCOPE_STAGE, stageId));
                }
            }
        }
        return refs;
    }
}
