/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You may use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.engine;

/**
 * 运行模式：完整运行 / 按上次产物重新发布
 * <p>
 * 「重新发布」与在线构建的「重新发布」同义：不重新拉代码、不重新构建，只把已有产物再发一遍。
 * 这里只表达「哪些步骤该跳过」，执行链仍是一条，避免复制整套运行逻辑。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public enum PipelineRunMode {

    /**
     * 完整运行：拉源 → 各阶段
     */
    FULL,

    /**
     * 重新发布：不拉源、不执行构建阶段，产物来自源运行
     */
    RE_RELEASE;

    /**
     * @return 是否需要拉取仓库源
     */
    public boolean syncSources() {
        return this == FULL;
    }

    /**
     * @return 是否执行构建阶段
     */
    public boolean runBuildStages() {
        return this == FULL;
    }

    /**
     * 由触发方式推断运行模式
     *
     * @param triggerType 触发方式（0 手动 / 1 定时 / 2 系统 / 3 重跑-重新发布）
     * @param reReleaseFrom 重新发布来源
     * @return 模式
     */
    public static PipelineRunMode of(Integer triggerType, String reReleaseFrom) {
        if (reReleaseFrom != null && !reReleaseFrom.isEmpty()) {
            return RE_RELEASE;
        }
        return FULL;
    }
}
