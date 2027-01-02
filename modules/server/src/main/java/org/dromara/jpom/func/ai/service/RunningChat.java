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

import lombok.Getter;
import org.dromara.jpom.func.ai.llm.AiEndpoint;
import org.dromara.jpom.model.user.UserModel;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 一次进行中的对话上下文（供停止、清理、上下文压缩与会话删除使用）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Getter
public class RunningChat {

    private final String requestId;
    private final String sessionId;
    private final String messageId;
    private final UserModel user;
    private final String workspaceId;
    private final String ip;
    private final String userAgent;
    private final SseEmitter emitter;
    private final String model;
    private final String providerId;
    private final String thinking;
    private final String mode;
    private final AiEndpoint endpoint;
    private final AtomicBoolean aborted = new AtomicBoolean(false);

    public RunningChat(String requestId, String sessionId, String messageId, UserModel user, String workspaceId,
                       String ip, String userAgent, SseEmitter emitter, String model,
                       String providerId, String thinking, String mode, AiEndpoint endpoint) {
        this.requestId = requestId;
        this.sessionId = sessionId;
        this.messageId = messageId;
        this.user = user;
        this.workspaceId = workspaceId;
        this.ip = ip;
        this.userAgent = userAgent;
        this.emitter = emitter;
        this.model = model;
        this.providerId = providerId;
        this.thinking = thinking;
        this.mode = mode;
        this.endpoint = endpoint;
    }

    public boolean isAborted() {
        return aborted.get();
    }

    public void abort() {
        aborted.set(true);
    }
}
