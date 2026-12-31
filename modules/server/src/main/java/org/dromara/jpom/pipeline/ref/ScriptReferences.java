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
import org.dromara.jpom.pipeline.hook.PipelineHookDef;
import org.dromara.jpom.pipeline.model.PipelineDefinition;
import org.dromara.jpom.service.script.ScriptServer;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 脚本引用：事件钩子里的 script 类型钩子
 *
 * @author jpom
 * @since 2.11.16
 */
@Service
public class ScriptReferences implements PipelineReferenceProvider {

    private final ScriptServer scriptServer;

    public ScriptReferences(ScriptServer scriptServer) {
        this.scriptServer = scriptServer;
    }

    @Override
    public PipelineReferenceKind kind() {
        return PipelineReferenceKind.SCRIPT;
    }

    @Override
    public Collection<PipelineReference> extract(PipelineDefinition definition) {
        List<PipelineReference> refs = new ArrayList<>();
        if (definition == null || definition.getHooks() == null) {
            return refs;
        }
        for (PipelineHookDef hook : definition.getHooks()) {
            if (hook == null || !StrUtil.equals(hook.getType(), "script") || StrUtil.isBlank(hook.getScriptId())) {
                continue;
            }
            refs.add(new PipelineReference(kind(), hook.getScriptId(), PipelineReferenceMessages.hook(),
                PipelineReference.SCOPE_HOOK, null));
        }
        return refs;
    }

    @Override
    public boolean exists(String id, HttpServletRequest request) {
        return scriptServer.getByKey(id, request) != null;
    }
}
