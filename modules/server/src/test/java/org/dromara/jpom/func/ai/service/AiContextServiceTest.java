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

import org.dromara.jpom.func.ai.llm.AiEndpoint;
import org.dromara.jpom.func.ai.llm.LlmChatRequest;
import org.dromara.jpom.func.ai.llm.LlmChatResult;
import org.dromara.jpom.func.ai.llm.LlmClient;
import org.dromara.jpom.func.ai.llm.LlmProtocol;
import org.dromara.jpom.func.ai.model.AiChatMessageModel;
import org.dromara.jpom.func.ai.model.AiChatSessionModel;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;

/**
 * 上下文窗口、自动压缩与裁剪回归
 *
 * @author jpom
 */
public class AiContextServiceTest {

    private final AiChatSessionService sessionService = Mockito.mock(AiChatSessionService.class);
    private final AiChatMessageService messageService = Mockito.mock(AiChatMessageService.class);
    private final AiConfigService configService = Mockito.mock(AiConfigService.class);
    private final LlmClient llmClient = Mockito.mock(LlmClient.class);

    private void mockConfig(boolean compressionEnabled) {
        Mockito.when(configService.historyLimit()).thenReturn(100);
        Mockito.when(configService.systemPrompt()).thenReturn("系统提示词");
        Mockito.when(configService.builtinPrompt()).thenReturn("内置工具说明");
        Mockito.when(configService.compressionEnabled()).thenReturn(compressionEnabled);
        Mockito.when(configService.compressionThreshold()).thenReturn(80);
        Mockito.when(configService.compressionKeepMessages()).thenReturn(4);
        Mockito.when(configService.contextWindow()).thenReturn(4000);
        Mockito.when(configService.maxTokens()).thenReturn(1000);
    }

    private static String longContent() {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            builder.append("很长的历史消息内容");
        }
        return builder.toString();
    }

    private static List<AiChatMessageModel> history(int count, String content) {
        List<AiChatMessageModel> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            AiChatMessageModel message = new AiChatMessageModel();
            message.setId("m" + i);
            message.setSessionId("s1");
            message.setRole(i % 2 == 0 ? "user" : "assistant");
            message.setContent(content + i);
            message.setStatus("success");
            message.setCreateTimeMillis(1000L + i);
            list.add(message);
        }
        return list;
    }

    private static AiEndpoint endpoint() {
        return new AiEndpoint(LlmProtocol.OPENAI_COMPAT, "https://a.example/v1", "sk", "m1", 1000, 0.7d,
            "p1", "Provider A", 4000, "off", false);
    }

    @Test
    public void testAutoCompressionSummarizesOldMessages() {
        mockConfig(true);
        AiChatSessionModel session = new AiChatSessionModel();
        session.setId("s1");
        session.setSystemPrompt("会话提示词");
        List<AiChatMessageModel> all = history(12, longContent());
        Mockito.when(messageService.listBySession("s1")).thenReturn(all);
        Mockito.when(llmClient.chat(Mockito.any(LlmChatRequest.class)))
            .thenReturn(new LlmChatResult("压缩后的摘要", null, false));
        AiContextService service = new AiContextService(sessionService, messageService, configService, llmClient);
        AiContextService.ContextResult result = service.build(session, endpoint());
        Assertions.assertTrue(result.compressed());
        Assertions.assertEquals("压缩后的摘要", result.summary());
        Assertions.assertTrue(result.messages().get(0).content().contains("会话提示词"));
        Assertions.assertTrue(result.messages().get(0).content().contains("内置工具说明"));
        Assertions.assertTrue(result.messages().get(1).content().contains("压缩后的摘要"));
        // 压缩后只保留最近 4 条历史消息
        Assertions.assertEquals(2 + 4, result.messages().size());
        Assertions.assertEquals(1000L + 7, session.getSummaryUpTo());
        Mockito.verify(sessionService).updateById(Mockito.any(AiChatSessionModel.class));
    }

    @Test
    public void testShrinkWhenCompressionDisabled() {
        mockConfig(false);
        AiChatSessionModel session = new AiChatSessionModel();
        session.setId("s1");
        List<AiChatMessageModel> all = history(10, longContent());
        Mockito.when(messageService.listBySession("s1")).thenReturn(all);
        AiContextService service = new AiContextService(sessionService, messageService, configService, llmClient);
        AiContextService.ContextResult result = service.build(session, endpoint());
        Assertions.assertFalse(result.compressed());
        Assertions.assertTrue(result.estimatedTokens() <= result.inputBudget());
        Assertions.assertTrue(result.messages().size() < all.size() + 1);
        Mockito.verifyNoInteractions(llmClient);
    }
}
