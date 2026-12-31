/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.service;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.model.script.ScriptModel;
import org.dromara.jpom.pipeline.hook.PipelineHookDef;
import org.dromara.jpom.pipeline.model.PipelineDefinition;
import org.dromara.jpom.pipeline.model.PipelineValidateException;
import org.dromara.jpom.pipeline.ref.PipelineReferenceFinder;
import org.dromara.jpom.service.script.ScriptServer;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;

/**
 * 流水线定义保存前的统一校验
 * <p>
 * 结构化校验（必填项、工作目录、事件码）、事件脚本存在性、引用存在性三件事必须一起做：
 * 少了任意一项，坏配置就会存进库、等到运行时才炸。
 * </p>
 * <p>
 * 独立成一个类而不是写在控制器里：JSON 保存与 YAML 保存是同一份定义的两种写法，
 * 校验规则一旦复制两份，迟早出现「YAML 能存、表单存不了」的差异。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
@Service
public class PipelineDefinitionGuard {

    private final ScriptServer scriptServer;
    private final PipelineReferenceFinder referenceFinder;

    public PipelineDefinitionGuard(ScriptServer scriptServer, PipelineReferenceFinder referenceFinder) {
        this.scriptServer = scriptServer;
        this.referenceFinder = referenceFinder;
    }

    /**
     * 校验定义，失败直接抛可展示的异常
     *
     * @param definition 定义
     * @param request    请求（引用校验按当前工作空间判定）
     * @throws IllegalArgumentException 校验失败（消息可直接展示给用户）
     */
    public void check(PipelineDefinition definition, HttpServletRequest request) {
        Assert.notNull(definition, I18nMessageUtil.get("i18n.pipeline_stage_required.4c18"));
        try {
            definition.check();
        } catch (PipelineValidateException e) {
            throw new IllegalArgumentException(I18nMessageUtil.get(e.getKey()) + StrUtil.nullToEmpty(e.getDetail()), e);
        }
        // 事件脚本存在性：保存时拦住，避免运行到 notify 事件才发现脚本已被删除
        for (PipelineHookDef hook : definition.getHooks()) {
            if (hook == null || !"script".equals(hook.getType())) {
                continue;
            }
            ScriptModel scriptModel = scriptServer.getByKey(hook.getScriptId(), request);
            Assert.notNull(scriptModel, StrUtil.format(I18nMessageUtil.get("i18n.pipeline_hook_script_not_exists.8c02"),
                hook.getScriptId()));
        }
        // 引用存在性：仓库 / 节点 / 发布目标 / 通知脚本 / 钩子脚本。整份定义一起校验，提示里点名具体位置，
        // 避免把任意 id 存进配置后运行到一半才失败（也挡住界面上已删对象的脏值）
        List<String> invalidRefs = referenceFinder.missingReferences(definition, request);
        if (CollUtil.isNotEmpty(invalidRefs)) {
            throw new IllegalArgumentException(StrUtil.format(
                I18nMessageUtil.get("i18n.pipeline_ref_invalid_on_save.8e23"), CollUtil.join(invalidRefs, "；")));
        }
    }
}
