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
import org.dromara.jpom.func.ai.llm.AiEndpoint;
import org.dromara.jpom.func.ai.model.AiChatMessageModel;
import org.dromara.jpom.func.ai.model.AiChatSessionModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.service.user.UserBindWorkspaceService;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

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
     * 前端入口状态：只回服务端显式字段（enabled / configured / permitted）+ 模型/提示词/上下文配置视图
     */
    public JSONObject status(UserModel user, String workspaceId) {
        JSONObject json = new JSONObject();
        json.put("enabled", configService.isEnabled());
        json.put("configured", configService.isConfigured());
        json.put("permitted", this.permitted(user, workspaceId));
        JSONObject view = configService.view();
        if (view != null) {
            json.put("providers", view.get("providers"));
            json.put("prompts", view.get("prompts"));
            json.put("defaultProviderId", view.get("defaultProviderId"));
            json.put("defaultModel", view.get("defaultModel"));
            json.put("systemPrompt", view.get("systemPrompt"));
            json.put("builtinPrompt", view.get("builtinPrompt"));
            json.put("thinking", view.get("thinking"));
            json.put("contextWindow", view.get("contextWindow"));
            json.put("compressionEnabled", view.get("compressionEnabled"));
            json.put("compressionThreshold", view.get("compressionThreshold"));
            json.put("compressionKeepMessages", view.get("compressionKeepMessages"));
            json.put("historyLimit", view.get("historyLimit"));
            json.put("maxTokens", view.get("maxTokens"));
            json.put("temperature", view.get("temperature"));
        }
        return json;
    }

    /**
     * 兼容旧调用（不带会话级模型/思考/提示词选择）
     */
    public AiChatStream send(UserModel user, String workspaceId, String sessionId, String content, String ip, String userAgent) {
        return this.send(user, workspaceId, sessionId, content, null, null, null, null, null, ip, userAgent);
    }

    /**
     * 发起一次对话：校验通过后落库并返回 SSE 流句柄
     */
    public AiChatStream send(UserModel user, String workspaceId, String sessionId, String content,
                             String providerId, String model, String thinking, String systemPrompt, String mode,
                             String ip, String userAgent) {
        Assert.state(configService.isEnabled(), I18nMessageUtil.get("i18n.ai_not_enabled.2a8e"));
        Assert.state(configService.isConfigured(), I18nMessageUtil.get("i18n.ai_not_configured.c3f1"));
        Assert.state(rateLimiter.tryAcquire(user.getId(), configService.rateLimit()), I18nMessageUtil.get("i18n.ai_rate_limited.6b7e"));
        String trimmed = StrUtil.trim(content);
        Assert.hasText(trimmed, I18nMessageUtil.get("i18n.ai_message_empty.f1a2"));
        Assert.isTrue(trimmed.length() <= MAX_MESSAGE_LENGTH,
            StrUtil.format(I18nMessageUtil.get("i18n.ai_message_too_long.8c3d"), MAX_MESSAGE_LENGTH));
        AiChatSessionModel session = this.resolveSession(user, sessionId, trimmed);
        this.applySessionSettings(session, providerId, model, thinking, systemPrompt, mode);
        AiEndpoint endpoint = configService.requireEndpoint(session.getProviderId(), session.getModel(), session.getThinking());
        session.setProviderId(endpoint.providerId());
        session.setModel(endpoint.model());
        session.setThinking(endpoint.thinking());
        long now = SystemClock.now();
        AiChatMessageModel userMessage = this.newMessage(session, user, "user", trimmed, "success", now);
        messageService.insert(userMessage);
        AiChatMessageModel assistantMessage = this.newMessage(session, user, "assistant", StrUtil.EMPTY, "streaming", now + 1);
        messageService.insert(assistantMessage);
        AiChatSessionModel sessionUpdate = new AiChatSessionModel();
        sessionUpdate.setId(session.getId());
        sessionUpdate.setLastMessageTime(now);
        sessionUpdate.setProviderId(session.getProviderId());
        sessionUpdate.setModel(session.getModel());
        sessionUpdate.setThinking(session.getThinking());
        sessionUpdate.setSystemPrompt(session.getSystemPrompt());
        sessionUpdate.setMode(session.getMode());
        sessionService.updateById(sessionUpdate);
        String requestId = IdUtil.fastSimpleUUID();
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MILLIS);
        RunningChat running = new RunningChat(requestId, session.getId(), assistantMessage.getId(), user, workspaceId, ip, userAgent,
            emitter, endpoint.model(), endpoint.providerId(), endpoint.thinking(), session.getMode(), endpoint);
        runningChats.put(requestId, running);
        chatRunner.submit(running, session, () -> runningChats.remove(requestId));
        return new AiChatStream(requestId, session.getId(), assistantMessage.getId(), emitter);
    }

    /**
     * 更新会话级模型/思考/系统提示词选择
     */
    public AiChatSessionModel updateSessionSettings(UserModel user, String sessionId, String providerId, String model,
                                                    String thinking, String systemPrompt, String mode) {
        AiChatSessionModel session = sessionService.getByUser(sessionId, user.getId());
        Assert.notNull(session, I18nMessageUtil.get("i18n.ai_session_not_found.4e9c"));
        this.applySessionSettings(session, providerId, model, thinking, systemPrompt, mode);
        AiEndpoint endpoint = configService.requireEndpoint(session.getProviderId(), session.getModel(), session.getThinking());
        AiChatSessionModel update = new AiChatSessionModel();
        update.setId(session.getId());
        update.setProviderId(endpoint.providerId());
        update.setModel(endpoint.model());
        update.setThinking(endpoint.thinking());
        update.setSystemPrompt(session.getSystemPrompt());
        update.setMode(session.getMode());
        sessionService.updateById(update);
        session.setProviderId(endpoint.providerId());
        session.setModel(endpoint.model());
        session.setThinking(endpoint.thinking());
        session.setMode(session.getMode());
        return session;
    }

    private void applySessionSettings(AiChatSessionModel session, String providerId, String model, String thinking,
                                      String systemPrompt, String mode) {
        if (providerId != null) {
            session.setProviderId(StrUtil.trim(providerId));
        }
        if (model != null) {
            session.setModel(StrUtil.trim(model));
        }
        if (thinking != null) {
            session.setThinking(StrUtil.trim(thinking));
        }
        if (systemPrompt != null) {
            String trim = StrUtil.trim(systemPrompt);
            session.setSystemPrompt(StrUtil.isBlank(trim) ? null : trim);
        }
        if (mode != null) {
            String trim = StrUtil.trim(mode);
            Assert.isTrue("readonly".equalsIgnoreCase(trim) || "operate".equalsIgnoreCase(trim),
                I18nMessageUtil.get("i18n.ai_config_mode_invalid.7c2e"));
            session.setMode(trim.toLowerCase());
        }
        if (StrUtil.isBlank(session.getMode())) {
            session.setMode("readonly");
        }
        if (StrUtil.isBlank(session.getProviderId())) {
            session.setProviderId(configService.defaultProviderId());
        }
        if (StrUtil.isBlank(session.getModel())) {
            session.setModel(configService.defaultModel());
        }
        if (StrUtil.isBlank(session.getThinking())) {
            session.setThinking(configService.defaultThinking());
        }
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
        session.setProviderId(configService.defaultProviderId());
        session.setModel(configService.defaultModel());
        session.setThinking(configService.defaultThinking());
        session.setMode("readonly");
        session.setLastMessageTime(SystemClock.now());
        sessionService.insert(session);
        return session;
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
        List<AiChatSessionModel> list = sessionService.listByUser(user.getId());
        return list == null ? Collections.emptyList() : list;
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
