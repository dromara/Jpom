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

import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.func.ai.llm.AiEndpoint;
import org.dromara.jpom.func.ai.llm.LlmProtocol;
import org.dromara.jpom.func.ai.model.AiConfigModel;
import org.dromara.jpom.service.system.SystemParametersServer;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Field;
import java.security.SecureRandom;
import java.util.List;

/**
 * 多提供商 / 多模型 / 快捷提示词 / 上下文参数配置回归
 *
 * @author jpom
 */
public class AiConfigServiceTest {

    private AiConfigModel configModel;
    private AiConfigService service;

    private void init() {
        try {
            Field keyField = AiSecretCipher.class.getDeclaredField("key");
            keyField.setAccessible(true);
            byte[] key = new byte[32];
            new SecureRandom().nextBytes(key);
            keyField.set(null, key);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        configModel = new AiConfigModel();
        SystemParametersServer server = Mockito.mock(SystemParametersServer.class);
        Mockito.when(server.getConfigDefNewInstance(AiConfigModel.ID, AiConfigModel.class)).thenReturn(configModel);
        service = new AiConfigService(server);
    }

    private static String providersJson() {
        return "["
            + "{\"id\":\"p1\",\"name\":\"Provider A\",\"protocol\":\"openai\",\"baseUrl\":\"https://a.example/v1\",\"apiKey\":\"sk-a\",\"enabled\":true,"
            + "\"models\":[{\"id\":\"m1\",\"name\":\"Model 1\",\"contextWindow\":128000,\"maxTokens\":2048,\"thinkingSupported\":true,\"temperature\":0.3}]},"
            + "{\"id\":\"p2\",\"name\":\"Provider B\",\"protocol\":\"anthropic\",\"baseUrl\":\"https://b.example\",\"apiKey\":\"sk-b\",\"enabled\":true,"
            + "\"models\":[{\"id\":\"m2\",\"name\":\"Model 2\",\"contextWindow\":32000,\"maxTokens\":1024,\"thinkingSupported\":false}]}"
            + "]";
    }

    private static String promptsJson() {
        return "[{\"id\":\"q1\",\"name\":\"运维巡检\",\"content\":\"你是运维巡检助手\"}]";
    }

    @Test
    public void testMultiProviderSaveAndResolve() {
        init();
        service.save(true, null, null, null, null, null, "全局提示词", 20, 1024, 0.7d, 20,
            providersJson(), promptsJson(), "p1", "m1", "off", 64000, true, 80, 6);
        Assertions.assertTrue(service.isConfigured());
        JSONObject view = service.view();
        Assertions.assertEquals(2, view.getJSONArray("providers").size());
        Assertions.assertTrue(view.getJSONArray("providers").getJSONObject(0).getBooleanValue("apiKeyConfigured"));
        Assertions.assertFalse(view.getJSONArray("providers").getJSONObject(0).containsKey("apiKey"));
        Assertions.assertEquals(1, view.getJSONArray("prompts").size());
        Assertions.assertEquals("m1", view.getString("defaultModel"));
        Assertions.assertEquals(64000, view.getIntValue("contextWindow"));
        Assertions.assertEquals(80, view.getIntValue("compressionThreshold"));
        // 模型级参数优先
        AiEndpoint endpoint = service.requireEndpoint("p1", "m1", "high");
        Assertions.assertEquals(LlmProtocol.OPENAI_COMPAT, endpoint.protocol());
        Assertions.assertEquals("https://a.example/v1", endpoint.baseUrl());
        Assertions.assertEquals("sk-a", endpoint.apiKey());
        Assertions.assertEquals("m1", endpoint.model());
        Assertions.assertEquals(2048, endpoint.maxTokens());
        Assertions.assertEquals(0.3d, endpoint.temperature());
        Assertions.assertEquals(128000, endpoint.contextWindow());
        Assertions.assertEquals("high", endpoint.thinking());
        Assertions.assertTrue(endpoint.thinkingSupported());
        // 不支持思考的模型强制 off
        AiEndpoint endpoint2 = service.requireEndpoint("p2", "m2", "high");
        Assertions.assertEquals(LlmProtocol.ANTHROPIC, endpoint2.protocol());
        Assertions.assertEquals("off", endpoint2.thinking());
        Assertions.assertFalse(endpoint2.thinkingSupported());
        // 默认提供商/模型
        AiEndpoint defaultEndpoint = service.requireEndpoint();
        Assertions.assertEquals("m1", defaultEndpoint.model());
    }

    @Test
    public void testLegacySingleProviderStillWorks() {
        init();
        configModel.setEnabled(true);
        configModel.setBaseUrl("https://legacy.example/v1");
        configModel.setModel("legacy-model");
        configModel.setApiKeyCipher(AiSecretCipher.encrypt("sk-legacy"));
        Assertions.assertTrue(service.isConfigured());
        List<?> providers = service.providers();
        Assertions.assertEquals(1, providers.size());
        AiEndpoint endpoint = service.requireEndpoint();
        Assertions.assertEquals("legacy-model", endpoint.model());
        Assertions.assertEquals("sk-legacy", endpoint.apiKey());
        Assertions.assertEquals(AiConfigService.DEFAULT_CONTEXT_WINDOW, endpoint.contextWindow());
    }

    @Test
    public void testLegacyCipherPreservedOnFirstProviderSave() {
        init();
        configModel.setEnabled(true);
        configModel.setBaseUrl("https://legacy.example/v1");
        configModel.setModel("legacy-model");
        configModel.setApiKeyCipher(AiSecretCipher.encrypt("sk-legacy"));
        String provider = "[{\"id\":\"default\",\"name\":\"默认提供商\",\"protocol\":\"openai\",\"baseUrl\":\"https://legacy.example/v1\",\"enabled\":true,"
            + "\"models\":[{\"id\":\"legacy-model\"}]}]";
        service.save(null, null, null, null, null, null, null, null, null, null, null,
            provider, null, "default", "legacy-model", "off", null, null, null, null);
        AiEndpoint endpoint = service.requireEndpoint("default", "legacy-model", "off");
        Assertions.assertEquals("sk-legacy", endpoint.apiKey());
    }

    @Test
    public void testApiKeyPreservedWhenProviderSavedWithoutNewKey() {
        init();
        service.save(true, null, null, null, null, null, null, null, null, null, null,
            providersJson(), promptsJson(), "p1", "m1", "off", 64000, true, 80, 6);
        // 再次保存：不带 apiKey，按 id 保留密文
        String withoutKeys = "[{\"id\":\"p1\",\"name\":\"Provider A\",\"protocol\":\"openai\",\"baseUrl\":\"https://a.example/v1\",\"enabled\":true,"
            + "\"models\":[{\"id\":\"m1\",\"thinkingSupported\":true}]}]";
        service.save(null, null, null, null, null, null, null, null, null, null, null,
            withoutKeys, null, "p1", "m1", "off", null, null, null, null);
        AiEndpoint endpoint = service.requireEndpoint("p1", "m1", "off");
        Assertions.assertEquals("sk-a", endpoint.apiKey());
        Assertions.assertEquals(1, service.providers().size());
        // 提示词未传时保持原值
        Assertions.assertEquals(1, service.prompts().size());
    }
}
