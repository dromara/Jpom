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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 模型对话请求：消息列表 + 当前登录用户上下文（工具调用按该用户权限执行）+ 端点选择
 *
 * @author jpom
 * @since 2.12.1.1
 */
public class LlmChatRequest {

    private final List<LlmMessage> messages;
    private final String userId;
    private final String workspaceId;
    private final String sessionId;
    private final String providerId;
    private final String model;
    private final String thinking;
    private final String mode;

    public LlmChatRequest(List<LlmMessage> messages) {
        this(messages, null, null, null, null, null, null);
    }

    public LlmChatRequest(List<LlmMessage> messages, String userId, String workspaceId, String sessionId) {
        this(messages, userId, workspaceId, sessionId, null, null, null, null);
    }

    public LlmChatRequest(List<LlmMessage> messages, String userId, String workspaceId, String sessionId,
                          String providerId, String model, String thinking) {
        this(messages, userId, workspaceId, sessionId, providerId, model, thinking, null);
    }

    public LlmChatRequest(List<LlmMessage> messages, String userId, String workspaceId, String sessionId,
                          String providerId, String model, String thinking, String mode) {
        this.messages = Collections.unmodifiableList(new ArrayList<>(messages));
        this.userId = userId;
        this.workspaceId = workspaceId;
        this.sessionId = sessionId;
        this.providerId = providerId;
        this.model = model;
        this.thinking = thinking;
        this.mode = mode;
    }

    public List<LlmMessage> getMessages() {
        return messages;
    }

    public String getUserId() {
        return userId;
    }

    public String getWorkspaceId() {
        return workspaceId;
    }

    public String getSessionId() {
        return sessionId;
    }

    public String getProviderId() {
        return providerId;
    }

    public String getModel() {
        return model;
    }

    public String getThinking() {
        return thinking;
    }

    public String getMode() {
        return mode;
    }
}
