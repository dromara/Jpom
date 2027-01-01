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
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.ai.llm.LlmChatRequest;
import org.dromara.jpom.func.ai.llm.LlmChatResult;
import org.dromara.jpom.func.ai.llm.LlmClient;
import org.dromara.jpom.func.ai.llm.LlmErrorCode;
import org.dromara.jpom.func.ai.llm.LlmException;
import org.dromara.jpom.func.ai.llm.LlmMessage;
import org.dromara.jpom.func.ai.model.AiChatMessageModel;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Jpom 助手对话后台执行：调模型 → 转发 SSE 事件（start / chunk / done）→ 落库结果 → 写审计。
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
    private final ExecutorService executor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "jpom-ai-chat");
        thread.setDaemon(true);
        return thread;
    });

    public AiChatRunner(AiChatMessageService messageService, LlmClient llmClient, AiChatAuditService auditService) {
        this.messageService = messageService;
        this.llmClient = llmClient;
        this.auditService = auditService;
    }

    /**
     * 提交一次后台对话
     *
     * @param running     对话上下文
     * @param llmMessages 传给模型的消息列表
     * @param onFinished  结束回调（清理运行中记录）
     */
    public void submit(RunningChat running, List<LlmMessage> llmMessages, Runnable onFinished) {
        executor.submit(() -> this.runChat(running, llmMessages, onFinished));
    }

    private void runChat(RunningChat running, List<LlmMessage> llmMessages, Runnable onFinished) {
        long start = SystemClock.now();
        StringBuilder content = new StringBuilder();
        String status = "success";
        String errorMsg = null;
        try {
            this.sendEvent(running.getEmitter(), "start", startData(running));
            LlmChatRequest chatRequest = new LlmChatRequest(llmMessages, running.getUser().getId(), running.getWorkspaceId(), running.getSessionId());
            LlmChatResult result = llmClient.streamChat(chatRequest, delta -> {
                content.append(delta);
                if (!this.sendEvent(running.getEmitter(), "chunk", chunkData(delta))) {
                    running.abort();
                }
            }, running::isAborted);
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
            this.finishChat(running, content.toString(), status, errorMsg, duration);
            if (onFinished != null) {
                onFinished.run();
            }
        }
    }

    private void finishChat(RunningChat running, String content, String status, String errorMsg, long durationMs) {
        try {
            AiChatMessageModel update = new AiChatMessageModel();
            update.setId(running.getMessageId());
            update.setContent(content);
            update.setStatus(status);
            update.setErrorMsg(StrUtil.sub(errorMsg, 0, 200));
            update.setDurationMs(durationMs);
            messageService.updateById(update);
        } catch (Exception e) {
            log.error("persist ai assistant message failed", e);
        }
        this.sendEvent(running.getEmitter(), "done", doneData(running, status, errorMsg));
        try {
            running.getEmitter().complete();
        } catch (Exception ignored) {
            // 前端已停止读取
        }
        auditService.record(running, status, durationMs);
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
        return data;
    }

    private static JSONObject chunkData(String delta) {
        JSONObject data = new JSONObject();
        data.put("content", delta);
        return data;
    }

    private static JSONObject doneData(RunningChat running, String status, String errorMsg) {
        JSONObject data = new JSONObject();
        data.put("requestId", running.getRequestId());
        data.put("sessionId", running.getSessionId());
        data.put("messageId", running.getMessageId());
        data.put("status", status);
        data.put("error", StrUtil.blankToDefault(errorMsg, StrUtil.EMPTY));
        return data;
    }
}
