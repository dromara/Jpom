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
import org.dromara.jpom.pipeline.model.PipelineSource;
import org.dromara.jpom.pipeline.model.PipelineStageDef;
import org.dromara.jpom.service.dblog.RepositoryService;
import org.dromara.jpom.service.share.RepositoryAccessService;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 仓库引用：仓库源的 {@code repoId} 与「节点构建」阶段配置里的 {@code repoId}
 *
 * @author jpom
 * @since 2.11.16
 */
@Service
public class RepositoryReferences implements PipelineReferenceProvider {

    private final RepositoryService repositoryService;
    private final RepositoryAccessService repositoryAccessService;

    public RepositoryReferences(RepositoryService repositoryService,
                               RepositoryAccessService repositoryAccessService) {
        this.repositoryService = repositoryService;
        this.repositoryAccessService = repositoryAccessService;
    }

    @Override
    public PipelineReferenceKind kind() {
        return PipelineReferenceKind.REPOSITORY;
    }

    @Override
    public Collection<PipelineReference> extract(PipelineDefinition definition) {
        List<PipelineReference> refs = new ArrayList<>();
        if (definition == null) {
            return refs;
        }
        if (definition.getSources() != null) {
            for (PipelineSource source : definition.getSources()) {
                if (source == null || StrUtil.isBlank(source.getRepoId())) {
                    continue;
                }
                refs.add(new PipelineReference(kind(), source.getRepoId(),
                    PipelineReferenceMessages.source(source.getId()),
                    PipelineReference.SCOPE_SOURCE, source.getId()));
            }
        }
        if (definition.getStages() != null) {
            for (PipelineStageDef stage : definition.getStages()) {
                if (stage == null) {
                    continue;
                }
                Map<String, Object> config = stage.getConfig();
                Object raw = config == null ? null : config.get("repoId");
                String repoId = raw == null ? null : String.valueOf(raw);
                if (StrUtil.isBlank(repoId)) {
                    continue;
                }
                refs.add(new PipelineReference(kind(), repoId,
                    PipelineReferenceMessages.stage(stage.getName()),
                    PipelineReference.SCOPE_STAGE, stage.getId()));
            }
        }
        return refs;
    }

    @Override
    public boolean exists(String id, HttpServletRequest request) {
        // 共享给当前空间的仓库同样算存在，否则流水线保存/预检会把共享仓库判成「已删除」
        if (request == null) {
            // 无请求上下文（内部/测试调用）时没有空间隔离口径可依，退化为按 id 查
            return repositoryService.getByKey(id, false) != null;
        }
        return repositoryAccessService.getVisible(id, request, false) != null;
    }
}
