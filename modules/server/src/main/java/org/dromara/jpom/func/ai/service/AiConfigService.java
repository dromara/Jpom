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

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.ai.llm.AiEndpoint;
import org.dromara.jpom.func.ai.llm.LlmErrorCode;
import org.dromara.jpom.func.ai.llm.LlmException;
import org.dromara.jpom.func.ai.llm.LlmModelCatalog;
import org.dromara.jpom.func.ai.llm.LlmProtocol;
import org.dromara.jpom.func.ai.model.AiConfigModel;
import org.dromara.jpom.func.ai.model.AiModelConfig;
import org.dromara.jpom.func.ai.model.AiPromptModel;
import org.dromara.jpom.func.ai.model.AiProviderModel;
import org.dromara.jpom.func.ai.tool.AiBuiltinSkill;
import org.dromara.jpom.service.system.SystemParametersServer;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Jpom 助手模型配置服务：读写系统参数 {@code AI_CONFIG}，apiKey 只存密文、读接口只回「已配置/未配置」。
 * <p>
 * 支持多 API 提供商（每个提供商有协议、地址、Key 与多个模型）、快捷提示词与上下文压缩参数；
 * 旧单提供商字段（baseUrl/model/apiKeyCipher/protocol）保留并在无 providers 时回退使用。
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
    public static final int MAX_SYSTEM_PROMPT_LENGTH = 20000;
    public static final String DEFAULT_SYSTEM_PROMPT = "你是 Jpom 运维平台内置的「Jpom 助手」。回答简洁、准确，使用与用户相同的语言。";
    public static final String DEFAULT_THINKING = "off";
    public static final int DEFAULT_CONTEXT_WINDOW = 32000;
    public static final int MIN_CONTEXT_WINDOW = 1024;
    public static final int MAX_CONTEXT_WINDOW = 2_000_000;
    public static final int DEFAULT_COMPRESSION_THRESHOLD = 80;
    public static final int MIN_COMPRESSION_THRESHOLD = 50;
    public static final int MAX_COMPRESSION_THRESHOLD = 95;
    public static final int DEFAULT_COMPRESSION_KEEP_MESSAGES = 6;
    public static final int MIN_COMPRESSION_KEEP_MESSAGES = 1;
    public static final int MAX_COMPRESSION_KEEP_MESSAGES = 50;
    public static final int MAX_PROVIDERS = 20;
    public static final int MAX_MODELS_PER_PROVIDER = 100;
    public static final int MAX_PROMPTS = 50;
    public static final int MAX_PROMPT_NAME_LENGTH = 100;
    public static final String LEGACY_PROVIDER_ID = "default";
    private static final String[] THINKING_LEVELS = {"off", "low", "medium", "high"};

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

    public List<AiProviderModel> providers() {
        AiConfigModel config = this.config();
        List<AiProviderModel> list = config.getProviders();
        if (list != null && !list.isEmpty()) {
            return list;
        }
        List<AiProviderModel> legacy = new ArrayList<>();
        if (StrUtil.isAllNotBlank(config.getBaseUrl(), config.getModel(), config.getApiKeyCipher())) {
            AiProviderModel provider = new AiProviderModel();
            provider.setId(LEGACY_PROVIDER_ID);
            provider.setName("默认提供商");
            provider.setProtocol(this.protocol().getCode());
            provider.setBaseUrl(config.getBaseUrl());
            provider.setApiKeyCipher(config.getApiKeyCipher());
            provider.setEnabled(true);
            AiModelConfig model = new AiModelConfig();
            model.setId(config.getModel());
            model.setName(config.getModel());
            model.setContextWindow(config.getContextWindow());
            model.setMaxTokens(config.getMaxTokens());
            model.setTemperature(config.getTemperature());
            model.setThinkingSupported(false);
            provider.setModels(new ArrayList<>(Collections.singletonList(model)));
            legacy.add(provider);
        }
        return legacy;
    }

    public List<AiPromptModel> prompts() {
        List<AiPromptModel> prompts = this.config().getPrompts();
        return prompts == null ? Collections.emptyList() : prompts;
    }

    public boolean isConfigured() {
        for (AiProviderModel provider : providers()) {
            if (isProviderUsable(provider)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isProviderUsable(AiProviderModel provider) {
        if (provider == null || !Boolean.TRUE.equals(provider.getEnabled())) {
            return false;
        }
        if (StrUtil.hasBlank(provider.getBaseUrl(), provider.getApiKeyCipher())) {
            return false;
        }
        if (provider.getModels() == null || provider.getModels().isEmpty()) {
            return false;
        }
        for (AiModelConfig model : provider.getModels()) {
            if (model != null && StrUtil.isNotBlank(model.getId())) {
                return true;
            }
        }
        return false;
    }

    public String currentModel() {
        String model = this.defaultModel();
        if (StrUtil.isNotBlank(model)) {
            return model;
        }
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
     * 旧单提供商协议（未配置或非法值按默认 OpenAI 兼容）
     */
    public LlmProtocol protocol() {
        LlmProtocol protocol = LlmProtocol.parse(this.config().getProtocol());
        return protocol == null ? LlmProtocol.OPENAI_COMPAT : protocol;
    }

    /**
     * 系统提示词（全局，空白时使用内置默认提示词）
     */
    public String systemPrompt() {
        String prompt = this.config().getSystemPrompt();
        return StrUtil.isBlank(prompt) ? DEFAULT_SYSTEM_PROMPT : prompt;
    }

    /**
     * 内置官方 skill 文本（能力清单与安全规范）
     */
    public String builtinPrompt() {
        return AiBuiltinSkill.text();
    }

    public int historyLimit() {
        Integer limit = this.config().getHistoryLimit();
        if (limit == null || limit < MIN_HISTORY_LIMIT) {
            return DEFAULT_HISTORY_LIMIT;
        }
        return Math.min(limit, MAX_HISTORY_LIMIT);
    }

    public int maxTokens() {
        Integer maxTokens = this.config().getMaxTokens();
        if (maxTokens == null || maxTokens < MIN_MAX_TOKENS) {
            return DEFAULT_MAX_TOKENS;
        }
        return Math.min(maxTokens, MAX_MAX_TOKENS);
    }

    public double temperature() {
        Double temperature = this.config().getTemperature();
        if (temperature == null || temperature < MIN_TEMPERATURE || temperature > MAX_TEMPERATURE) {
            return DEFAULT_TEMPERATURE;
        }
        return temperature;
    }

    public int contextWindow() {
        Integer value = this.config().getContextWindow();
        if (value == null || value < MIN_CONTEXT_WINDOW || value > MAX_CONTEXT_WINDOW) {
            return DEFAULT_CONTEXT_WINDOW;
        }
        return value;
    }

    public boolean compressionEnabled() {
        return !Boolean.FALSE.equals(this.config().getCompressionEnabled());
    }

    public int compressionThreshold() {
        Integer value = this.config().getCompressionThreshold();
        if (value == null || value < MIN_COMPRESSION_THRESHOLD || value > MAX_COMPRESSION_THRESHOLD) {
            return DEFAULT_COMPRESSION_THRESHOLD;
        }
        return value;
    }

    public int compressionKeepMessages() {
        Integer value = this.config().getCompressionKeepMessages();
        if (value == null || value < MIN_COMPRESSION_KEEP_MESSAGES || value > MAX_COMPRESSION_KEEP_MESSAGES) {
            return DEFAULT_COMPRESSION_KEEP_MESSAGES;
        }
        return value;
    }

    public String defaultThinking() {
        return normalizeThinking(this.config().getThinking());
    }

    public String defaultProviderId() {
        String id = this.config().getDefaultProviderId();
        if (StrUtil.isNotBlank(id)) {
            return id;
        }
        List<AiProviderModel> providers = providers();
        return providers.isEmpty() ? StrUtil.EMPTY : providers.get(0).getId();
    }

    public String defaultModel() {
        String model = this.config().getDefaultModel();
        if (StrUtil.isNotBlank(model)) {
            return model;
        }
        AiProviderModel provider = findProvider(this.defaultProviderId());
        if (provider != null && provider.getModels() != null && !provider.getModels().isEmpty()) {
            return provider.getModels().get(0).getId();
        }
        return StrUtil.blankToDefault(this.config().getModel(), StrUtil.EMPTY);
    }

    private static String normalizeThinking(String thinking) {
        if (StrUtil.isBlank(thinking)) {
            return DEFAULT_THINKING;
        }
        String value = thinking.trim().toLowerCase();
        for (String level : THINKING_LEVELS) {
            if (level.equals(value)) {
                return level;
            }
        }
        return DEFAULT_THINKING;
    }

    private AiProviderModel findProvider(String providerId) {
        if (StrUtil.isBlank(providerId)) {
            return null;
        }
        for (AiProviderModel provider : providers()) {
            if (StrUtil.equals(providerId, provider.getId())) {
                return provider;
            }
        }
        return null;
    }

    private static AiModelConfig findModel(AiProviderModel provider, String modelId) {
        if (provider == null || provider.getModels() == null || StrUtil.isBlank(modelId)) {
            return null;
        }
        for (AiModelConfig model : provider.getModels()) {
            if (model != null && StrUtil.equals(modelId, model.getId())) {
                return model;
            }
        }
        return null;
    }

    /**
     * 解析当前可用端点（校验开关、配置完整与密文可解密），不满足时抛 {@link LlmException}
     */
    public AiEndpoint requireEndpoint() {
        return this.requireEndpoint(null, null, null);
    }

    /**
     * 按提供商 / 模型 / 思考级别解析端点；参数为空时回退默认配置
     */
    public AiEndpoint requireEndpoint(String providerId, String modelId, String thinking) {
        AiConfigModel config = this.config();
        if (!Boolean.TRUE.equals(config.getEnabled())) {
            throw new LlmException(LlmErrorCode.NOT_CONFIGURED, I18nMessageUtil.get("i18n.ai_not_enabled.2a8e"));
        }
        List<AiProviderModel> providers = providers();
        if (providers.isEmpty()) {
            throw new LlmException(LlmErrorCode.NOT_CONFIGURED, I18nMessageUtil.get("i18n.ai_not_configured.c3f1"));
        }
        String wantedProvider = StrUtil.isNotBlank(providerId) ? providerId : config.getDefaultProviderId();
        AiProviderModel provider;
        if (StrUtil.isNotBlank(wantedProvider)) {
            provider = findProvider(wantedProvider);
            if (provider == null) {
                throw new LlmException(LlmErrorCode.NOT_CONFIGURED, I18nMessageUtil.get("i18n.ai_provider_not_found.4d1a"));
            }
        } else {
            provider = null;
            for (AiProviderModel item : providers) {
                if (isProviderUsable(item)) {
                    provider = item;
                    break;
                }
            }
        }
        if (provider == null) {
            throw new LlmException(LlmErrorCode.NOT_CONFIGURED, I18nMessageUtil.get("i18n.ai_not_configured.c3f1"));
        }
        if (!Boolean.TRUE.equals(provider.getEnabled())) {
            throw new LlmException(LlmErrorCode.NOT_CONFIGURED, I18nMessageUtil.get("i18n.ai_provider_disabled.7e3c"));
        }
        if (StrUtil.isBlank(provider.getBaseUrl()) || StrUtil.isBlank(provider.getApiKeyCipher())) {
            throw new LlmException(LlmErrorCode.NOT_CONFIGURED, I18nMessageUtil.get("i18n.ai_not_configured.c3f1"));
        }
        String apiKey;
        try {
            apiKey = AiSecretCipher.decrypt(provider.getApiKeyCipher());
        } catch (Exception e) {
            throw new LlmException(LlmErrorCode.NOT_CONFIGURED, I18nMessageUtil.get("i18n.ai_api_key_decrypt_failed.1c5e"));
        }
        List<AiModelConfig> models = provider.getModels();
        if (models == null || models.isEmpty()) {
            throw new LlmException(LlmErrorCode.NOT_CONFIGURED, I18nMessageUtil.get("i18n.ai_not_configured.c3f1"));
        }
        String wantedModel = StrUtil.isNotBlank(modelId) ? modelId
            : (StrUtil.equals(provider.getId(), this.defaultProviderId()) ? this.defaultModel() : null);
        AiModelConfig model;
        if (StrUtil.isNotBlank(wantedModel)) {
            model = findModel(provider, wantedModel);
            if (model == null) {
                throw new LlmException(LlmErrorCode.NOT_CONFIGURED, I18nMessageUtil.get("i18n.ai_model_not_found.6f2b"));
            }
        } else {
            model = null;
            for (AiModelConfig item : models) {
                if (item != null && StrUtil.isNotBlank(item.getId())) {
                    model = item;
                    break;
                }
            }
            if (model == null) {
                throw new LlmException(LlmErrorCode.NOT_CONFIGURED, I18nMessageUtil.get("i18n.ai_model_not_found.6f2b"));
            }
        }
        LlmProtocol llmProtocol = LlmProtocol.parse(provider.getProtocol());
        if (llmProtocol == null) {
            llmProtocol = LlmProtocol.OPENAI_COMPAT;
        }
        int maxTokens = model.getMaxTokens() != null && model.getMaxTokens() >= MIN_MAX_TOKENS ? model.getMaxTokens() : this.maxTokens();
        double temperature = model.getTemperature() != null && model.getTemperature() >= MIN_TEMPERATURE && model.getTemperature() <= MAX_TEMPERATURE
            ? model.getTemperature() : this.temperature();
        int contextWindow = model.getContextWindow() != null && model.getContextWindow() >= MIN_CONTEXT_WINDOW
            ? model.getContextWindow() : this.contextWindow();
        boolean thinkingSupported = Boolean.TRUE.equals(model.getThinkingSupported());
        String thinkingLevel = normalizeThinking(StrUtil.isNotBlank(thinking) ? thinking : this.defaultThinking());
        if (!thinkingSupported) {
            thinkingLevel = DEFAULT_THINKING;
        }
        return new AiEndpoint(llmProtocol, StrUtil.trim(provider.getBaseUrl()), apiKey, StrUtil.trim(model.getId()),
            maxTokens, temperature, provider.getId(), provider.getName(), contextWindow, thinkingLevel, thinkingSupported);
    }

    /**
     * 按协议拉取模型服务可用模型列表。protocol/baseUrl/apiKey 为空时回退到已保存配置（或指定 providerId）
     */
    public List<JSONObject> listModels(String protocol, String baseUrl, String apiKey) {
        return this.listModels(protocol, baseUrl, apiKey, null);
    }

    public List<JSONObject> listModels(String protocol, String baseUrl, String apiKey, String providerId) {
        AiConfigModel config = this.config();
        AiProviderModel provider = StrUtil.isNotBlank(providerId) ? findProvider(providerId) : null;
        LlmProtocol llmProtocol;
        if (StrUtil.isNotBlank(protocol)) {
            llmProtocol = LlmProtocol.parse(protocol);
        } else if (provider != null) {
            llmProtocol = LlmProtocol.parse(provider.getProtocol());
        } else {
            llmProtocol = this.protocol();
        }
        Assert.notNull(llmProtocol, I18nMessageUtil.get("i18n.ai_config_protocol_invalid.3f71"));
        String url = StrUtil.isNotBlank(baseUrl) ? StrUtil.trim(baseUrl)
            : StrUtil.trim(provider != null ? provider.getBaseUrl() : config.getBaseUrl());
        Assert.hasText(url, I18nMessageUtil.get("i18n.ai_models_fetch_url_required.4c2e"));
        String lower = url.toLowerCase();
        Assert.isTrue(lower.startsWith("http://") || lower.startsWith("https://"), I18nMessageUtil.get("i18n.ai_config_url_invalid.d6a4"));
        String key;
        if (StrUtil.isNotBlank(apiKey)) {
            key = StrUtil.trim(apiKey);
        } else {
            String cipher = provider != null ? provider.getApiKeyCipher() : config.getApiKeyCipher();
            if (StrUtil.isNotBlank(cipher)) {
                try {
                    key = AiSecretCipher.decrypt(cipher);
                } catch (Exception e) {
                    throw new LlmException(LlmErrorCode.NOT_CONFIGURED, I18nMessageUtil.get("i18n.ai_api_key_decrypt_failed.1c5e"));
                }
            } else {
                key = StrUtil.EMPTY;
            }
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
     * 前端读取视图：apiKey 只回是否已配置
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
        json.put("builtinPrompt", this.builtinPrompt());
        json.put("historyLimit", this.historyLimit());
        json.put("maxTokens", this.maxTokens());
        json.put("temperature", this.temperature());
        json.put("rateLimitPerMinute", this.rateLimit());
        json.put("providers", providersView());
        json.put("prompts", promptsView());
        json.put("defaultProviderId", this.defaultProviderId());
        json.put("defaultModel", this.defaultModel());
        json.put("thinking", this.defaultThinking());
        json.put("contextWindow", this.contextWindow());
        json.put("compressionEnabled", this.compressionEnabled());
        json.put("compressionThreshold", this.compressionThreshold());
        json.put("compressionKeepMessages", this.compressionKeepMessages());
        return json;
    }

    private List<JSONObject> providersView() {
        List<JSONObject> rows = new ArrayList<>();
        for (AiProviderModel provider : providers()) {
            JSONObject row = new JSONObject();
            row.put("id", provider.getId());
            row.put("name", provider.getName());
            row.put("protocol", StrUtil.blankToDefault(provider.getProtocol(), LlmProtocol.OPENAI_COMPAT.getCode()));
            row.put("baseUrl", StrUtil.blankToDefault(provider.getBaseUrl(), StrUtil.EMPTY));
            row.put("enabled", !Boolean.FALSE.equals(provider.getEnabled()));
            row.put("apiKeyConfigured", StrUtil.isNotBlank(provider.getApiKeyCipher()));
            List<JSONObject> models = new ArrayList<>();
            if (provider.getModels() != null) {
                for (AiModelConfig model : provider.getModels()) {
                    JSONObject m = new JSONObject();
                    m.put("id", model.getId());
                    m.put("name", StrUtil.blankToDefault(model.getName(), StrUtil.EMPTY));
                    m.put("contextWindow", model.getContextWindow());
                    m.put("maxTokens", model.getMaxTokens());
                    m.put("thinkingSupported", Boolean.TRUE.equals(model.getThinkingSupported()));
                    m.put("temperature", model.getTemperature());
                    models.add(m);
                }
            }
            row.put("models", models);
            rows.add(row);
        }
        return rows;
    }

    private List<JSONObject> promptsView() {
        List<JSONObject> rows = new ArrayList<>();
        for (AiPromptModel prompt : prompts()) {
            JSONObject row = new JSONObject();
            row.put("id", prompt.getId());
            row.put("name", prompt.getName());
            row.put("content", StrUtil.blankToDefault(prompt.getContent(), StrUtil.EMPTY));
            rows.add(row);
        }
        return rows;
    }

    /**
     * 保存配置。null 表示不修改该字段；apiKey 为空时保持原密文不变，clearApiKey 显式清除
     */
    public void save(Boolean enabled, String protocol, String baseUrl, String model, String apiKey, Boolean clearApiKey,
                     String systemPrompt, Integer historyLimit, Integer maxTokens, Double temperature, Integer rateLimitPerMinute) {
        this.save(enabled, protocol, baseUrl, model, apiKey, clearApiKey, systemPrompt, historyLimit, maxTokens, temperature,
            rateLimitPerMinute, null, null, null, null, null, null, null, null, null);
    }

    /**
     * 保存完整配置（含多提供商、模型、快捷提示词与上下文压缩参数）
     */
    public void save(Boolean enabled, String protocol, String baseUrl, String model, String apiKey, Boolean clearApiKey,
                     String systemPrompt, Integer historyLimit, Integer maxTokens, Double temperature, Integer rateLimitPerMinute,
                     String providersJson, String promptsJson, String defaultProviderId, String defaultModel, String thinking,
                     Integer contextWindow, Boolean compressionEnabled, Integer compressionThreshold, Integer compressionKeepMessages) {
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
        if (providersJson != null) {
            List<AiProviderModel> providers = this.parseProviders(providersJson, config.getProviders(), config.getApiKeyCipher());
            config.setProviders(providers);
            if (providers.isEmpty()) {
                // 显式清空提供商后不再回退旧单提供商字段
                config.setBaseUrl(null);
                config.setModel(null);
                config.setApiKeyCipher(null);
                config.setDefaultProviderId(null);
                config.setDefaultModel(null);
            } else {
                this.applyDefaults(config, providers, defaultProviderId, defaultModel);
            }
        } else {
            if (defaultProviderId != null) {
                config.setDefaultProviderId(StrUtil.trim(defaultProviderId));
            }
            if (defaultModel != null) {
                config.setDefaultModel(StrUtil.trim(defaultModel));
            }
        }
        if (promptsJson != null) {
            config.setPrompts(this.parsePrompts(promptsJson));
        }
        if (thinking != null) {
            Assert.isTrue(isValidThinking(thinking), I18nMessageUtil.get("i18n.ai_config_thinking_invalid.9a3d"));
            config.setThinking(normalizeThinking(thinking));
        }
        if (contextWindow != null) {
            Assert.isTrue(contextWindow >= MIN_CONTEXT_WINDOW && contextWindow <= MAX_CONTEXT_WINDOW,
                I18nMessageUtil.get("i18n.ai_config_context_window_invalid.2c8f"));
            config.setContextWindow(contextWindow);
        }
        if (compressionEnabled != null) {
            config.setCompressionEnabled(compressionEnabled);
        }
        if (compressionThreshold != null) {
            Assert.isTrue(compressionThreshold >= MIN_COMPRESSION_THRESHOLD && compressionThreshold <= MAX_COMPRESSION_THRESHOLD,
                I18nMessageUtil.get("i18n.ai_config_compression_threshold_invalid.5d7e"));
            config.setCompressionThreshold(compressionThreshold);
        }
        if (compressionKeepMessages != null) {
            Assert.isTrue(compressionKeepMessages >= MIN_COMPRESSION_KEEP_MESSAGES && compressionKeepMessages <= MAX_COMPRESSION_KEEP_MESSAGES,
                I18nMessageUtil.get("i18n.ai_config_compression_keep_invalid.8b1c"));
            config.setCompressionKeepMessages(compressionKeepMessages);
        }
        this.saveContext(config, systemPrompt, historyLimit);
        this.saveOutput(config, maxTokens, temperature);
        if (rateLimitPerMinute != null) {
            Assert.isTrue(rateLimitPerMinute >= 1 && rateLimitPerMinute <= MAX_RATE_LIMIT_PER_MINUTE,
                I18nMessageUtil.get("i18n.ai_config_rate_invalid.e3b8"));
            config.setRateLimitPerMinute(rateLimitPerMinute);
        }
        this.mirrorLegacyFields(config);
        systemParametersServer.upsert(AiConfigModel.ID, config, "Jpom assistant model config");
    }

    private void applyDefaults(AiConfigModel config, List<AiProviderModel> providers, String defaultProviderId, String defaultModel) {
        String providerId = StrUtil.isNotBlank(defaultProviderId) ? StrUtil.trim(defaultProviderId) : config.getDefaultProviderId();
        AiProviderModel provider = null;
        for (AiProviderModel item : providers) {
            if (StrUtil.equals(providerId, item.getId())) {
                provider = item;
                break;
            }
        }
        if (provider == null && !providers.isEmpty()) {
            provider = providers.get(0);
        }
        config.setDefaultProviderId(provider == null ? null : provider.getId());
        String modelId = StrUtil.isNotBlank(defaultModel) ? StrUtil.trim(defaultModel) : config.getDefaultModel();
        AiModelConfig model = findModel(provider, modelId);
        if (model == null && provider != null && provider.getModels() != null && !provider.getModels().isEmpty()) {
            model = provider.getModels().get(0);
        }
        config.setDefaultModel(model == null ? null : model.getId());
    }

    private List<AiProviderModel> parseProviders(String providersJson, List<AiProviderModel> existingProviders, String legacyApiKeyCipher) {
        JSONArray array;
        try {
            array = JSON.parseArray(providersJson);
        } catch (Exception e) {
            throw new IllegalArgumentException(I18nMessageUtil.get("i18n.ai_config_provider_invalid.3e7b"));
        }
        if (array == null) {
            return new ArrayList<>();
        }
        Assert.isTrue(array.size() <= MAX_PROVIDERS, I18nMessageUtil.get("i18n.ai_config_provider_too_many.4f1d"));
        List<AiProviderModel> result = new ArrayList<>();
        List<String> seenIds = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            JSONObject obj = array.getJSONObject(i);
            if (obj == null) {
                continue;
            }
            AiProviderModel provider = new AiProviderModel();
            String id = StrUtil.trim(obj.getString("id"));
            if (StrUtil.isBlank(id) || seenIds.contains(id)) {
                id = IdUtil.fastSimpleUUID();
            }
            seenIds.add(id);
            provider.setId(id);
            String name = StrUtil.trim(obj.getString("name"));
            provider.setName(StrUtil.isBlank(name) ? "未命名提供商" : StrUtil.sub(name, 0, 200));
            LlmProtocol protocol = LlmProtocol.parse(obj.getString("protocol"));
            Assert.notNull(protocol, I18nMessageUtil.get("i18n.ai_config_protocol_invalid.3f71"));
            provider.setProtocol(protocol.getCode());
            String baseUrl = StrUtil.trim(obj.getString("baseUrl"));
            if (StrUtil.isNotBlank(baseUrl)) {
                Assert.isTrue(baseUrl.length() <= MAX_BASE_URL_LENGTH, I18nMessageUtil.get("i18n.ai_config_url_invalid.d6a4"));
                String lower = baseUrl.toLowerCase();
                Assert.isTrue(lower.startsWith("http://") || lower.startsWith("https://"), I18nMessageUtil.get("i18n.ai_config_url_invalid.d6a4"));
            }
            provider.setBaseUrl(baseUrl);
            provider.setEnabled(!Boolean.FALSE.equals(obj.getBoolean("enabled")));
            AiProviderModel existing = findExistingProvider(existingProviders, id);
            String cipher = existing == null ? null : existing.getApiKeyCipher();
            if (StrUtil.isBlank(cipher) && LEGACY_PROVIDER_ID.equals(id)) {
                // 旧单提供商配置首次以多提供商列表保存时，保留原密文
                cipher = legacyApiKeyCipher;
            }
            if (Boolean.TRUE.equals(obj.getBoolean("clearApiKey"))) {
                cipher = null;
            }
            String plainKey = obj.getString("apiKey");
            if (StrUtil.isNotBlank(plainKey)) {
                cipher = AiSecretCipher.encrypt(StrUtil.trim(plainKey));
            }
            provider.setApiKeyCipher(cipher);
            provider.setModels(this.parseModels(obj.getJSONArray("models")));
            result.add(provider);
        }
        return result;
    }

    private static AiProviderModel findExistingProvider(List<AiProviderModel> existingProviders, String id) {
        if (existingProviders == null) {
            return null;
        }
        for (AiProviderModel provider : existingProviders) {
            if (StrUtil.equals(id, provider.getId())) {
                return provider;
            }
        }
        return null;
    }

    private List<AiModelConfig> parseModels(JSONArray array) {
        List<AiModelConfig> models = new ArrayList<>();
        if (array == null) {
            return models;
        }
        Assert.isTrue(array.size() <= MAX_MODELS_PER_PROVIDER, I18nMessageUtil.get("i18n.ai_config_model_too_many.6a2c"));
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            JSONObject obj = array.getJSONObject(i);
            if (obj == null) {
                continue;
            }
            String id = StrUtil.trim(obj.getString("id"));
            if (StrUtil.isBlank(id) || seen.contains(id)) {
                continue;
            }
            Assert.isTrue(id.length() <= MAX_MODEL_LENGTH, I18nMessageUtil.get("i18n.ai_config_model_invalid.f2c9"));
            seen.add(id);
            AiModelConfig model = new AiModelConfig();
            model.setId(id);
            String name = StrUtil.trim(obj.getString("name"));
            model.setName(StrUtil.isBlank(name) ? id : StrUtil.sub(name, 0, MAX_MODEL_LENGTH));
            Integer contextWindow = obj.getInteger("contextWindow");
            if (contextWindow != null) {
                Assert.isTrue(contextWindow >= MIN_CONTEXT_WINDOW && contextWindow <= MAX_CONTEXT_WINDOW,
                    I18nMessageUtil.get("i18n.ai_config_context_window_invalid.2c8f"));
            }
            model.setContextWindow(contextWindow);
            Integer maxTokens = obj.getInteger("maxTokens");
            if (maxTokens != null) {
                Assert.isTrue(maxTokens >= MIN_MAX_TOKENS && maxTokens <= MAX_MAX_TOKENS,
                    I18nMessageUtil.get("i18n.ai_config_max_tokens_invalid.5da8"));
            }
            model.setMaxTokens(maxTokens);
            model.setThinkingSupported(Boolean.TRUE.equals(obj.getBoolean("thinkingSupported")));
            Double temperature = obj.getDouble("temperature");
            if (temperature != null) {
                Assert.isTrue(temperature >= MIN_TEMPERATURE && temperature <= MAX_TEMPERATURE,
                    I18nMessageUtil.get("i18n.ai_config_temperature_invalid.1b6f"));
            }
            model.setTemperature(temperature);
            models.add(model);
        }
        return models;
    }

    private List<AiPromptModel> parsePrompts(String promptsJson) {
        JSONArray array;
        try {
            array = JSON.parseArray(promptsJson);
        } catch (Exception e) {
            throw new IllegalArgumentException(I18nMessageUtil.get("i18n.ai_config_prompt_invalid.9c4e"));
        }
        List<AiPromptModel> prompts = new ArrayList<>();
        if (array == null) {
            return prompts;
        }
        Assert.isTrue(array.size() <= MAX_PROMPTS, I18nMessageUtil.get("i18n.ai_config_prompt_too_many.2b7f"));
        for (int i = 0; i < array.size(); i++) {
            JSONObject obj = array.getJSONObject(i);
            if (obj == null) {
                continue;
            }
            AiPromptModel prompt = new AiPromptModel();
            String id = StrUtil.trim(obj.getString("id"));
            prompt.setId(StrUtil.isBlank(id) ? IdUtil.fastSimpleUUID() : id);
            String name = StrUtil.trim(obj.getString("name"));
            prompt.setName(StrUtil.isBlank(name) ? "未命名提示词" : StrUtil.sub(name, 0, MAX_PROMPT_NAME_LENGTH));
            String content = StrUtil.nullToEmpty(obj.getString("content"));
            Assert.isTrue(content.length() <= MAX_SYSTEM_PROMPT_LENGTH, I18nMessageUtil.get("i18n.ai_config_system_prompt_invalid.7e42"));
            prompt.setContent(content);
            prompts.add(prompt);
        }
        return prompts;
    }

    private static boolean isValidThinking(String thinking) {
        if (StrUtil.isBlank(thinking)) {
            return true;
        }
        String value = thinking.trim().toLowerCase();
        for (String level : THINKING_LEVELS) {
            if (level.equals(value)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 将默认提供商镜像到旧单提供商字段，保持旧接口/旧前端兼容
     */
    private void mirrorLegacyFields(AiConfigModel config) {
        List<AiProviderModel> providers = config.getProviders();
        if (providers == null || providers.isEmpty()) {
            return;
        }
        AiProviderModel provider = null;
        for (AiProviderModel item : providers) {
            if (StrUtil.equals(config.getDefaultProviderId(), item.getId())) {
                provider = item;
                break;
            }
        }
        if (provider == null) {
            provider = providers.get(0);
        }
        config.setProtocol(StrUtil.blankToDefault(provider.getProtocol(), LlmProtocol.OPENAI_COMPAT.getCode()));
        config.setBaseUrl(provider.getBaseUrl());
        config.setApiKeyCipher(provider.getApiKeyCipher());
        AiModelConfig model = findModel(provider, config.getDefaultModel());
        if (model != null) {
            config.setModel(model.getId());
        }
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
