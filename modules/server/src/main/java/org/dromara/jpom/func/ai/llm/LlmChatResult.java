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

/**
 * 模型对话结果
 *
 * @author jpom
 * @since 2.12.1.1
 */
public class LlmChatResult {

    /**
     * 累积的完整回答文本
     */
    private final String content;
    /**
     * 上游返回的结束原因（可为空）
     */
    private final String finishReason;
    /**
     * 是否因调用方中止而提前结束
     */
    private final boolean aborted;

    public LlmChatResult(String content, String finishReason, boolean aborted) {
        this.content = content;
        this.finishReason = finishReason;
        this.aborted = aborted;
    }

    public String getContent() {
        return content;
    }

    public String getFinishReason() {
        return finishReason;
    }

    public boolean isAborted() {
        return aborted;
    }
}