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

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.pipeline.model.PipelineDefinition;
import org.dromara.jpom.pipeline.model.PipelineInfoModel;
import org.dromara.jpom.pipeline.service.PipelineInfoService;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 流水线引用完整性检查
 * <p>
 * 两个方向都要守：删除被引用的实体前拦住（否则流水线留下悬空 id，界面只剩「无效的仓库信息」这类不可操作的报错），
 * 保存流水线时校验引用还在（否则任意 id 都能存进配置，运行到一半才发现）。
 * 引用类型与提取方式由 {@link PipelineReferenceProvider} 实现类提供，这里只做遍历与提示组装。
 * </p>
 * <p>
 * 作用域固定为「当前工作空间 + 全局」，与流水线列表、仓库/脚本等实体的既有可见口径一致；系统级删除（无工作空间
 * 上下文）则扫全部流水线，避免漏掉其它空间的引用。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
@Slf4j
@Service
public class PipelineReferenceFinder {

    private final PipelineInfoService pipelineInfoService;

    private final Map<PipelineReferenceKind, PipelineReferenceProvider> providers;

    public PipelineReferenceFinder(PipelineInfoService pipelineInfoService, List<PipelineReferenceProvider> providerList) {
        this.pipelineInfoService = pipelineInfoService;
        Map<PipelineReferenceKind, PipelineReferenceProvider> map = new EnumMap<>(PipelineReferenceKind.class);
        if (providerList != null) {
            for (PipelineReferenceProvider provider : providerList) {
                map.put(provider.kind(), provider);
            }
        }
        this.providers = Collections.unmodifiableMap(map);
    }

    /**
     * 查询引用某个实体的流水线名
     *
     * @param kind    实体类型
     * @param id      实体 id
     * @param request 请求（工作空间；null 表示不限空间）
     * @return 流水线名列表（空表示未被引用）
     */
    public List<String> referencingNames(PipelineReferenceKind kind, String id, HttpServletRequest request) {
        List<String> names = new ArrayList<>();
        PipelineReferenceProvider provider = providers.get(kind);
        if (provider == null || StrUtil.isBlank(id)) {
            return names;
        }
        for (PipelineInfoModel item : this.pipelines(request)) {
            if (item == null) {
                continue;
            }
            if (this.contains(provider.extract(definitionOf(item)), id)) {
                names.add(item.getName());
            }
        }
        return names;
    }

    /**
     * 删除前检查：被流水线引用则中止并点名
     *
     * @param kind    实体类型
     * @param id      实体 id
     * @param request 请求（工作空间；null 表示不限空间）
     */
    public void assertNotReferenced(PipelineReferenceKind kind, String id, HttpServletRequest request) {
        PipelineReferenceProvider provider = providers.get(kind);
        if (provider == null || StrUtil.isBlank(id)) {
            return;
        }
        List<String> names = this.referencingNames(kind, id, request);
        if (names.isEmpty()) {
            return;
        }
        throw new IllegalStateException(StrUtil.format(
            I18nMessageUtil.get("i18n.pipeline_referenced_cannot_delete.8e21"),
            I18nMessageUtil.get(provider.kind().labelKey()), CollUtil.join(names, "、")));
    }

    /**
     * 定义里的失效引用（结构化，供界面定位到具体的源/阶段/钩子）
     *
     * @param definition 流水线定义
     * @param request    请求（工作空间）
     * @return 失效引用（空表示全部有效）
     */
    public List<PipelineReference> issues(PipelineDefinition definition, HttpServletRequest request) {
        return this.issues(definition, request, new HashMap<>(8));
    }

    /**
     * 保存前校验：列出定义里已经失效的引用（可直接展示的文案）
     *
     * @param definition 流水线定义
     * @param request    请求（工作空间）
     * @return 失效引用描述（空表示全部有效）
     */
    public List<String> missingReferences(PipelineDefinition definition, HttpServletRequest request) {
        List<String> missing = new ArrayList<>();
        for (PipelineReference ref : this.issues(definition, request)) {
            missing.add(StrUtil.format(I18nMessageUtil.get("i18n.pipeline_ref_missing.8e22"),
                I18nMessageUtil.get(ref.getKind().labelKey()), ref.getWhere(), ref.getId()));
        }
        return missing;
    }

    /**
     * 已存记录里的失效引用（列表标记用）
     *
     * @param model   流水线
     * @param request 请求（工作空间）
     * @return 失效引用描述（空表示全部有效）
     */
    public List<String> invalidReferences(PipelineInfoModel model, HttpServletRequest request) {
        if (model == null) {
            return new ArrayList<>();
        }
        return this.missingReferences(definitionOf(model), request);
    }

    /**
     * 批量体检：本空间（含全局）全部流水线的失效引用
     * <p>
     * 列表页一次拿到所有坏流水线，避免用户在「点进去才报错」的状态下逐条试。存在性判断在一次调用内缓存，
     * 同一仓库被多条流水线引用时只查一次库。
     * </p>
     *
     * @param request 请求（工作空间）
     * @return key=流水线 id，value=失效引用（没有失效的流水线不出现在结果里）
     */
    public Map<String, List<PipelineReference>> issuesAll(HttpServletRequest request) {
        Map<String, List<PipelineReference>> result = new LinkedHashMap<>();
        Map<String, Boolean> cache = new HashMap<>(16);
        for (PipelineInfoModel item : this.pipelines(request)) {
            if (item == null) {
                continue;
            }
            List<PipelineReference> issues = this.issues(definitionOf(item), request, cache);
            if (!issues.isEmpty()) {
                result.put(item.getId(), issues);
            }
        }
        return result;
    }

    private List<PipelineReference> issues(PipelineDefinition definition, HttpServletRequest request,
                                           Map<String, Boolean> cache) {
        List<PipelineReference> issues = new ArrayList<>();
        if (definition == null) {
            return issues;
        }
        for (PipelineReferenceProvider provider : providers.values()) {
            for (PipelineReference ref : provider.extract(definition)) {
                if (ref == null) {
                    continue;
                }
                String cacheKey = provider.kind().name() + ":" + ref.getId();
                Boolean exists = cache.get(cacheKey);
                if (exists == null) {
                    exists = provider.exists(ref.getId(), request);
                    cache.put(cacheKey, exists);
                }
                if (!exists) {
                    issues.add(ref);
                }
            }
        }
        return issues;
    }

    private List<PipelineInfoModel> pipelines(HttpServletRequest request) {
        // 系统级删除（全局权限、无工作空间上下文）必须扫全部流水线，否则会漏掉其它空间的引用
        List<PipelineInfoModel> list = request == null ? pipelineInfoService.list() : pipelineInfoService.listByWorkspace(request);
        return list == null ? new ArrayList<>() : list;
    }

    static PipelineDefinition definitionOf(PipelineInfoModel item) {
        return PipelineDefinition.of(item.getSourcesJson(), item.getStagesJson(), item.getHooksJson());
    }

    private boolean contains(Collection<PipelineReference> refs, String id) {
        for (PipelineReference ref : refs) {
            if (ref != null && StrUtil.equals(ref.getId(), id)) {
                return true;
            }
        }
        return false;
    }
}
