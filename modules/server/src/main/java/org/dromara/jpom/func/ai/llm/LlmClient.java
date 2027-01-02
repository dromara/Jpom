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

import java.util.function.BooleanSupplier;

/**
 * 模型调用契约。业务只依赖本接口；供应商/协议差异收口在实现类内。
 *
 * @author jpom
 * @since 2.12.1.1
 */
public interface LlmClient {

    /**
     * 流式对话：正文、思考过程与工具调用通过 listener 回调。
     *
     * @param request  请求（消息列表、端点选择与当前用户上下文）
     * @param listener 事件回调
     * @param aborted  中止标记，返回 true 时尽快中断上游读取并标记为已中止
     * @return 结果（累积正文、思考过程与工具调用记录）
     */
    LlmChatResult streamChat(LlmChatRequest request, LlmStreamListener listener, BooleanSupplier aborted);

    /**
     * 非流式对话（上下文摘要等场景）
     */
    default LlmChatResult chat(LlmChatRequest request) {
        return streamChat(request, LlmStreamListener.ofDelta(text -> {
        }), () -> false);
    }
}
