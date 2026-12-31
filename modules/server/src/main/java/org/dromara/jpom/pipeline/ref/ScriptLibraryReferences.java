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
import org.dromara.jpom.func.assets.server.ScriptLibraryServer;
import org.dromara.jpom.pipeline.model.PipelineDefinition;
import org.dromara.jpom.pipeline.model.PipelineStageDef;
import org.dromara.jpom.pipeline.model.PipelineStageType;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 脚本库引用：通知阶段的 {@code scripts}（每条脚本库条目就是一个通知渠道）
 *
 * @author jpom
 * @since 2.11.16
 */
@Service
public class ScriptLibraryReferences implements PipelineReferenceProvider {

    private final ScriptLibraryServer scriptLibraryServer;

    public ScriptLibraryReferences(ScriptLibraryServer scriptLibraryServer) {
        this.scriptLibraryServer = scriptLibraryServer;
    }

    @Override
    public PipelineReferenceKind kind() {
        return PipelineReferenceKind.SCRIPT_LIBRARY;
    }

    @Override
    public Collection<PipelineReference> extract(PipelineDefinition definition) {
        List<PipelineReference> refs = new ArrayList<>();
        if (definition == null || definition.getStages() == null) {
            return refs;
        }
        for (PipelineStageDef stage : definition.getStages()) {
            if (stage == null || stage.getType() != PipelineStageType.NOTIFY) {
                continue;
            }
            Map<String, Object> config = stage.getConfig();
            Object raw = config == null ? null : config.get("scripts");
            if (!(raw instanceof Collection)) {
                continue;
            }
            String where = PipelineReferenceMessages.stage(stage.getName());
            for (Object item : (Collection<?>) raw) {
                String id = item == null ? null : String.valueOf(item);
                if (StrUtil.isNotBlank(id)) {
                    refs.add(new PipelineReference(kind(), id, where,
                        PipelineReference.SCOPE_STAGE, stage.getId()));
                }
            }
        }
        return refs;
    }

    @Override
    public boolean exists(String id, HttpServletRequest request) {
        return scriptLibraryServer.getByKey(id, false) != null;
    }
}
