/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.controller.pipeline;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSON;
import cn.keepbx.jpom.IJsonMessage;
import cn.keepbx.jpom.model.JsonMessage;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.common.validator.ValidatorItem;
import org.dromara.jpom.common.validator.ValidatorRule;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.pipeline.model.PipelineDefinition;
import org.dromara.jpom.pipeline.model.PipelineInfoModel;
import org.dromara.jpom.pipeline.model.PipelineOptions;
import org.dromara.jpom.pipeline.service.PipelineDefinitionGuard;
import org.dromara.jpom.pipeline.service.PipelineInfoService;
import org.dromara.jpom.pipeline.yaml.PipelineYamlDocument;
import org.dromara.jpom.pipeline.yaml.PipelineYamlException;
import org.dromara.jpom.pipeline.yaml.PipelineYamlSchema;
import org.dromara.jpom.pipeline.yaml.PipelineYamlService;
import org.springframework.http.MediaType;
import org.springframework.util.Assert;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 流水线 YAML 配置：取文本、校验、生成、从仓库导入
 * <p>
 * 只做「文本 ⇄ 定义」的转换与导入，不新增任何写入口：真正的保存仍走 {@code /pipeline/save}，
 * 因此权限、审计、引用校验、定时任务重建全部复用同一条路径。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
@RestController
@RequestMapping(value = "/pipeline/yaml")
@Feature(cls = ClassFeature.PIPELINE)
public class PipelineYamlController extends BaseServerController {

    private final PipelineYamlService yamlService;
    private final PipelineInfoService pipelineInfoService;
    private final PipelineDefinitionGuard definitionGuard;

    public PipelineYamlController(PipelineYamlService yamlService,
                                  PipelineInfoService pipelineInfoService,
                                  PipelineDefinitionGuard definitionGuard) {
        this.yamlService = yamlService;
        this.pipelineInfoService = pipelineInfoService;
        this.definitionGuard = definitionGuard;
    }

    /**
     * 取 YAML 文本
     * <p>
     * 存过原文返回原文（注释与排版不丢），没存过按当前定义生成一份只读预览：
     * 用户第一次点开 YAML 视图时不该看到空白。
     * </p>
     *
     * @param id      流水线 ID
     * @param request 请求
     * @return {@code {yaml, fromStore}}
     */
    @RequestMapping(value = "/load", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<Map<String, Object>> load(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.no_data.1ac0") String id,
                                                  HttpServletRequest request) {
        PipelineInfoModel item = pipelineInfoService.getByKey(id, request);
        Assert.notNull(item, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("yaml", yamlService.textOf(item));
        result.put("fromStore", StrUtil.isNotBlank(item.getYamlText()));
        return JsonMessage.success("", result);
    }

    /**
     * 生成 YAML 文本（把当前编辑态转成文本，不落库）
     *
     * @param name        流水线名称（只用于首行注释）
     * @param sourcesJson 仓库源 JSON
     * @param stagesJson  阶段 JSON
     * @param hooksJson   钩子 JSON
     * @param optionsJson 运行选项 JSON
     * @return {@code {yaml}}
     */
    @RequestMapping(value = "/dump", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EDIT)
    public IJsonMessage<Map<String, Object>> dump(String name,
                                                  String sourcesJson,
                                                  String stagesJson,
                                                  String hooksJson,
                                                  String optionsJson) {
        PipelineDefinition definition = PipelineDefinition.of(sourcesJson, stagesJson, hooksJson);
        PipelineOptions options = PipelineOptions.parse(optionsJson);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("yaml", yamlService.dump(definition, options, name));
        return JsonMessage.success("", result);
    }

    /**
     * 解析并校验 YAML 文本（保存前的预检，也用于从 YAML 切回编排视图）
     * <p>
     * 校验与保存完全同一套规则：结构必填、事件脚本存在性、引用存在性。界面上「校验通过」而保存被拒的情况
     * 只会出现在两处规则不一致时，这里共用同一个入口就是为了让它不可能发生。
     * </p>
     *
     * @param yaml     YAML 文本
     * @param request  请求
     * @return 解析出的四段 JSON（可直接交给 {@code /pipeline/save}）
     */
    @RequestMapping(value = "/parse", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EDIT)
    public IJsonMessage<Map<String, Object>> parse(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.pipeline_yaml_empty.7d01") String yaml,
                                                   HttpServletRequest request) {
        PipelineYamlDocument document;
        try {
            document = yamlService.parse(yaml);
        } catch (PipelineYamlException e) {
            throw new IllegalArgumentException(yamlService.messageOf(e), e);
        }
        PipelineDefinition definition = document.definition();
        definitionGuard.check(definition, request);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sourcesJson", JSON.toJSONString(definition.getSources()));
        result.put("stagesJson", JSON.toJSONString(definition.getStages()));
        result.put("hooksJson", JSON.toJSONString(definition.getHooks()));
        result.put("optionsJson", JSON.toJSONString(document.getOptions() == null ? new PipelineOptions() : document.getOptions()));
        result.put("sourceCount", CollUtil.size(definition.getSources()));
        result.put("stageCount", CollUtil.size(definition.getStages()));
        result.put("hookCount", CollUtil.size(definition.getHooks()));
        result.put("version", document.getVersion());
        return JsonMessage.success("", result);
    }

    /**
     * 从仓库读取配置文件（默认 {@code pipeline.yml}）
     * <p>
     * 只读取并返回文本，由用户确认后再保存：配置入库仍要经过校验与审计，避免「仓库里改一行、线上悄悄变了」。
     * </p>
     *
     * @param repoId  仓库 ID
     * @param ref     引用
     * @param path    文件路径
     * @param request 请求
     * @return {@code {yaml, path}}
     */
    @RequestMapping(value = "/pull", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EDIT)
    public IJsonMessage<Map<String, Object>> pull(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.pipeline_source_repo_required.c5f2") String repoId,
                                                  String ref,
                                                  String path,
                                                  HttpServletRequest request) {
        String filePath = StrUtil.emptyToDefault(StrUtil.trim(path), PipelineYamlSchema.FILE_NAME);
        String yaml;
        try {
            yaml = yamlService.pull(repoId, ref, filePath, request);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException(StrUtil.format(
                I18nMessageUtil.get("i18n.pipeline_yaml_pull_failed.7d0f"), StrUtil.nullToEmpty(e.getMessage())), e);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("yaml", yaml);
        result.put("path", filePath);
        return JsonMessage.success("", result);
    }
}
