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
import org.dromara.jpom.func.ai.model.AiConfigModel;
import org.dromara.jpom.service.system.SystemParametersServer;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

/**
 * Jpom 助手模型配置服务：读写系统参数 {@code AI_CONFIG}，apiKey 只存密文、读接口只回「已配置/未配置」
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
        return new AiEndpoint(StrUtil.trim(config.getBaseUrl()), apiKey, StrUtil.trim(config.getModel()));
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
        json.put("baseUrl", StrUtil.blankToDefault(config.getBaseUrl(), StrUtil.EMPTY));
        json.put("model", StrUtil.blankToDefault(config.getModel(), StrUtil.EMPTY));
        json.put("apiKeyConfigured", StrUtil.isNotBlank(config.getApiKeyCipher()));
        json.put("rateLimitPerMinute", this.rateLimit());
        return json;
    }

    /**
     * 保存配置。apiKey 为空时保持原密文不变；clearApiKey 显式清除
     */
    public void save(Boolean enabled, String baseUrl, String model, String apiKey, Boolean clearApiKey, Integer rateLimitPerMinute) {
        AiConfigModel config = this.config();
        if (enabled != null) {
            config.setEnabled(enabled);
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
        if (rateLimitPerMinute != null) {
            Assert.isTrue(rateLimitPerMinute >= 1 && rateLimitPerMinute <= MAX_RATE_LIMIT_PER_MINUTE,
                I18nMessageUtil.get("i18n.ai_config_rate_invalid.e3b8"));
            config.setRateLimitPerMinute(rateLimitPerMinute);
        }
        systemParametersServer.upsert(AiConfigModel.ID, config, "Jpom assistant model config");
    }
}