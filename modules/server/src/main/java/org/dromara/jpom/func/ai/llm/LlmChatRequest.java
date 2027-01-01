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
 * 模型对话请求。本轮（只读问答）只携带消息列表；工具调用在后续版本扩展，不改变本契约。
 *
 * @author jpom
 * @since 2.12.1.1
 */
public class LlmChatRequest {

    private final List<LlmMessage> messages;

    public LlmChatRequest(List<LlmMessage> messages) {
        this.messages = Collections.unmodifiableList(new ArrayList<>(messages));
    }

    public List<LlmMessage> getMessages() {
        return messages;
    }
}