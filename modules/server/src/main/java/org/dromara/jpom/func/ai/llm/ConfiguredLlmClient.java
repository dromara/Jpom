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

import cn.hutool.core.date.SystemClock;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSONObject;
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
import org.springframework.ai.chat.messages.part.ReasoningPart;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Jpom 助手模型调用实现：基于 Spring AI 2.x 的 {@link ChatModel}（OpenAI 兼容 / Anthropic Messages），
 * 按端点配置（提供商、模型、协议、地址、上下文与输出参数、思考模式）动态构建；工具调用按当前登录用户执行。
 * <p>
 * 工具：把 {@link AgentTool} 适配为 Spring AI ToolCallback，最多 {@value #MAX_TOOL_ROUNDS} 轮工具调用；
 * 工具上下文（用户/工作空间）来自服务端登录态，不信任模型传入。错误统一映射为 {@link LlmException}（不携带密钥与上游响应原文）。
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Service
public class ConfiguredLlmClient implements LlmClient {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(120);
    private static final int MAX_TOOL_ROUNDS = 4;
    private static final int MAX_EVENT_RESULT_LENGTH = 8000;

    private final AiConfigService aiConfigService;
    private final ToolRegistry toolRegistry;
    private final AiToolAuditService toolAuditService;

    public ConfiguredLlmClient(AiConfigService aiConfigService, ToolRegistry toolRegistry, AiToolAuditService toolAuditService) {
        this.aiConfigService = aiConfigService;
        this.toolRegistry = toolRegistry;
        this.toolAuditService = toolAuditService;
    }

    private AiEndpoint resolveEndpoint(LlmChatRequest request) {
        if (StrUtil.isAllBlank(request.getProviderId(), request.getModel(), request.getThinking())) {
            return aiConfigService.requireEndpoint();
        }
        return aiConfigService.requireEndpoint(request.getProviderId(), request.getModel(), request.getThinking());
    }

    @Override
    public LlmChatResult streamChat(LlmChatRequest request, LlmStreamListener listener, BooleanSupplier aborted) {
        AiEndpoint endpoint = resolveEndpoint(request);
        List<Message> messages = createMessages(request.getMessages());
        String mode = normalizeMode(request.getMode());
        ToolCallContext context = new ToolCallContext(request.getUserId(), request.getWorkspaceId(), request.getSessionId(), mode);
        List<ToolCallback> toolCallbacks = createToolCallbacks(context, mode);
        Map<String, ToolCallback> toolMap = new LinkedHashMap<>();
        for (ToolCallback toolCallback : toolCallbacks) {
            toolMap.put(toolCallback.getToolDefinition().name(), toolCallback);
        }
        StringBuilder answer = new StringBuilder();
        StringBuilder reasoning = new StringBuilder();
        List<JSONObject> toolRecords = new ArrayList<>();
        String finishReason = null;
        int toolRounds = 0;
        while (true) {
            ChatModel chatModel = createChatModel(endpoint, toolCallbacks);
            LlmRoundExecutor.RoundResult result = LlmRoundExecutor.streamRound(chatModel, new Prompt(messages), listener, aborted);
            answer.append(result.content);
            reasoning.append(result.reasoning);
            if (result.finishReason != null) {
                finishReason = result.finishReason;
            }
            if (result.aborted) {
                return new LlmChatResult(answer.toString(), reasoning.toString(), toolRecords, finishReason, true);
            }
            if (result.toolCalls.isEmpty()) {
                return new LlmChatResult(answer.toString(), reasoning.toString(), toolRecords, finishReason, false);
            }
            toolRounds++;
            if (toolRounds > MAX_TOOL_ROUNDS) {
                throw new LlmException(LlmErrorCode.UPSTREAM_ERROR, I18nMessageUtil.get("i18n.ai_tool_rounds_exceeded.2b7c"));
            }
            AssistantMessage.Builder<?> assistantBuilder = AssistantMessage.builder()
                .content(result.content)
                .toolCalls(result.toolCalls);
            if (endpoint.thinkingEnabled() && endpoint.protocol() == LlmProtocol.ANTHROPIC && StrUtil.isNotBlank(result.reasoning)) {
                assistantBuilder.reasoning(ReasoningPart.of(result.reasoning));
            }
            messages.add(assistantBuilder.build());
            List<ToolResponseMessage.ToolResponse> responses = new ArrayList<>();
            for (AssistantMessage.ToolCall call : result.toolCalls) {
                listener.onToolCall(call.id(), call.name(), call.arguments());
                ToolExecResult execResult = executeTool(toolMap, call, context);
                listener.onToolResult(call.id(), call.name(), "success".equals(execResult.status),
                    StrUtil.sub(execResult.result, 0, MAX_EVENT_RESULT_LENGTH));
                toolRecords.add(toolRecord(call, execResult));
                responses.add(new ToolResponseMessage.ToolResponse(call.id(), call.name(), execResult.result));
            }
            messages.add(ToolResponseMessage.builder().responses(responses).build());
        }
    }

    @Override
    public LlmChatResult chat(LlmChatRequest request) {
        AiEndpoint endpoint = resolveEndpoint(request);
        List<Message> messages = createMessages(request.getMessages());
        ChatModel chatModel = createChatModel(endpoint, Collections.emptyList());
        try {
            ChatResponse response = chatModel.call(new Prompt(messages));
            String text = "";
            String finishReason = null;
            if (response != null && response.getResult() != null && response.getResult().getOutput() != null) {
                text = StrUtil.nullToEmpty(response.getResult().getOutput().getText());
                if (response.getResult().getMetadata() != null) {
                    finishReason = response.getResult().getMetadata().getFinishReason();
                }
            }
            return new LlmChatResult(text, null, Collections.emptyList(), finishReason, false);
        } catch (Exception e) {
            throw mapException(e);
        }
    }

    private static JSONObject toolRecord(AssistantMessage.ToolCall call, ToolExecResult execResult) {
        JSONObject record = new JSONObject();
        record.put("id", call.id());
        record.put("name", call.name());
        record.put("arguments", call.arguments());
        record.put("status", execResult.status);
        record.put("result", StrUtil.sub(execResult.result, 0, 4000));
        record.put("durationMs", execResult.durationMs);
        return record;
    }

    private static String normalizeMode(String mode) {
        return "operate".equalsIgnoreCase(mode) ? "operate" : "readonly";
    }

    private List<ToolCallback> createToolCallbacks(ToolCallContext context, String mode) {
        List<ToolCallback> callbacks = new ArrayList<>();
        for (AgentTool tool : toolRegistry.list()) {
            if (!"operate".equals(mode) && !tool.readOnly()) {
                // 默认只读会话不向模型暴露写操作工具
                continue;
            }
            callbacks.add(new AgentToolCallback(tool, context));
        }
        return callbacks;
    }

    private ToolExecResult executeTool(Map<String, ToolCallback> toolMap, AssistantMessage.ToolCall call, ToolCallContext context) {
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
        long duration = SystemClock.now() - start;
        toolAuditService.record(context, call.name(), status, duration);
        return new ToolExecResult(result, status, duration);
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
     * 按端点配置构建 Spring AI ChatModel（协议与思考模式差异收口在此）
     */
    static ChatModel createChatModel(AiEndpoint endpoint, List<ToolCallback> toolCallbacks) {
        LlmProtocol protocol = endpoint.protocol() == null ? LlmProtocol.OPENAI_COMPAT : endpoint.protocol();
        if (protocol == LlmProtocol.ANTHROPIC) {
            AnthropicChatOptions.Builder builder = AnthropicChatOptions.builder();
            builder.baseUrl(anthropicBaseUrl(endpoint.baseUrl()));
            builder.apiKey(endpoint.apiKey());
            builder.model(Model.of(endpoint.model()));
            int maxTokens = endpoint.maxTokens() == null ? 1024 : endpoint.maxTokens();
            long thinkingBudget = anthropicThinkingBudget(endpoint.thinking());
            if (endpoint.thinkingEnabled() && thinkingBudget > 0) {
                // Anthropic 扩展思考要求 max_tokens 大于 thinking budget
                maxTokens = (int) Math.max(maxTokens, thinkingBudget + 1024);
                builder.thinkingEnabled(thinkingBudget);
            } else if (endpoint.temperature() != null) {
                builder.temperature(endpoint.temperature());
            }
            builder.maxTokens(maxTokens);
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
        if (endpoint.thinkingEnabled()) {
            builder.reasoningEffort(normalizeThinking(endpoint.thinking()));
        }
        if (!toolCallbacks.isEmpty()) {
            builder.toolCallbacks(toolCallbacks);
        }
        builder.timeout(REQUEST_TIMEOUT).maxRetries(0);
        return OpenAiChatModel.builder().options(builder.build()).build();
    }

    private static String normalizeThinking(String thinking) {
        if (StrUtil.isBlank(thinking)) {
            return "medium";
        }
        String value = thinking.trim().toLowerCase();
        if (StrUtil.equalsAny(value, "low", "medium", "high")) {
            return value;
        }
        return "medium";
    }

    private static long anthropicThinkingBudget(String thinking) {
        if (StrUtil.isBlank(thinking) || "off".equalsIgnoreCase(thinking)) {
            return 0;
        }
        String value = thinking.trim().toLowerCase();
        if ("low".equals(value)) {
            return 1024;
        }
        if ("high".equals(value)) {
            return 8192;
        }
        return 4096;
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

    private static final class ToolExecResult {
        private final String result;
        private final String status;
        private final long durationMs;

        private ToolExecResult(String result, String status, long durationMs) {
            this.result = result;
            this.status = status;
            this.durationMs = durationMs;
        }
    }
}
