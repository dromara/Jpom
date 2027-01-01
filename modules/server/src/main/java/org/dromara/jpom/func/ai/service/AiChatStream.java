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

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 一次对话的流句柄
 *
 * @param requestId 请求ID（停止用）
 * @param sessionId 会话ID
 * @param messageId 助手消息ID
 * @param emitter   SSE 输出
 * @author jpom
 * @since 2.12.1.1
 */
public record AiChatStream(String requestId, String sessionId, String messageId, SseEmitter emitter) {
}