/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.ai.controller;

import cn.keepbx.jpom.IJsonMessage;
import cn.keepbx.jpom.model.JsonMessage;
import cn.hutool.extra.servlet.JakartaServletUtil;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.ai.model.AiChatMessageModel;
import org.dromara.jpom.func.ai.model.AiChatSessionModel;
import org.dromara.jpom.func.ai.model.AiChatCallLog;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.func.ai.service.AiChatService;
import org.dromara.jpom.func.ai.service.AiChatCallLogService;
import org.dromara.jpom.func.ai.service.AiChatStream;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.permission.SystemPermission;
import org.dromara.jpom.service.h2db.BaseWorkspaceService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;

/**
 * Jpom 助手对话接口（System-internal AI assistant chat）
 * <p>
 * 全部接口都受登录与 {@code AI_CHAT} 权限点约束（{@code /ai/status} 除外：只读状态，供前端决定入口显隐）。
 *
 * @author jpom
 * @since 2.12.1.1
 */
@RestController
@RequestMapping(value = "/ai")
@Feature(cls = ClassFeature.AI_CHAT)
@Slf4j
public class AiChatController extends BaseServerController {

    private final AiChatService aiChatService;
    private final AiChatCallLogService aiChatCallLogService;

    public AiChatController(AiChatService aiChatService, AiChatCallLogService aiChatCallLogService) {
        this.aiChatService = aiChatService;
        this.aiChatCallLogService = aiChatCallLogService;
    }

    /**
     * 助手入口状态：开关、是否已配置模型、当前用户是否具备权限
     */
    @PostMapping(value = "status", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.NULL, log = false)
    public IJsonMessage<JSONObject> status(HttpServletRequest request) {
        UserModel user = this.getUser();
        String workspaceId = BaseWorkspaceService.getWorkspaceId(request);
        return JsonMessage.success("", aiChatService.status(user, workspaceId));
    }

    /**
     * 发起对话：SSE 流式返回（事件 start / chunk / done）
     */
    @PostMapping(value = "send", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Feature(method = MethodFeature.AI_CHAT, log = false)
    public SseEmitter send(String sessionId, String message, String providerId, String model, String thinking,
                           String systemPrompt, String mode, HttpServletRequest request) {
        UserModel user = this.getUser();
        String workspaceId = BaseWorkspaceService.getWorkspaceId(request);
        String userAgent = JakartaServletUtil.getHeaderIgnoreCase(request, HttpHeaders.USER_AGENT);
        AiChatStream stream = aiChatService.send(user, workspaceId, sessionId, message, providerId, model, thinking,
            systemPrompt, mode, this.getIp(), userAgent);
        return stream.emitter();
    }

    /**
     * 更新会话级模型 / 思考模式 / 系统提示词选择
     */
    @PostMapping(value = "session/settings", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.AI_CHAT, log = false)
    public IJsonMessage<AiChatSessionModel> sessionSettings(String sessionId, String providerId, String model,
                                                            String thinking, String systemPrompt, String mode) {
        return JsonMessage.success("", aiChatService.updateSessionSettings(this.getUser(), sessionId, providerId, model, thinking, systemPrompt, mode));
    }

    /**
     * 停止进行中的对话
     */
    @PostMapping(value = "stop", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.AI_CHAT, log = false)
    public IJsonMessage<Boolean> stop(String requestId) {
        boolean stopped = aiChatService.stop(this.getUser(), requestId);
        return JsonMessage.success("", stopped);
    }

    /**
     * 当前用户的会话列表
     */
    @PostMapping(value = "session/list", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.AI_CHAT, logResponse = false)
    public IJsonMessage<List<AiChatSessionModel>> sessionList() {
        return JsonMessage.success("", aiChatService.listSessions(this.getUser()));
    }

    /**
     * 会话内的消息（校验会话归属）
     */
    @PostMapping(value = "session/messages", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.AI_CHAT, logResponse = false)
    public IJsonMessage<List<AiChatMessageModel>> sessionMessages(String sessionId) {
        return JsonMessage.success("", aiChatService.listMessages(this.getUser(), sessionId));
    }

    /**
     * 删除会话（用户显式操作，消息一并清理）
     */
    @PostMapping(value = "session/delete", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.AI_CHAT)
    public IJsonMessage<String> sessionDelete(String sessionId) {
        aiChatService.deleteSession(this.getUser(), sessionId);
        return JsonMessage.success(I18nMessageUtil.get("i18n.delete_success.0007"));
    }

    /**
     * 模型调用日志：超级管理员可查看全部并按用户筛选，普通用户仅可查看本人记录
     */
    @PostMapping(value = "call/list", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST, logResponse = false)
    @SystemPermission
    public IJsonMessage<PageResultDto<AiChatCallLog>> callList(HttpServletRequest request) {
        UserModel user = this.getUser();
        return JsonMessage.success("", aiChatCallLogService.listPage(request, user.isSystemUser(), user.getId()));
    }
}
