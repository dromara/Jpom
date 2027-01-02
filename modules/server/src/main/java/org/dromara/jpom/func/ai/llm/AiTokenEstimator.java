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

import java.util.List;

/**
 * 轻量 token 估算：中文按 1 token/字，ASCII 按 4 字符/token，其他按 2 字符/token；
 * 用于上下文窗口控制与压缩触发，不依赖具体模型分词器（保守估算）。
 *
 * @author jpom
 * @since 2.12.1.1
 */
public final class AiTokenEstimator {

    /**
     * 每条消息的固定开销（角色与格式）
     */
    public static final int MESSAGE_OVERHEAD = 4;

    private AiTokenEstimator() {
    }

    public static int estimate(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        double tokens = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isCjk(c)) {
                tokens += 1.0d;
            } else if (c <= 0x7F) {
                tokens += 0.25d;
            } else {
                tokens += 0.5d;
            }
        }
        return (int) Math.ceil(tokens);
    }

    public static int estimateMessage(LlmMessage message) {
        if (message == null) {
            return 0;
        }
        return MESSAGE_OVERHEAD + estimate(message.content());
    }

    public static int estimateMessages(List<LlmMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return 0;
        }
        int total = 2;
        for (LlmMessage message : messages) {
            total += estimateMessage(message);
        }
        return total;
    }

    private static boolean isCjk(char c) {
        return (c >= 0x2E80 && c <= 0x9FFF) || (c >= 0xAC00 && c <= 0xD7AF) || (c >= 0xF900 && c <= 0xFAFF);
    }
}
