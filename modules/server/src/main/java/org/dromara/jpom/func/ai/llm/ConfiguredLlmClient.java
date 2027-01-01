/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.ai.llm;

import org.dromara.jpom.func.ai.service.AiConfigService;
import org.springframework.stereotype.Service;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * 按当前配置的协议选择具体客户端（协议差异只在协议实现类内，业务只依赖 {@link LlmClient}）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Service
public class ConfiguredLlmClient implements LlmClient {

    private final AiConfigService aiConfigService;

    public ConfiguredLlmClient(AiConfigService aiConfigService) {
        this.aiConfigService = aiConfigService;
    }

    @Override
    public LlmChatResult streamChat(LlmChatRequest request, Consumer<String> onDelta, BooleanSupplier aborted) {
        AiEndpoint endpoint = aiConfigService.requireEndpoint();
        LlmProtocol protocol = endpoint.protocol() == null ? LlmProtocol.OPENAI_COMPAT : endpoint.protocol();
        if (protocol == LlmProtocol.ANTHROPIC) {
            return AnthropicLlmClient.stream(endpoint, request, onDelta, aborted);
        }
        return OpenAiCompatibleLlmClient.stream(endpoint, request, onDelta, aborted);
    }
}