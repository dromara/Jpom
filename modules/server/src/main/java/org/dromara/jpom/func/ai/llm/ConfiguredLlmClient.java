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
import cn.hutool.core.date.SystemClock;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.Model;
import com.openai.errors.OpenAIServiceException;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.ai.service.AiConfigService;
import org.dromara.jpom.func.ai.service.AiToolAuditService;
import org.dromara.jpom.func.ai.tool.AgentTool;
import org.dromara.jpom.func.ai.tool.AgentToolCallback;
import org.dromara.jpom.func.ai.tool.ToolCallContext;
import org.dromara.jpom.func.ai.tool.ToolRegistry;
import org.dromara.jpom.func.ai.tool.ToolSupport;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Jpom 助手模型调用实现：基于 Spring AI 2.x 的 {@link ChatModel}（OpenAI 兼容 / Anthropic Messages），
 * 按系统配置（协议、地址、模型、上下文与输出参数）动态构建；工具调用（agent loop）按当前登录用户执行。
 * <p>
 * 工具：把 {@link org.dromara.jpom.func.ai.tool.AgentTool} 适配为 Spring AI ToolCallback，
 * 最多 {@value #MAX_TOOL_ROUNDS} 轮工具调用；工具上下文（用户/工作空间）来自服务端登录态，不信任模型传入。
 * 错误统一映射为 {@link LlmException}（不携带密钥与上游响应原文）。
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Service
public class ConfiguredLlmClient implements LlmClient {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(120);
    private static final int MAX_TOOL_ROUNDS = 4;

    private final AiConfigService aiConfigService;
    private final ToolRegistry toolRegistry;
    private final AiToolAuditService toolAuditService;

    public ConfiguredLlmClient(AiConfigService aiConfigService, ToolRegistry toolRegistry, AiToolAuditService toolAuditService) {
        this.aiConfigService = aiConfigService;
        this.toolRegistry = toolRegistry;
        this.toolAuditService = toolAuditService;
    }

    @Override
    public LlmChatResult streamChat(LlmChatRequest request, Consumer<String> onDelta, BooleanSupplier aborted) {
        AiEndpoint endpoint = aiConfigService.requireEndpoint();
        List<Message> messages = createMessages(request.getMessages());
        ToolCallContext context = new ToolCallContext(request.getUserId(), request.getWorkspaceId(), request.getSessionId());
        List<ToolCallback> toolCallbacks = createToolCallbacks(context);
        Map<String, ToolCallback> toolMap = new LinkedHashMap<>();
        for (ToolCallback toolCallback : toolCallbacks) {
            toolMap.put(toolCallback.getToolDefinition().name(), toolCallback);
        }
        StringBuilder answer = new StringBuilder();
        String finishReason = null;
        int toolRounds = 0;
        while (true) {
            ChatModel chatModel = createChatModel(endpoint, toolCallbacks);
            LlmRoundExecutor.RoundResult result = LlmRoundExecutor.streamRound(chatModel, new Prompt(messages), onDelta, aborted);
            answer.append(result.content);
            if (result.finishReason != null) {
                finishReason = result.finishReason;
            }
            if (result.aborted) {
                return new LlmChatResult(answer.toString(), finishReason, true);
            }
            if (result.toolCalls.isEmpty()) {
                return new LlmChatResult(answer.toString(), finishReason, false);
            }
            toolRounds++;
            if (toolRounds > MAX_TOOL_ROUNDS) {
                throw new LlmException(LlmErrorCode.UPSTREAM_ERROR, I18nMessageUtil.get("i18n.ai_tool_rounds_exceeded.2b7c"));
            }
            messages.add(AssistantMessage.builder().content(result.content).toolCalls(result.toolCalls).build());
            List<ToolResponseMessage.ToolResponse> responses = new ArrayList<>();
            for (AssistantMessage.ToolCall call : result.toolCalls) {
                responses.add(new ToolResponseMessage.ToolResponse(call.id(), call.name(), executeTool(toolMap, call, context)));
            }
            messages.add(ToolResponseMessage.builder().responses(responses).build());
        }
    }

    private List<ToolCallback> createToolCallbacks(ToolCallContext context) {
        List<ToolCallback> callbacks = new ArrayList<>();
        for (AgentTool tool : toolRegistry.list()) {
            callbacks.add(new AgentToolCallback(tool, context));
        }
        return callbacks;
    }

    private String executeTool(Map<String, ToolCallback> toolMap, AssistantMessage.ToolCall call, ToolCallContext context) {
        long start = SystemClock.now();
        String result;
        String status = "success";
        ToolCallback toolCallback = toolMap.get(call.name());
        if (toolCallback == null) {
            result = ToolSupport.error("未知工具：" + call.name());
            status = "failed";
        } else {
            try {
                result = toolCallback.call(call.arguments());
                if (result != null && result.contains("\"ok\":false")) {
                    status = "failed";
                }
            } catch (Exception e) {
                result = ToolSupport.error("工具执行失败");
                status = "failed";
            }
        }
        toolAuditService.record(context, call.name(), status, SystemClock.now() - start);
        return result;
    }

    private static List<Message> createMessages(List<LlmMessage> source) {
        List<Message> messages = new ArrayList<>();
        for (LlmMessage message : source) {
            String role = StrUtil.nullToEmpty(message.role());
            if ("system".equalsIgnoreCase(role)) {
                messages.add(new SystemMessage(message.content()));
            } else if ("assistant".equalsIgnoreCase(role)) {
                messages.add(new AssistantMessage(message.content()));
            } else {
                messages.add(new UserMessage(message.content()));
            }
        }
        return messages;
    }

    /**
     * 按端点配置构建 Spring AI ChatModel（协议差异收口在 Spring AI 内）
     */
    static ChatModel createChatModel(AiEndpoint endpoint, List<ToolCallback> toolCallbacks) {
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
            if (!toolCallbacks.isEmpty()) {
                builder.toolCallbacks(toolCallbacks);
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
        if (!toolCallbacks.isEmpty()) {
            builder.toolCallbacks(toolCallbacks);
        }
        builder.timeout(REQUEST_TIMEOUT).maxRetries(0);
        return OpenAiChatModel.builder().options(builder.build()).build();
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
