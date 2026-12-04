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

import lombok.Data;

/**
 * 一条流水线引用：目标 id、它在流水线里的位置、以及给界面用的定位标识
 * <p>
 * {@code where} 是给人看的文案（「仓库源 src1」「阶段「构建」」），{@code scope + locator} 给界面精确定位
 * （source/stage/hook + 对应的 id），这样列表行与编辑页卡片能各自标出具体哪一处失效，而不用解析文字。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
@Data
public class PipelineReference {

    /**
     * 源目录引用（{@code locator} 是源 id）
     */
    public static final String SCOPE_SOURCE = "source";
    /**
     * 阶段引用（{@code locator} 是阶段 id）
     */
    public static final String SCOPE_STAGE = "stage";
    /**
     * 事件钩子引用（无 locator）
     */
    public static final String SCOPE_HOOK = "hook";

    /**
     * 目标实体类型
     */
    private PipelineReferenceKind kind;
    /**
     * 目标实体 id
     */
    private String id;
    /**
     * 位置文案
     */
    private String where;
    /**
     * 位置类型：source / stage / hook
     */
    private String scope;
    /**
     * 位置标识：源 id 或阶段 id
     */
    private String locator;

    public PipelineReference() {
    }

    public PipelineReference(PipelineReferenceKind kind, String id, String where) {
        this(kind, id, where, SCOPE_HOOK, null);
    }

    public PipelineReference(PipelineReferenceKind kind, String id, String where, String scope, String locator) {
        this.kind = kind;
        this.id = id;
        this.where = where;
        this.scope = scope;
        this.locator = locator;
    }
}
