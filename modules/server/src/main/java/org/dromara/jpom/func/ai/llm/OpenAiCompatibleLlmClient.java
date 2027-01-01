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
 * OpenAI 兼容协议（Chat Completions）：{@code POST {baseUrl}/chat/completions}，{@code stream=true}。
 * <p>
 * 只依赖 JDK 自带的 {@link java.net.http.HttpClient} 与 fastjson2：按 SSE 行解析 {@code data:} 分帧，
 * 逐片段回调 {@code choices[0].delta.content}，兼容 {@code [DONE]} 结束标记与非流式 message 字段。
 * HTTP/超时/错误映射与 SSE 读取循环在 {@link LlmHttpSupport} 内共用。 
 *
 * @author jpom
 * @since 2.12.1.1
 */
public final class OpenAiCompatibleLlmClient {

    private OpenAiCompatibleLlmClient() {
    }

    /**
     * 以指定端点发起一次流式对话（无状态，便于单元测试直接使用本地假服务）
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
        if (endpoint.temperature() != null) {
            body.put("temperature", endpoint.temperature());
        }
        if (endpoint.maxTokens() != null) {
            body.put("max_tokens", endpoint.maxTokens());
        }
        JSONArray messages = new JSONArray();
        for (LlmMessage message : request.getMessages()) {
            JSONObject item = new JSONObject();
            item.put("role", message.role());
            item.put("content", message.content());
            messages.add(item);
        }
        body.put("messages", messages);
        return LlmHttpSupport.requestBuilder(completionsUrl(endpoint.baseUrl()))
            .header("Authorization", "Bearer " + endpoint.apiKey())
            .POST(LlmHttpSupport.jsonBody(body))
            .build();
    }

    /**
     * 处理单行 SSE；返回 true 表示收到 [DONE] 结束标记
     */
    private static boolean handleLine(String line, Consumer<String> onDelta, StringBuilder content, String[] finishReason) {
        if (StrUtil.isBlank(line) || StrUtil.startWith(line, ":") || !StrUtil.startWith(line, "data:")) {
            return false;
        }
        String data = StrUtil.trim(StrUtil.subAfter(line, "data:", false));
        if (StrUtil.isEmpty(data)) {
            return false;
        }
        if ("[DONE]".equals(data)) {
            return true;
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
        if (json.containsKey("error")) {
            throw new LlmException(LlmErrorCode.UPSTREAM_ERROR, StrUtil.format(I18nMessageUtil.get("i18n.ai_chat_upstream_error.3d1a"), 200));
        }
        JSONArray choices = json.getJSONArray("choices");
        if (choices == null || choices.isEmpty()) {
            return false;
        }
        JSONObject choice = choices.getJSONObject(0);
        if (choice == null) {
            return false;
        }
        String delta = deltaContent(choice);
        if (StrUtil.isNotEmpty(delta)) {
            content.append(delta);
            onDelta.accept(delta);
        }
        String reason = choice.getString("finish_reason");
        if (StrUtil.isNotBlank(reason)) {
            finishReason[0] = reason;
        }
        return false;
    }

    private static String deltaContent(JSONObject choice) {
        JSONObject deltaObject = choice.getJSONObject("delta");
        if (deltaObject != null) {
            String delta = deltaObject.getString("content");
            if (delta != null) {
                return delta;
            }
        }
        JSONObject messageObject = choice.getJSONObject("message");
        return messageObject == null ? null : messageObject.getString("content");
    }

    static String completionsUrl(String baseUrl) {
        String url = StrUtil.removeSuffix(StrUtil.trim(baseUrl), "/");
        if (StrUtil.endWith(url, "/chat/completions")) {
            return url;
        }
        return url + "/chat/completions";
    }
}