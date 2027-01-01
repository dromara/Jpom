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

import cn.hutool.core.util.StrUtil;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.Model;
import com.openai.errors.OpenAIServiceException;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.ai.service.AiConfigService;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.stereotype.Service;
import reactor.core.Disposable;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Jpom 助手模型调用实现：基于 Spring AI 2.x 的 {@link ChatModel}（OpenAI 兼容 / Anthropic Messages），
 * 按系统配置（协议、地址、模型、上下文与输出参数）动态构建；协议与供应商差异由 Spring AI 承担。
 * <p>
 * 对外仍是 {@link LlmClient} 契约（AiChatRunner 不感知 Spring AI），错误统一映射为 {@link LlmException}。
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Service
public class ConfiguredLlmClient implements LlmClient {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(120);

    private final AiConfigService aiConfigService;

    public ConfiguredLlmClient(AiConfigService aiConfigService) {
        this.aiConfigService = aiConfigService;
    }

    @Override
    public LlmChatResult streamChat(LlmChatRequest request, Consumer<String> onDelta, BooleanSupplier aborted) {
        AiEndpoint endpoint = aiConfigService.requireEndpoint();
        ChatModel chatModel = createChatModel(endpoint);
        Prompt prompt = createPrompt(request);
        return stream(chatModel, prompt, onDelta, aborted);
    }

    /**
     * 按端点配置构建 Spring AI ChatModel（每次按当前配置构建，协议差异收口在 Spring AI 内）
     */
    static ChatModel createChatModel(AiEndpoint endpoint) {
        LlmProtocol protocol = endpoint.protocol() == null ? LlmProtocol.OPENAI_COMPAT : endpoint.protocol();
        if (protocol == LlmProtocol.ANTHROPIC) {
            AnthropicChatOptions.Builder builder = AnthropicChatOptions.builder();
            builder.baseUrl(anthropicBaseUrl(endpoint.baseUrl()));
            builder.apiKey(endpoint.apiKey());
            builder.model(Model.of(endpoint.model()));
            if (endpoint.maxTokens() != null) {
                builder.maxTokens(endpoint.maxTokens());
            }
            if (endpoint.temperature() != null) {
                builder.temperature(endpoint.temperature());
            }
            builder.timeout(REQUEST_TIMEOUT).maxRetries(0);
            return AnthropicChatModel.builder().options(builder.build()).build();
        }
        OpenAiChatOptions.Builder builder = OpenAiChatOptions.builder();
        builder.baseUrl(openAiBaseUrl(endpoint.baseUrl()));
        builder.apiKey(endpoint.apiKey());
        builder.model(endpoint.model());
        if (endpoint.maxTokens() != null) {
            builder.maxTokens(endpoint.maxTokens());
        }
        if (endpoint.temperature() != null) {
            builder.temperature(endpoint.temperature());
        }
        builder.timeout(REQUEST_TIMEOUT).maxRetries(0);
        return OpenAiChatModel.builder().options(builder.build()).build();
    }

    private static Prompt createPrompt(LlmChatRequest request) {
        List<Message> messages = new ArrayList<>();
        for (LlmMessage message : request.getMessages()) {
            String role = StrUtil.nullToEmpty(message.role());
            if ("system".equalsIgnoreCase(role)) {
                messages.add(new SystemMessage(message.content()));
            } else if ("assistant".equalsIgnoreCase(role)) {
                messages.add(new AssistantMessage(message.content()));
            } else {
                messages.add(new UserMessage(message.content()));
            }
        }
        return new Prompt(messages);
    }

    /**
     * 订阅 Spring AI 的流式回复（Flux<ChatResponse>），逐段回调并支持中止
     */
    static LlmChatResult stream(ChatModel chatModel, Prompt prompt, Consumer<String> onDelta, BooleanSupplier aborted) {
        StringBuilder content = new StringBuilder();
        String[] finishReason = new String[1];
        AtomicBoolean abortedFlag = new AtomicBoolean(false);
        AtomicReference<Throwable> error = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        Disposable[] disposable = new Disposable[1];
        disposable[0] = chatModel.stream(prompt).subscribe(response -> collect(response, content, onDelta, finishReason),
            throwable -> {
                error.set(throwable);
                latch.countDown();
            }, latch::countDown);
        try {
            while (!latch.await(100, TimeUnit.MILLISECONDS)) {
                if (aborted.getAsBoolean()) {
                    abortedFlag.set(true);
                    dispose(disposable[0]);
                    break;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            abortedFlag.set(true);
            dispose(disposable[0]);
        }
        if (error.get() != null && !abortedFlag.get()) {
            throw mapException(error.get());
        }
        return new LlmChatResult(content.toString(), finishReason[0], abortedFlag.get());
    }

    private static void dispose(Disposable disposable) {
        if (disposable != null) {
            disposable.dispose();
        }
    }

    private static void collect(ChatResponse response, StringBuilder content, Consumer<String> onDelta, String[] finishReason) {
        if (response == null) {
            return;
        }
        Generation result = response.getResult();
        if (result == null) {
            return;
        }
        AssistantMessage output = result.getOutput();
        String text = output == null ? null : output.getText();
        if (StrUtil.isNotEmpty(text)) {
            content.append(text);
            onDelta.accept(text);
        }
        ChatGenerationMetadata metadata = result.getMetadata();
        if (metadata != null && StrUtil.isNotBlank(metadata.getFinishReason())) {
            finishReason[0] = metadata.getFinishReason();
        }
    }

    /**
     * 将 Spring AI / 供应商 SDK 的异常映射为统一的 {@link LlmErrorCode}（不携带密钥与上游响应原文）
     */
    static LlmException mapException(Throwable throwable) {
        Throwable current = throwable;
        int depth = 0;
        while (current != null && depth++ < 20) {
            if (current instanceof OpenAIServiceException) {
                return mapHttpStatus(((OpenAIServiceException) current).statusCode());
            }
            if (current instanceof AnthropicServiceException) {
                return mapHttpStatus(((AnthropicServiceException) current).statusCode());
            }
            if (current instanceof SocketTimeoutException || current instanceof HttpTimeoutException) {
                return new LlmException(LlmErrorCode.TIMEOUT, I18nMessageUtil.get("i18n.ai_chat_timeout.2f6a"), throwable);
            }
            current = current.getCause();
        }
        String name = throwable.getClass().getSimpleName();
        if (StrUtil.containsIgnoreCase(name, "Timeout")) {
            return new LlmException(LlmErrorCode.TIMEOUT, I18nMessageUtil.get("i18n.ai_chat_timeout.2f6a"), throwable);
        }
        if (StrUtil.containsAnyIgnoreCase(name, "Sse", "InvalidData")) {
            return new LlmException(LlmErrorCode.PROTOCOL_ERROR, I18nMessageUtil.get("i18n.ai_chat_protocol_error.7c5b"), throwable);
        }
        if (throwable instanceof IOException || StrUtil.containsIgnoreCase(name, "IoException")) {
            return new LlmException(LlmErrorCode.NETWORK_ERROR, I18nMessageUtil.get("i18n.ai_chat_network_error.e4d9"), throwable);
        }
        return new LlmException(LlmErrorCode.UPSTREAM_ERROR, I18nMessageUtil.get("i18n.ai_chat_failed.6a4e"), throwable);
    }

    private static LlmException mapHttpStatus(int status) {
        if (status == 401 || status == 403) {
            return new LlmException(LlmErrorCode.AUTH_FAILED, I18nMessageUtil.get("i18n.ai_chat_auth_failed.9a2d"));
        }
        if (status == 404) {
            return new LlmException(LlmErrorCode.NOT_FOUND, I18nMessageUtil.get("i18n.ai_chat_not_found.b8e6"));
        }
        if (status == 429) {
            return new LlmException(LlmErrorCode.RATE_LIMITED, I18nMessageUtil.get("i18n.ai_chat_rate_limited.5f7c"));
        }
        return new LlmException(LlmErrorCode.UPSTREAM_ERROR, StrUtil.format(I18nMessageUtil.get("i18n.ai_chat_upstream_error.3d1a"), status));
    }

    static String openAiBaseUrl(String baseUrl) {
        String url = StrUtil.removeSuffix(StrUtil.trim(baseUrl), "/");
        if (StrUtil.endWith(url, "/chat/completions")) {
            return StrUtil.removeSuffix(url, "/chat/completions");
        }
        return url;
    }

    static String anthropicBaseUrl(String baseUrl) {
        String url = StrUtil.removeSuffix(StrUtil.trim(baseUrl), "/");
        if (StrUtil.endWith(url, "/messages")) {
            url = StrUtil.removeSuffix(url, "/messages");
        }
        // Anthropic SDK 自行拼接 /v1/messages，配置里的 /v1 需去掉（保持对用户仍可填 .../v1）
        if (StrUtil.endWith(url, "/v1")) {
            url = StrUtil.removeSuffix(url, "/v1");
        }
        return url;
    }
}
