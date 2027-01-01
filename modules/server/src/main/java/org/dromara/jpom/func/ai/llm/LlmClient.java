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
import java.util.function.Consumer;

/**
 * 模型调用契约。业务只依赖本接口；供应商/协议差异收口在实现类内。
 * <p>
 * 后续版本的工具调用（tool calling）在此扩展默认方法/新方法，不影响本轮实现。
 *
 * @author jpom
 * @since 2.12.1.1
 */
public interface LlmClient {

    /**
     * 流式对话：每收到一个增量片段回调 onDelta，返回累积结果。
     *
     * @param request  请求（消息列表）
     * @param onDelta  增量文本回调
     * @param aborted  中止标记，返回 true 时尽快中断上游读取并标记为已中止
     * @return 结果
     */
    LlmChatResult streamChat(LlmChatRequest request, Consumer<String> onDelta, BooleanSupplier aborted);
}