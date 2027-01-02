/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.ai.controller;

import cn.keepbx.jpom.IJsonMessage;
import cn.keepbx.jpom.model.JsonMessage;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.ai.service.AiConfigService;
import org.dromara.jpom.func.ai.llm.LlmException;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.permission.SystemPermission;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Jpom 助手模型配置（系统配置 → 仅超级管理员）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@RestController
@RequestMapping(value = "/system/ai")
@Feature(cls = ClassFeature.SYSTEM_CONFIG)
@SystemPermission
@Slf4j
public class AiConfigController extends BaseServerController {

    private final AiConfigService aiConfigService;

    public AiConfigController(AiConfigService aiConfigService) {
        this.aiConfigService = aiConfigService;
    }

    /**
     * 读取模型配置（apiKey 只回是否已配置）
     */
    @GetMapping(value = "config", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST, log = false)
    public IJsonMessage<JSONObject> config() {
        return JsonMessage.success("", aiConfigService.view());
    }

    /**
     * 保存模型配置：apiKey 为空表示保持原值不变，clearApiKey 显式清除
     */
    @PostMapping(value = "save", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EDIT, logResponse = false)
    public IJsonMessage<JSONObject> save(Boolean enabled, String protocol, String baseUrl, String model, String apiKey, Boolean clearApiKey,
                                        String systemPrompt, Integer historyLimit, Integer maxTokens, Double temperature, Integer rateLimitPerMinute,
                                        String providers, String prompts, String defaultProviderId, String defaultModel, String thinking,
                                        Integer contextWindow, Boolean compressionEnabled, Integer compressionThreshold,
                                        Integer compressionKeepMessages) {
        aiConfigService.save(enabled, protocol, baseUrl, model, apiKey, clearApiKey, systemPrompt, historyLimit, maxTokens, temperature,
            rateLimitPerMinute, providers, prompts, defaultProviderId, defaultModel, thinking, contextWindow, compressionEnabled,
            compressionThreshold, compressionKeepMessages);
        return JsonMessage.success(I18nMessageUtil.get("i18n.ai_config_saved.7f2b"), aiConfigService.view());
    }

    /**
     * 拉取模型服务可用模型列表（按协议调用 {模型地址}/models；apiKey 为空时回退已保存的密文）
     */
    @PostMapping(value = "models", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST, log = false)
    public IJsonMessage<List<JSONObject>> models(String protocol, String baseUrl, String apiKey, String providerId) {
        try {
            return JsonMessage.success("", aiConfigService.listModels(protocol, baseUrl, apiKey, providerId));
        } catch (LlmException e) {
            return new JsonMessage<>(500, e.getMessage());
        }
    }
}
