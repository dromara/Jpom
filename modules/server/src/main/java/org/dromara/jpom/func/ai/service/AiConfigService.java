/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.ai.service;

import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.ai.llm.AiEndpoint;
import org.dromara.jpom.func.ai.llm.LlmErrorCode;
import org.dromara.jpom.func.ai.llm.LlmException;
import org.dromara.jpom.func.ai.llm.LlmModelCatalog;
import org.dromara.jpom.func.ai.llm.LlmProtocol;
import org.dromara.jpom.func.ai.model.AiConfigModel;
import org.dromara.jpom.service.system.SystemParametersServer;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.util.ArrayList;
import java.util.List;

/**
 * Jpom 助手模型配置服务：读写系统参数 {@code AI_CONFIG}，apiKey 只存密文、读接口只回「已配置/未配置」
 * <p>
 * 配置包含：总开关、协议（openai / anthropic）、接口地址、模型名、API Key、上下文（系统提示词 + 历史消息条数）、
 * 输出（最大输出 token + 温度）、每用户每分钟请求上限。
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Service
public class AiConfigService {

    public static final int DEFAULT_RATE_LIMIT_PER_MINUTE = 20;
    public static final int MAX_RATE_LIMIT_PER_MINUTE = 600;
    public static final int MAX_MODEL_LENGTH = 200;
    public static final int MAX_BASE_URL_LENGTH = 500;
    public static final int DEFAULT_HISTORY_LIMIT = 20;
    public static final int MIN_HISTORY_LIMIT = 1;
    public static final int MAX_HISTORY_LIMIT = 100;
    public static final int DEFAULT_MAX_TOKENS = 1024;
    public static final int MIN_MAX_TOKENS = 1;
    public static final int MAX_MAX_TOKENS = 100_000;
    public static final double DEFAULT_TEMPERATURE = 0.7d;
    public static final double MIN_TEMPERATURE = 0.0d;
    public static final double MAX_TEMPERATURE = 2.0d;
    public static final int MAX_SYSTEM_PROMPT_LENGTH = 4000;
    public static final String DEFAULT_SYSTEM_PROMPT = "你是 Jpom 运维平台内置的「Jpom 助手」。回答简洁、准确，使用与用户相同的语言。";

    private final SystemParametersServer systemParametersServer;

    public AiConfigService(SystemParametersServer systemParametersServer) {
        this.systemParametersServer = systemParametersServer;
    }

    public AiConfigModel config() {
        return systemParametersServer.getConfigDefNewInstance(AiConfigModel.ID, AiConfigModel.class);
    }

    public boolean isEnabled() {
        return Boolean.TRUE.equals(this.config().getEnabled());
    }

    public boolean isConfigured() {
        AiConfigModel config = this.config();
        return StrUtil.isAllNotBlank(config.getBaseUrl(), config.getModel(), config.getApiKeyCipher());
    }

    public String currentModel() {
        return StrUtil.blankToDefault(this.config().getModel(), StrUtil.EMPTY);
    }

    public int rateLimit() {
        Integer limit = this.config().getRateLimitPerMinute();
        if (limit == null || limit <= 0) {
            return DEFAULT_RATE_LIMIT_PER_MINUTE;
        }
        return Math.min(limit, MAX_RATE_LIMIT_PER_MINUTE);
    }

    /**
     * 接口协议（未配置或非法值按默认 OpenAI 兼容）
     */
    public LlmProtocol protocol() {
        LlmProtocol protocol = LlmProtocol.parse(this.config().getProtocol());
        return protocol == null ? LlmProtocol.OPENAI_COMPAT : protocol;
    }

    /**
     * 系统提示词（上下文指令，空白时使用内置默认提示词）
     */
    public String systemPrompt() {
        String prompt = this.config().getSystemPrompt();
        return StrUtil.isBlank(prompt) ? DEFAULT_SYSTEM_PROMPT : prompt;
    }

    /**
     * 对话上下文最多携带的历史消息条数
     */
    public int historyLimit() {
        Integer limit = this.config().getHistoryLimit();
        if (limit == null || limit < MIN_HISTORY_LIMIT) {
            return DEFAULT_HISTORY_LIMIT;
        }
        return Math.min(limit, MAX_HISTORY_LIMIT);
    }

    /**
     * 最大输出 token 数
     */
    public int maxTokens() {
        Integer maxTokens = this.config().getMaxTokens();
        if (maxTokens == null || maxTokens < MIN_MAX_TOKENS) {
            return DEFAULT_MAX_TOKENS;
        }
        return Math.min(maxTokens, MAX_MAX_TOKENS);
    }

    /**
     * 温度（输出采样温度）
     */
    public double temperature() {
        Double temperature = this.config().getTemperature();
        if (temperature == null || temperature < MIN_TEMPERATURE || temperature > MAX_TEMPERATURE) {
            return DEFAULT_TEMPERATURE;
        }
        return temperature;
    }

    /**
     * 解析当前可用端点（校验开关、配置完整与密文可解密），不满足时抛 {@link LlmException}
     *
     * @return 端点
     */
    public AiEndpoint requireEndpoint() {
        AiConfigModel config = this.config();
        if (!Boolean.TRUE.equals(config.getEnabled())) {
            throw new LlmException(LlmErrorCode.NOT_CONFIGURED, I18nMessageUtil.get("i18n.ai_not_enabled.2a8e"));
        }
        if (StrUtil.hasBlank(config.getBaseUrl(), config.getModel(), config.getApiKeyCipher())) {
            throw new LlmException(LlmErrorCode.NOT_CONFIGURED, I18nMessageUtil.get("i18n.ai_not_configured.c3f1"));
        }
        String apiKey;
        try {
            apiKey = AiSecretCipher.decrypt(config.getApiKeyCipher());
        } catch (Exception e) {
            throw new LlmException(LlmErrorCode.NOT_CONFIGURED, I18nMessageUtil.get("i18n.ai_api_key_decrypt_failed.1c5e"));
        }
        return new AiEndpoint(this.protocol(), StrUtil.trim(config.getBaseUrl()), apiKey, StrUtil.trim(config.getModel()),
            this.maxTokens(), this.temperature());
    }

    /**
     * 前端读取视图：apiKey 只回是否已配置
     *
     * @return 视图
     */
    public JSONObject view() {
        AiConfigModel config = this.config();
        JSONObject json = new JSONObject();
        json.put("enabled", Boolean.TRUE.equals(config.getEnabled()));
        json.put("protocol", this.protocol().getCode());
        json.put("baseUrl", StrUtil.blankToDefault(config.getBaseUrl(), StrUtil.EMPTY));
        json.put("model", StrUtil.blankToDefault(config.getModel(), StrUtil.EMPTY));
        json.put("apiKeyConfigured", StrUtil.isNotBlank(config.getApiKeyCipher()));
        json.put("systemPrompt", StrUtil.blankToDefault(config.getSystemPrompt(), StrUtil.EMPTY));
        json.put("historyLimit", this.historyLimit());
        json.put("maxTokens", this.maxTokens());
        json.put("temperature", this.temperature());
        json.put("rateLimitPerMinute", this.rateLimit());
        return json;
    }

    /**
     * 保存配置。null 表示不修改该字段；apiKey 为空时保持原密文不变，clearApiKey 显式清除
     */
    /**
     * 按协议拉取模型服务可用模型列表。protocol/baseUrl/apiKey 为空时回退到已保存配置（apiKey 可为临时填写的明文）
     *
     * @param protocol 协议（可选）
     * @param baseUrl  接口地址（可选）
     * @param apiKey   API Key 明文（可选，为空回退已保存的密文）
     * @return 模型列表 [{id, name}]
     */
    public List<JSONObject> listModels(String protocol, String baseUrl, String apiKey) {
        AiConfigModel config = this.config();
        LlmProtocol llmProtocol = StrUtil.isNotBlank(protocol) ? LlmProtocol.parse(protocol) : this.protocol();
        Assert.notNull(llmProtocol, I18nMessageUtil.get("i18n.ai_config_protocol_invalid.3f71"));
        String url = StrUtil.isNotBlank(baseUrl) ? StrUtil.trim(baseUrl) : StrUtil.trim(config.getBaseUrl());
        Assert.hasText(url, I18nMessageUtil.get("i18n.ai_models_fetch_url_required.4c2e"));
        String lower = url.toLowerCase();
        Assert.isTrue(lower.startsWith("http://") || lower.startsWith("https://"), I18nMessageUtil.get("i18n.ai_config_url_invalid.d6a4"));
        String key;
        if (StrUtil.isNotBlank(apiKey)) {
            key = StrUtil.trim(apiKey);
        } else if (StrUtil.isNotBlank(config.getApiKeyCipher())) {
            try {
                key = AiSecretCipher.decrypt(config.getApiKeyCipher());
            } catch (Exception e) {
                throw new LlmException(LlmErrorCode.NOT_CONFIGURED, I18nMessageUtil.get("i18n.ai_api_key_decrypt_failed.1c5e"));
            }
        } else {
            key = StrUtil.EMPTY;
        }
        Assert.hasText(key, I18nMessageUtil.get("i18n.ai_models_fetch_api_key_required.8e1b"));
        List<LlmModelCatalog.LlmModelItem> items = LlmModelCatalog.list(llmProtocol, url, key);
        List<JSONObject> result = new ArrayList<>(items.size());
        for (LlmModelCatalog.LlmModelItem item : items) {
            JSONObject json = new JSONObject();
            json.put("id", item.id());
            json.put("name", item.name());
            result.add(json);
        }
        return result;
    }

    /**
     * 保存配置。null 表示不修改该字段；apiKey 为空时保持原密文不变，clearApiKey 显式清除
     */
    public void save(Boolean enabled, String protocol, String baseUrl, String model, String apiKey, Boolean clearApiKey,
                     String systemPrompt, Integer historyLimit, Integer maxTokens, Double temperature, Integer rateLimitPerMinute) {
        AiConfigModel config = this.config();
        if (enabled != null) {
            config.setEnabled(enabled);
        }
        if (StrUtil.isNotBlank(protocol)) {
            LlmProtocol parsed = LlmProtocol.parse(protocol);
            Assert.notNull(parsed, I18nMessageUtil.get("i18n.ai_config_protocol_invalid.3f71"));
            config.setProtocol(parsed.getCode());
        }
        if (baseUrl != null) {
            String trim = StrUtil.trim(baseUrl);
            if (StrUtil.isNotBlank(trim)) {
                Assert.isTrue(trim.length() <= MAX_BASE_URL_LENGTH, I18nMessageUtil.get("i18n.ai_config_url_invalid.d6a4"));
                String lower = trim.toLowerCase();
                Assert.isTrue(lower.startsWith("http://") || lower.startsWith("https://"), I18nMessageUtil.get("i18n.ai_config_url_invalid.d6a4"));
            }
            config.setBaseUrl(trim);
        }
        if (model != null) {
            String trim = StrUtil.trim(model);
            Assert.isTrue(trim.length() <= MAX_MODEL_LENGTH, I18nMessageUtil.get("i18n.ai_config_model_invalid.f2c9"));
            config.setModel(trim);
        }
        if (Boolean.TRUE.equals(clearApiKey)) {
            config.setApiKeyCipher(null);
        }
        if (StrUtil.isNotBlank(apiKey)) {
            config.setApiKeyCipher(AiSecretCipher.encrypt(StrUtil.trim(apiKey)));
        }
        this.saveContext(config, systemPrompt, historyLimit);
        this.saveOutput(config, maxTokens, temperature);
        if (rateLimitPerMinute != null) {
            Assert.isTrue(rateLimitPerMinute >= 1 && rateLimitPerMinute <= MAX_RATE_LIMIT_PER_MINUTE,
                I18nMessageUtil.get("i18n.ai_config_rate_invalid.e3b8"));
            config.setRateLimitPerMinute(rateLimitPerMinute);
        }
        systemParametersServer.upsert(AiConfigModel.ID, config, "Jpom assistant model config");
    }

    private void saveContext(AiConfigModel config, String systemPrompt, Integer historyLimit) {
        if (systemPrompt != null) {
            String trim = StrUtil.trim(systemPrompt);
            Assert.isTrue(trim.length() <= MAX_SYSTEM_PROMPT_LENGTH, I18nMessageUtil.get("i18n.ai_config_system_prompt_invalid.7e42"));
            config.setSystemPrompt(trim);
        }
        if (historyLimit != null) {
            Assert.isTrue(historyLimit >= MIN_HISTORY_LIMIT && historyLimit <= MAX_HISTORY_LIMIT,
                I18nMessageUtil.get("i18n.ai_config_history_limit_invalid.9c05"));
            config.setHistoryLimit(historyLimit);
        }
    }

    private void saveOutput(AiConfigModel config, Integer maxTokens, Double temperature) {
        if (maxTokens != null) {
            Assert.isTrue(maxTokens >= MIN_MAX_TOKENS && maxTokens <= MAX_MAX_TOKENS,
                I18nMessageUtil.get("i18n.ai_config_max_tokens_invalid.5da8"));
            config.setMaxTokens(maxTokens);
        }
        if (temperature != null) {
            Assert.isTrue(temperature >= MIN_TEMPERATURE && temperature <= MAX_TEMPERATURE,
                I18nMessageUtil.get("i18n.ai_config_temperature_invalid.1b6f"));
            config.setTemperature(temperature);
        }
    }
}
