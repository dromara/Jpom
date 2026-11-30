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
import org.dromara.jpom.common.i18n.I18nMessageUtil;

/**
 * 引用位置文案：把「源/阶段/钩子」翻译成用户能对应的界面位置
 * <p>
 * 校验失败时用户需要知道去改哪一处，因此提示里必须带位置而不是裸 id；文案集中在这里，
 * 各引用实现类只关心自己的数据结构。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
final class PipelineReferenceMessages {

    private PipelineReferenceMessages() {
    }

    static String source(String sourceId) {
        return StrUtil.format(I18nMessageUtil.get("i18n.pipeline_ref_where_source.8e11"), StrUtil.nullToEmpty(sourceId));
    }

    static String stage(String stageName) {
        return StrUtil.format(I18nMessageUtil.get("i18n.pipeline_ref_where_stage.8e12"), StrUtil.nullToEmpty(stageName));
    }

    static String hook() {
        return I18nMessageUtil.get("i18n.pipeline_ref_where_hook.8e13");
    }

    static Integer toInt(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Integer.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
