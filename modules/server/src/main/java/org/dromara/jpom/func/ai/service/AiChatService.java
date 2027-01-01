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
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.ai.llm.LlmMessage;
import org.dromara.jpom.func.ai.tool.AiBuiltinSkill;
import org.dromara.jpom.func.ai.model.AiChatMessageModel;
import org.dromara.jpom.func.ai.model.AiChatSessionModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.service.user.UserBindWorkspaceService;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Jpom 助手对话编排：权限与开关校验 → 限流 → 会话/消息落库 → 交给后台流式执行（见 {@link AiChatRunner}）
 * <p>
 * 消息正文不写日志、不写操作审计；模型调用只依赖 {@code LlmClient} 契约。
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Slf4j
@Service
public class AiChatService {

    public static final int MAX_MESSAGE_LENGTH = 4000;
    private static final long SSE_TIMEOUT_MILLIS = 180_000L;

    private final AiChatSessionService sessionService;
    private final AiChatMessageService messageService;
    private final AiConfigService configService;
    private final AiRateLimiter rateLimiter;
    private final UserBindWorkspaceService userBindWorkspaceService;
    private final AiChatRunner chatRunner;
    private final Map<String, RunningChat> runningChats = new ConcurrentHashMap<>();

    public AiChatService(AiChatSessionService sessionService,
                         AiChatMessageService messageService,
                         AiConfigService configService,
                         AiRateLimiter rateLimiter,
                         UserBindWorkspaceService userBindWorkspaceService,
                         AiChatRunner chatRunner) {
        this.sessionService = sessionService;
        this.messageService = messageService;
        this.configService = configService;
        this.rateLimiter = rateLimiter;
        this.userBindWorkspaceService = userBindWorkspaceService;
        this.chatRunner = chatRunner;
    }

    /**
     * 是否有 Jpom 助手权限（fail-closed：无法判定即拒绝）
     */
    public boolean permitted(UserModel user, String workspaceId) {
        if (user == null) {
            return false;
        }
        if (user.isSuperSystemUser()) {
            return true;
        }
        return userBindWorkspaceService.exists(user, workspaceId + StrUtil.DASHED + MethodFeature.AI_CHAT.name());
    }

    /**
     * 前端入口状态：只回服务端显式字段（enabled / configured / permitted）
     */
    public JSONObject status(UserModel user, String workspaceId) {
        JSONObject json = new JSONObject();
        json.put("enabled", configService.isEnabled());
        json.put("configured", configService.isConfigured());
        json.put("permitted", this.permitted(user, workspaceId));
        return json;
    }

    /**
     * 发起一次对话：校验通过后落库并返回 SSE 流句柄
     */
    public AiChatStream send(UserModel user, String workspaceId, String sessionId, String content, String ip, String userAgent) {
        Assert.state(configService.isEnabled(), I18nMessageUtil.get("i18n.ai_not_enabled.2a8e"));
        Assert.state(configService.isConfigured(), I18nMessageUtil.get("i18n.ai_not_configured.c3f1"));
        Assert.state(rateLimiter.tryAcquire(user.getId(), configService.rateLimit()), I18nMessageUtil.get("i18n.ai_rate_limited.6b7e"));
        String trimmed = StrUtil.trim(content);
        Assert.hasText(trimmed, I18nMessageUtil.get("i18n.ai_message_empty.f1a2"));
        Assert.isTrue(trimmed.length() <= MAX_MESSAGE_LENGTH,
            StrUtil.format(I18nMessageUtil.get("i18n.ai_message_too_long.8c3d"), MAX_MESSAGE_LENGTH));
        AiChatSessionModel session = this.resolveSession(user, sessionId, trimmed);
        long now = SystemClock.now();
        AiChatMessageModel userMessage = this.newMessage(session, user, "user", trimmed, "success", now);
        messageService.insert(userMessage);
        AiChatMessageModel assistantMessage = this.newMessage(session, user, "assistant", StrUtil.EMPTY, "streaming", now + 1);
        messageService.insert(assistantMessage);
        AiChatSessionModel sessionUpdate = new AiChatSessionModel();
        sessionUpdate.setId(session.getId());
        sessionUpdate.setLastMessageTime(now);
        sessionService.updateById(sessionUpdate);
        List<LlmMessage> llmMessages = this.buildLlmMessages(session.getId());
        String requestId = IdUtil.fastSimpleUUID();
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MILLIS);
        RunningChat running = new RunningChat(requestId, session.getId(), assistantMessage.getId(), user, workspaceId, ip, userAgent, emitter, session.getModel());
        runningChats.put(requestId, running);
        chatRunner.submit(running, llmMessages, () -> runningChats.remove(requestId));
        return new AiChatStream(requestId, session.getId(), assistantMessage.getId(), emitter);
    }

    private AiChatMessageModel newMessage(AiChatSessionModel session, UserModel user, String role, String content, String status, long createTimeMillis) {
        AiChatMessageModel message = new AiChatMessageModel();
        message.setSessionId(session.getId());
        message.setUserId(user.getId());
        message.setRole(role);
        message.setContent(content);
        message.setStatus(status);
        message.setModel(session.getModel());
        message.setCreateTimeMillis(createTimeMillis);
        return message;
    }

    private AiChatSessionModel resolveSession(UserModel user, String sessionId, String content) {
        if (StrUtil.isNotEmpty(sessionId)) {
            AiChatSessionModel session = sessionService.getByUser(sessionId, user.getId());
            Assert.notNull(session, I18nMessageUtil.get("i18n.ai_session_not_found.4e9c"));
            return session;
        }
        AiChatSessionModel session = new AiChatSessionModel();
        session.setUserId(user.getId());
        session.setTitle(StrUtil.sub(content, 0, 50));
        session.setModel(configService.currentModel());
        session.setLastMessageTime(SystemClock.now());
        sessionService.insert(session);
        return session;
    }

    private List<LlmMessage> buildLlmMessages(String sessionId) {
        List<AiChatMessageModel> history = messageService.listBySession(sessionId);
        List<LlmMessage> reversed = new ArrayList<>();
        int count = 0;
        int historyLimit = configService.historyLimit();
        for (int i = history.size() - 1; i >= 0 && count < historyLimit; i--) {
            AiChatMessageModel item = history.get(i);
            if (!StrUtil.equalsAny(item.getRole(), "user", "assistant") || StrUtil.isBlank(item.getContent())) {
                // 跳过正在生成的助手占位与空回复
                continue;
            }
            reversed.add(new LlmMessage(item.getRole(), item.getContent()));
            count++;
        }
        Collections.reverse(reversed);
        List<LlmMessage> messages = new ArrayList<>(reversed.size() + 1);
        // 系统提示词 = 管理员配置的提示词 + 内置官方 skill（能力清单与安全规范）
        messages.add(new LlmMessage("system", configService.systemPrompt() + "\n\n" + AiBuiltinSkill.text()));
        messages.addAll(reversed);
        return messages;
    }

    /**
     * 停止一次进行中的对话
     */
    public boolean stop(UserModel user, String requestId) {
        if (StrUtil.isBlank(requestId)) {
            return false;
        }
        RunningChat running = runningChats.get(requestId);
        if (running == null) {
            return false;
        }
        if (!user.isSuperSystemUser() && !StrUtil.equals(user.getId(), running.getUser().getId())) {
            return false;
        }
        this.abort(running);
        return true;
    }

    private void abort(RunningChat running) {
        running.abort();
        try {
            running.getEmitter().complete();
        } catch (Exception ignored) {
            // 已经结束
        }
    }

    /**
     * 当前用户的会话列表
     */
    public List<AiChatSessionModel> listSessions(UserModel user) {
        return sessionService.listByUser(user.getId());
    }

    /**
     * 会话消息列表（校验会话归属）
     */
    public List<AiChatMessageModel> listMessages(UserModel user, String sessionId) {
        AiChatSessionModel session = sessionService.getByUser(sessionId, user.getId());
        Assert.notNull(session, I18nMessageUtil.get("i18n.ai_session_not_found.4e9c"));
        return messageService.listBySession(sessionId);
    }

    /**
     * 删除会话（用户显式操作，消息一并物理清理）
     */
    public void deleteSession(UserModel user, String sessionId) {
        AiChatSessionModel session = sessionService.getByUser(sessionId, user.getId());
        Assert.notNull(session, I18nMessageUtil.get("i18n.ai_session_not_found.4e9c"));
        runningChats.values().stream()
            .filter(running -> StrUtil.equals(running.getSessionId(), sessionId))
            .forEach(this::abort);
        messageService.deleteBySession(sessionId);
        sessionService.delByKey(sessionId);
    }
}