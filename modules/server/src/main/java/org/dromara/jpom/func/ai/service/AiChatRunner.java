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

import cn.hutool.core.date.SystemClock;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.ai.llm.AiTokenEstimator;
import org.dromara.jpom.func.ai.llm.LlmChatRequest;
import org.dromara.jpom.func.ai.llm.LlmChatResult;
import org.dromara.jpom.func.ai.llm.LlmClient;
import org.dromara.jpom.func.ai.llm.LlmErrorCode;
import org.dromara.jpom.func.ai.llm.LlmException;
import org.dromara.jpom.func.ai.llm.LlmStreamListener;
import org.dromara.jpom.func.ai.model.AiChatMessageModel;
import org.dromara.jpom.func.ai.model.AiChatSessionModel;
import org.dromara.jpom.func.ai.model.AiChatCallLog;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Jpom 助手对话后台执行：组装上下文（必要时自动压缩）→ 调模型 → 转发 SSE 事件
 * （start / compress / reasoning / chunk / tool_call / tool_result / done）→ 落库结果 → 写审计。
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Slf4j
@Service
public class AiChatRunner {

    private final AiChatMessageService messageService;
    private final LlmClient llmClient;
    private final AiChatAuditService auditService;
    private final AiContextService contextService;
    private final AiChatCallLogService callLogService;
    private final ExecutorService executor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "jpom-ai-chat");
        thread.setDaemon(true);
        return thread;
    });

    public AiChatRunner(AiChatMessageService messageService, LlmClient llmClient, AiChatAuditService auditService,
                        AiContextService contextService, AiChatCallLogService callLogService) {
        this.messageService = messageService;
        this.llmClient = llmClient;
        this.auditService = auditService;
        this.contextService = contextService;
        this.callLogService = callLogService;
    }

    /**
     * 提交一次后台对话
     *
     * @param running     对话上下文
     * @param session     会话（含系统提示词与摘要状态）
     * @param onFinished  结束回调（清理运行中记录）
     */
    public void submit(RunningChat running, AiChatSessionModel session, Runnable onFinished) {
        executor.submit(() -> this.runChat(running, session, onFinished));
    }

    private void runChat(RunningChat running, AiChatSessionModel session, Runnable onFinished) {
        long start = SystemClock.now();
        StringBuilder content = new StringBuilder();
        StringBuilder reasoning = new StringBuilder();
        String status = "success";
        String errorMsg = null;
        int inputTokens = 0;
        int outputTokens = 0;
        boolean compressed = false;
        List<JSONObject> toolCalls = null;
        try {
            this.sendEvent(running.getEmitter(), "start", startData(running));
            AiContextService.ContextResult context = contextService.build(session, running.getEndpoint());
            inputTokens = context.estimatedTokens();
            compressed = context.compressed();
            if (compressed) {
                this.sendEvent(running.getEmitter(), "compress", compressData(context));
            }
            LlmStreamListener listener = new LlmStreamListener() {
                @Override
                public void onDelta(String delta) {
                    content.append(delta);
                    if (!sendEvent(running.getEmitter(), "chunk", chunkData(delta))) {
                        running.abort();
                    }
                }

                @Override
                public void onReasoning(String delta) {
                    reasoning.append(delta);
                    if (!sendEvent(running.getEmitter(), "reasoning", contentData(delta))) {
                        running.abort();
                    }
                }

                @Override
                public void onToolCall(String id, String name, String arguments) {
                    JSONObject data = new JSONObject();
                    data.put("id", id);
                    data.put("name", name);
                    data.put("arguments", arguments);
                    sendEvent(running.getEmitter(), "tool_call", data);
                }

                @Override
                public void onToolResult(String id, String name, boolean success, String result) {
                    JSONObject data = new JSONObject();
                    data.put("id", id);
                    data.put("name", name);
                    data.put("status", success ? "success" : "failed");
                    data.put("result", result);
                    sendEvent(running.getEmitter(), "tool_result", data);
                }
            };
            LlmChatRequest chatRequest = new LlmChatRequest(context.messages(), running.getUser().getId(),
                running.getWorkspaceId(), running.getSessionId(), running.getProviderId(), running.getModel(),
                running.getThinking(), running.getMode());
            LlmChatResult result = llmClient.streamChat(chatRequest, listener, running::isAborted);
            if (result != null) {
                toolCalls = result.getToolCalls();
                if (StrUtil.isNotBlank(result.getReasoning())) {
                    reasoning.setLength(0);
                    reasoning.append(result.getReasoning());
                }
            }
            outputTokens = AiTokenEstimator.estimate(content.toString()) + AiTokenEstimator.estimate(reasoning.toString());
            if (result == null || result.isAborted() || running.isAborted()) {
                status = "stopped";
                errorMsg = I18nMessageUtil.get("i18n.ai_chat_stopped.8b1c");
            }
        } catch (LlmException e) {
            if (running.isAborted()) {
                status = "stopped";
                errorMsg = I18nMessageUtil.get("i18n.ai_chat_stopped.8b1c");
            } else {
                status = "failed";
                errorMsg = StrUtil.blankToDefault(e.getMessage(), I18nMessageUtil.get("i18n.ai_chat_failed.6a4e"));
            }
            log.warn("ai chat failed, code={}", e.getCode() == null ? LlmErrorCode.UPSTREAM_ERROR : e.getCode());
        } catch (Exception e) {
            status = running.isAborted() ? "stopped" : "failed";
            errorMsg = running.isAborted() ? I18nMessageUtil.get("i18n.ai_chat_stopped.8b1c") : I18nMessageUtil.get("i18n.ai_chat_failed.6a4e");
            if (!running.isAborted()) {
                log.error("ai chat unexpected error", e);
            }
        } finally {
            long duration = SystemClock.now() - start;
            this.finishChat(running, content.toString(), reasoning.toString(), toolCalls, status, errorMsg, duration, inputTokens, outputTokens, compressed);
            if (onFinished != null) {
                onFinished.run();
            }
        }
    }

    private void finishChat(RunningChat running, String content, String reasoning, List<JSONObject> toolCalls,
                            String status, String errorMsg, long durationMs, int inputTokens, int outputTokens, boolean compressed) {
        try {
            AiChatMessageModel update = new AiChatMessageModel();
            update.setId(running.getMessageId());
            update.setContent(content);
            update.setReasoningContent(StrUtil.isBlank(reasoning) ? null : reasoning);
            update.setToolCalls(toolCalls == null || toolCalls.isEmpty() ? null : JSON.toJSONString(toolCalls));
            update.setInputTokens(inputTokens);
            update.setOutputTokens(outputTokens);
            update.setStatus(status);
            update.setErrorMsg(StrUtil.sub(errorMsg, 0, 200));
            update.setDurationMs(durationMs);
            messageService.updateById(update);
        } catch (Exception e) {
            log.error("persist ai assistant message failed", e);
        }
        this.sendEvent(running.getEmitter(), "done",
            doneData(running, status, errorMsg, reasoning, toolCalls, inputTokens, outputTokens, compressed));
        try {
            running.getEmitter().complete();
        } catch (Exception ignored) {
            // 前端已停止读取
        }
        auditService.record(running, status, durationMs);
        this.recordCallLog(running, status, errorMsg, durationMs, inputTokens, outputTokens,
            toolCalls == null ? 0 : toolCalls.size());
    }

    private void recordCallLog(RunningChat running, String status, String errorMsg, long durationMs,
                               int inputTokens, int outputTokens, int toolCount) {
        try {
            AiChatCallLog callLog = new AiChatCallLog();
            callLog.setUserId(running.getUser().getId());
            callLog.setUsername(running.getUser().getName());
            callLog.setWorkspaceId(running.getWorkspaceId());
            callLog.setSessionId(running.getSessionId());
            callLog.setMessageId(running.getMessageId());
            callLog.setProviderId(running.getProviderId());
            callLog.setProviderName(running.getEndpoint() == null ? null : running.getEndpoint().providerName());
            callLog.setModel(running.getModel());
            callLog.setThinking(running.getThinking());
            callLog.setMode(running.getMode());
            callLog.setStatus(status);
            callLog.setErrorMsg(StrUtil.sub(errorMsg, 0, 500));
            callLog.setDurationMs(durationMs);
            callLog.setInputTokens(inputTokens);
            callLog.setOutputTokens(outputTokens);
            callLog.setToolCount(toolCount);
            callLog.setIp(running.getIp());
            callLog.setUserAgent(StrUtil.sub(running.getUserAgent(), 0, 500));
            callLog.setCreateTimeMillis(SystemClock.now());
            callLogService.insert(callLog);
        } catch (Exception e) {
            log.warn("write ai call log failed", e);
        }
    }

    private boolean sendEvent(SseEmitter emitter, String event, JSONObject data) {
        try {
            // 以 text/plain 输出 JSON 字符串本身，避免默认 JSON 转换器再包一层字符串（data: "{...}"）
            emitter.send(SseEmitter.event().name(event).data(data.toJSONString(), MediaType.TEXT_PLAIN));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static JSONObject startData(RunningChat running) {
        JSONObject data = new JSONObject();
        data.put("requestId", running.getRequestId());
        data.put("sessionId", running.getSessionId());
        data.put("messageId", running.getMessageId());
        data.put("providerId", running.getProviderId());
        data.put("model", running.getModel());
        data.put("thinking", running.getThinking());
        data.put("mode", running.getMode());
        return data;
    }

    private static JSONObject chunkData(String delta) {
        JSONObject data = new JSONObject();
        data.put("content", delta);
        return data;
    }

    private static JSONObject contentData(String delta) {
        JSONObject data = new JSONObject();
        data.put("content", delta);
        return data;
    }

    private static JSONObject compressData(AiContextService.ContextResult context) {
        JSONObject data = new JSONObject();
        data.put("summary", StrUtil.blankToDefault(context.summary(), StrUtil.EMPTY));
        data.put("estimatedTokens", context.estimatedTokens());
        data.put("inputBudget", context.inputBudget());
        return data;
    }

    private static JSONObject doneData(RunningChat running, String status, String errorMsg, String reasoning,
                                       List<JSONObject> toolCalls, int inputTokens, int outputTokens, boolean compressed) {
        JSONObject data = new JSONObject();
        data.put("requestId", running.getRequestId());
        data.put("sessionId", running.getSessionId());
        data.put("messageId", running.getMessageId());
        data.put("status", status);
        data.put("error", StrUtil.blankToDefault(errorMsg, StrUtil.EMPTY));
        data.put("reasoningContent", StrUtil.blankToDefault(reasoning, StrUtil.EMPTY));
        data.put("toolCalls", toolCalls == null ? new ArrayList<>() : toolCalls);
        data.put("inputTokens", inputTokens);
        data.put("outputTokens", outputTokens);
        data.put("compressed", compressed);
        return data;
    }
}
