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

import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.func.ai.llm.AiEndpoint;
import org.dromara.jpom.func.ai.llm.AiTokenEstimator;
import org.dromara.jpom.func.ai.llm.LlmChatRequest;
import org.dromara.jpom.func.ai.llm.LlmChatResult;
import org.dromara.jpom.func.ai.llm.LlmClient;
import org.dromara.jpom.func.ai.llm.LlmMessage;
import org.dromara.jpom.func.ai.model.AiChatMessageModel;
import org.dromara.jpom.func.ai.model.AiChatSessionModel;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Jpom 助手上下文管理：组装系统提示词与历史消息、按 token 估算上下文窗口、
 * 超过阈值时自动用当前模型摘要压缩旧消息并保留最近消息，仍超限时裁剪/截断。
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Slf4j
@Service
public class AiContextService {

    private static final int MIN_INPUT_BUDGET = 1024;
    private static final int SUMMARY_MAX_SOURCE_CHARS = 4000;

    private final AiChatSessionService sessionService;
    private final AiChatMessageService messageService;
    private final AiConfigService configService;
    private final LlmClient llmClient;

    public AiContextService(AiChatSessionService sessionService, AiChatMessageService messageService,
                            AiConfigService configService, LlmClient llmClient) {
        this.sessionService = sessionService;
        this.messageService = messageService;
        this.configService = configService;
        this.llmClient = llmClient;
    }

    /**
     * 组装本次请求的模型消息列表
     */
    public ContextResult build(AiChatSessionModel session, AiEndpoint endpoint) {
        String systemText = buildSystemPrompt(session);
        List<AiChatMessageModel> history = this.loadHistory(session);
        String summary = StrUtil.blankToDefault(session.getSummary(), null);
        List<LlmMessage> messages = assemble(systemText, summary, history);
        int contextWindow = endpoint.contextWindow() == null ? configService.contextWindow() : endpoint.contextWindow();
        int maxTokens = endpoint.maxTokens() == null ? configService.maxTokens() : endpoint.maxTokens();
        int inputBudget = Math.max(MIN_INPUT_BUDGET, contextWindow - maxTokens);
        int thresholdTokens = (int) Math.floor(inputBudget * (configService.compressionThreshold() / 100.0d));
        boolean compressed = false;
        if (configService.compressionEnabled() && AiTokenEstimator.estimateMessages(messages) > thresholdTokens) {
            CompressionOutcome outcome = this.compress(session, endpoint, summary, history);
            if (outcome != null) {
                summary = outcome.summary;
                history = outcome.remaining;
                messages = assemble(systemText, summary, history);
                compressed = true;
            }
        }
        if (AiTokenEstimator.estimateMessages(messages) > inputBudget) {
            shrinkToFit(messages, inputBudget);
        }
        int estimated = AiTokenEstimator.estimateMessages(messages);
        return new ContextResult(messages, compressed, estimated, inputBudget, summary);
    }

    private String buildSystemPrompt(AiChatSessionModel session) {
        String base = StrUtil.isNotBlank(session.getSystemPrompt()) ? session.getSystemPrompt() : configService.systemPrompt();
        return base + "\n\n" + configService.builtinPrompt();
    }

    private List<AiChatMessageModel> loadHistory(AiChatSessionModel session) {
        List<AiChatMessageModel> all = messageService.listBySession(session.getId());
        List<AiChatMessageModel> history = new ArrayList<>();
        Long summaryUpTo = session.getSummaryUpTo();
        for (AiChatMessageModel item : all) {
            if (!StrUtil.equalsAny(item.getRole(), "user", "assistant")) {
                continue;
            }
            if (StrUtil.isBlank(item.getContent())) {
                continue;
            }
            if ("streaming".equals(item.getStatus())) {
                continue;
            }
            if (summaryUpTo != null && item.getCreateTimeMillis() != null && item.getCreateTimeMillis() <= summaryUpTo) {
                continue;
            }
            history.add(item);
        }
        int limit = configService.historyLimit();
        if (history.size() > limit) {
            history = new ArrayList<>(history.subList(history.size() - limit, history.size()));
        }
        return history;
    }

    private static List<LlmMessage> assemble(String systemText, String summary, List<AiChatMessageModel> history) {
        List<LlmMessage> messages = new ArrayList<>(history.size() + 2);
        messages.add(new LlmMessage("system", systemText));
        if (StrUtil.isNotBlank(summary)) {
            messages.add(new LlmMessage("system", "以下是此前对话的摘要（上下文已自动压缩）：\n" + summary));
        }
        for (AiChatMessageModel item : history) {
            messages.add(new LlmMessage(item.getRole(), item.getContent()));
        }
        return messages;
    }

    private CompressionOutcome compress(AiChatSessionModel session, AiEndpoint endpoint, String summary, List<AiChatMessageModel> history) {
        int keep = Math.max(1, configService.compressionKeepMessages());
        int candidateCount = history.size() - keep;
        if (candidateCount <= 0 && history.size() > 1) {
            candidateCount = history.size() - 1;
        }
        if (candidateCount <= 0) {
            return null;
        }
        List<AiChatMessageModel> candidates = new ArrayList<>(history.subList(0, candidateCount));
        List<AiChatMessageModel> remaining = new ArrayList<>(history.subList(candidateCount, history.size()));
        StringBuilder source = new StringBuilder();
        if (StrUtil.isNotBlank(summary)) {
            source.append("已有摘要：\n").append(summary).append("\n\n");
        }
        source.append("需要压缩的对话：\n");
        for (AiChatMessageModel item : candidates) {
            source.append(item.getRole()).append("：").append(StrUtil.sub(item.getContent(), 0, SUMMARY_MAX_SOURCE_CHARS)).append("\n");
        }
        List<LlmMessage> summaryMessages = Arrays.asList(
            new LlmMessage("system", "你是对话摘要助手。请把下面的对话历史压缩成简洁的中文要点摘要，保留关键事实、用户目标、已执行的工具调用结论与待办事项；不要编造，不要输出与摘要无关的内容。"),
            new LlmMessage("user", source.toString()));
        try {
            LlmChatRequest request = new LlmChatRequest(summaryMessages, null, null, session.getId(),
                endpoint.providerId(), endpoint.model(), "off");
            LlmChatResult result = llmClient.chat(request);
            String newSummary = StrUtil.trim(result.getContent());
            if (StrUtil.isBlank(newSummary)) {
                return null;
            }
            AiChatMessageModel lastCandidate = candidates.get(candidates.size() - 1);
            Long summaryUpTo = lastCandidate.getCreateTimeMillis();
            AiChatSessionModel update = new AiChatSessionModel();
            update.setId(session.getId());
            update.setSummary(newSummary);
            update.setSummaryUpTo(summaryUpTo);
            sessionService.updateById(update);
            session.setSummary(newSummary);
            session.setSummaryUpTo(summaryUpTo);
            return new CompressionOutcome(newSummary, remaining);
        } catch (Exception e) {
            log.warn("ai context compression failed, session={}", session.getId());
            return null;
        }
    }

    /**
     * 仍超限时：从最旧的历史消息开始丢弃，最后才截断当前用户消息
     */
    private static void shrinkToFit(List<LlmMessage> messages, int budget) {
        while (AiTokenEstimator.estimateMessages(messages) > budget && messages.size() > 2) {
            int removeIndex = "system".equalsIgnoreCase(messages.get(1).role()) ? 2 : 1;
            if (removeIndex >= messages.size() - 1) {
                break;
            }
            messages.remove(removeIndex);
        }
        if (AiTokenEstimator.estimateMessages(messages) <= budget || messages.size() < 2) {
            return;
        }
        int lastIndex = messages.size() - 1;
        LlmMessage last = messages.get(lastIndex);
        int others = AiTokenEstimator.estimateMessages(messages) - AiTokenEstimator.estimateMessage(last);
        int allowed = Math.max(200, budget - others - AiTokenEstimator.MESSAGE_OVERHEAD);
        String content = StrUtil.nullToEmpty(last.content());
        int low = 0;
        int high = content.length();
        while (low < high) {
            int mid = (low + high + 1) / 2;
            if (AiTokenEstimator.estimate(content.substring(0, mid)) <= allowed) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        String truncated = content.substring(0, low) + "\n...(内容过长已截断)";
        messages.set(lastIndex, new LlmMessage(last.role(), truncated));
    }

    /**
     * 上下文组装结果
     *
     * @param messages        发送给模型的消息
     * @param compressed      是否发生了自动压缩
     * @param estimatedTokens 估算输入 token
     * @param inputBudget     可用输入预算（上下文窗口 - 最大输出）
     * @param summary         当前摘要
     */
    public record ContextResult(List<LlmMessage> messages, boolean compressed, int estimatedTokens, int inputBudget, String summary) {
    }

    private record CompressionOutcome(String summary, List<AiChatMessageModel> remaining) {
    }
}
