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

import java.util.function.Consumer;

/**
 * 模型流式回调：正文增量、思考过程增量、工具调用与工具结果。
 * <p>
 * 实现方只做转发/收集，不在此抛异常影响上游读取。
 *
 * @author jpom
 * @since 2.12.1.1
 */
public interface LlmStreamListener {

    /**
     * 正文增量
     */
    void onDelta(String content);

    /**
     * 思考过程增量
     */
    default void onReasoning(String delta) {
    }

    /**
     * 工具调用开始
     */
    default void onToolCall(String id, String name, String arguments) {
    }

    /**
     * 工具调用结果
     */
    default void onToolResult(String id, String name, boolean success, String result) {
    }

    static LlmStreamListener ofDelta(Consumer<String> onDelta) {
        return onDelta::accept;
    }
}
