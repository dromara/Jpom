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

import org.dromara.jpom.pipeline.model.PipelineDefinition;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collection;

/**
 * 流水线引用提供者（引用完整性的装配点）
 * <p>
 * 每个实现负责一类实体：从流水线定义里取出所有引用（保存校验要用位置信息），并判断某个 id 在当前空间是否还存在
 * （保存校验与列表标记要用）。新增一类引用只需新增一个实现类，由依赖注入自动登记，
 * 删除入口与保存逻辑不需要改动。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public interface PipelineReferenceProvider {

    /**
     * @return 本实现负责的实体类型
     */
    PipelineReferenceKind kind();

    /**
     * 从流水线定义里取出本类型的全部引用
     *
     * @param definition 流水线定义（非 null）
     * @return 引用列表（永不为 null）
     */
    Collection<PipelineReference> extract(PipelineDefinition definition);

    /**
     * 目标实体在当前工作空间下是否还存在（含全局可见的实体）
     *
     * @param id      实体 id
     * @param request 请求（用于工作空间判定）
     * @return true 表示存在
     */
    boolean exists(String id, HttpServletRequest request);
}
