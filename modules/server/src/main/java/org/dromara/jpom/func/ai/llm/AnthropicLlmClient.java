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
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.common.i18n.I18nMessageUtil;

import java.net.http.HttpRequest;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Anthropic Messages 协议：{@code POST {baseUrl}/messages}，{@code stream=true}。
 * <p>
 * 请求头 {@code x-api-key} + {@code anthropic-version}；system 消息合并为 {@code system} 字段；
 * 解析 SSE 事件 {@code content_block_delta}（{@code delta.text}）、{@code message_delta}（{@code stop_reason}）、
 * {@code message_stop} 与 {@code error}。HTTP/超时/错误映射与 SSE 读取循环在 {@link LlmHttpSupport} 内共用。
 *
 * @author jpom
 * @since 2.12.1.1
 */
public final class AnthropicLlmClient {

    private static final String ANTHROPIC_VERSION = "2023-06-01";
    private static final int DEFAULT_MAX_TOKENS = 1024;

    private AnthropicLlmClient() {
    }

    /**
     * 以指定端点发起一次流式对话
     */
    public static LlmChatResult stream(AiEndpoint endpoint, LlmChatRequest request, Consumer<String> onDelta, BooleanSupplier aborted) {
        StringBuilder content = new StringBuilder();
        String[] finishReason = new String[1];
        HttpRequest httpRequest = buildRequest(endpoint, request);
        return LlmHttpSupport.streamSse(httpRequest, line -> handleLine(line, onDelta, content, finishReason),
            aborted, content, finishReason);
    }

    private static HttpRequest buildRequest(AiEndpoint endpoint, LlmChatRequest request) {
        JSONObject body = new JSONObject();
        body.put("model", endpoint.model());
        body.put("stream", true);
        body.put("max_tokens", endpoint.maxTokens() == null ? DEFAULT_MAX_TOKENS : endpoint.maxTokens());
        if (endpoint.temperature() != null) {
            body.put("temperature", endpoint.temperature());
        }
        StringBuilder system = new StringBuilder();
        JSONArray messages = new JSONArray();
        for (LlmMessage message : request.getMessages()) {
            if ("system".equalsIgnoreCase(message.role())) {
                if (system.length() > 0) {
                    system.append('\n');
                }
                system.append(message.content());
                continue;
            }
            JSONObject item = new JSONObject();
            item.put("role", message.role());
            item.put("content", message.content());
            messages.add(item);
        }
        if (system.length() > 0) {
            body.put("system", system.toString());
        }
        body.put("messages", messages);
        return LlmHttpSupport.requestBuilder(messagesUrl(endpoint.baseUrl()))
            .header("x-api-key", endpoint.apiKey())
            .header("anthropic-version", ANTHROPIC_VERSION)
            .POST(LlmHttpSupport.jsonBody(body))
            .build();
    }

    /**
     * 处理单行 SSE；返回 true 表示收到 message_stop
     */
    private static boolean handleLine(String line, Consumer<String> onDelta, StringBuilder content, String[] finishReason) {
        if (StrUtil.isBlank(line) || StrUtil.startWith(line, ":") || !StrUtil.startWith(line, "data:")) {
            return false;
        }
        String data = StrUtil.trim(StrUtil.subAfter(line, "data:", false));
        if (StrUtil.isEmpty(data)) {
            return false;
        }
        JSONObject json;
        try {
            json = JSON.parseObject(data);
        } catch (Exception e) {
            throw new LlmException(LlmErrorCode.PROTOCOL_ERROR, I18nMessageUtil.get("i18n.ai_chat_protocol_error.7c5b"));
        }
        if (json == null) {
            return false;
        }
        String type = json.getString("type");
        if ("content_block_delta".equals(type)) {
            JSONObject delta = json.getJSONObject("delta");
            String text = delta == null ? null : delta.getString("text");
            if (StrUtil.isNotEmpty(text)) {
                content.append(text);
                onDelta.accept(text);
            }
        } else if ("message_delta".equals(type)) {
            JSONObject delta = json.getJSONObject("delta");
            String stopReason = delta == null ? null : delta.getString("stop_reason");
            if (StrUtil.isNotBlank(stopReason)) {
                finishReason[0] = stopReason;
            }
        } else if ("message_stop".equals(type)) {
            return true;
        } else if ("error".equals(type) || json.containsKey("error")) {
            throw new LlmException(LlmErrorCode.UPSTREAM_ERROR, StrUtil.format(I18nMessageUtil.get("i18n.ai_chat_upstream_error.3d1a"), 200));
        }
        return false;
    }

    static String messagesUrl(String baseUrl) {
        String url = StrUtil.removeSuffix(StrUtil.trim(baseUrl), "/");
        if (StrUtil.endWith(url, "/messages")) {
            return url;
        }
        return url + "/messages";
    }
}