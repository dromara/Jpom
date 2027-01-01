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

import cn.hutool.core.util.StrUtil;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.Disposable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * 单轮流式调用：订阅 Spring AI {@code ChatModel.stream}，收集文本增量与工具调用（tool_calls），支持中止
 *
 * @author jpom
 * @since 2.12.1.1
 */
final class LlmRoundExecutor {

    private LlmRoundExecutor() {
    }

    static RoundResult streamRound(ChatModel chatModel, Prompt prompt, Consumer<String> onDelta, BooleanSupplier aborted) {
        StringBuilder content = new StringBuilder();
        Map<String, AssistantMessage.ToolCall> toolCallMap = new LinkedHashMap<>();
        String[] finishReason = new String[1];
        AtomicBoolean abortedFlag = new AtomicBoolean(false);
        AtomicReference<Throwable> error = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        Disposable[] disposable = new Disposable[1];
        disposable[0] = chatModel.stream(prompt).subscribe(
            response -> collect(response, content, onDelta, finishReason, toolCallMap),
            throwable -> {
                error.set(throwable);
                latch.countDown();
            }, latch::countDown);
        try {
            while (!latch.await(100, TimeUnit.MILLISECONDS)) {
                if (aborted.getAsBoolean()) {
                    abortedFlag.set(true);
                    dispose(disposable[0]);
                    break;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            abortedFlag.set(true);
            dispose(disposable[0]);
        }
        if (error.get() != null && !abortedFlag.get()) {
            throw ConfiguredLlmClient.mapException(error.get());
        }
        return new RoundResult(content.toString(), new ArrayList<>(toolCallMap.values()), finishReason[0], abortedFlag.get());
    }

    private static void dispose(Disposable disposable) {
        if (disposable != null) {
            disposable.dispose();
        }
    }

    private static void collect(ChatResponse response, StringBuilder content, Consumer<String> onDelta,
                                String[] finishReason, Map<String, AssistantMessage.ToolCall> toolCallMap) {
        if (response == null) {
            return;
        }
        Generation result = response.getResult();
        if (result == null) {
            return;
        }
        AssistantMessage output = result.getOutput();
        if (output != null) {
            String text = output.getText();
            if (StrUtil.isNotEmpty(text)) {
                content.append(text);
                onDelta.accept(text);
            }
            if (output.getToolCalls() != null) {
                for (AssistantMessage.ToolCall toolCall : output.getToolCalls()) {
                    String key = StrUtil.blankToDefault(toolCall.id(), "anon-" + toolCallMap.size());
                    toolCallMap.put(key, toolCall);
                }
            }
        }
        ChatGenerationMetadata metadata = result.getMetadata();
        if (metadata != null && StrUtil.isNotBlank(metadata.getFinishReason())) {
            finishReason[0] = metadata.getFinishReason();
        }
    }

    static final class RoundResult {
        final String content;
        final List<AssistantMessage.ToolCall> toolCalls;
        final String finishReason;
        final boolean aborted;

        RoundResult(String content, List<AssistantMessage.ToolCall> toolCalls, String finishReason, boolean aborted) {
            this.content = content;
            this.toolCalls = toolCalls;
            this.finishReason = finishReason;
            this.aborted = aborted;
        }
    }
}