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
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.ai.service.AiConfigService;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * OpenAI 兼容协议的薄 {@link LlmClient} 实现：{@code POST {baseUrl}/chat/completions}，{@code stream=true}。
 * <p>
 * 只依赖 JDK 自带的 {@link HttpClient} 与 fastjson2：按 SSE 行解析 {@code data:} 分帧，
 * 逐片段回调 {@code choices[0].delta.content}，兼容 {@code [DONE]} 结束标记与非流式 message 字段。
 * 错误统一映射为 {@link LlmException}（分类见 {@link LlmErrorCode}），不携带上游响应正文与密钥。
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Slf4j
@Service
public class OpenAiCompatibleLlmClient implements LlmClient {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(120);
    private static final int ERROR_BODY_LIMIT = 4096;

    private final AiConfigService aiConfigService;

    public OpenAiCompatibleLlmClient(AiConfigService aiConfigService) {
        this.aiConfigService = aiConfigService;
    }

    @Override
    public LlmChatResult streamChat(LlmChatRequest request, Consumer<String> onDelta, BooleanSupplier aborted) {
        return stream(aiConfigService.requireEndpoint(), request, onDelta, aborted);
    }

    /**
     * 以指定端点发起一次流式对话（无状态，便于单元测试直接使用本地假服务）
     */
    public static LlmChatResult stream(AiEndpoint endpoint, LlmChatRequest request, Consumer<String> onDelta, BooleanSupplier aborted) {
        HttpRequest httpRequest = buildRequest(endpoint, request);
        StringBuilder content = new StringBuilder();
        String[] finishReason = new String[1];
        try {
            HttpResponse<InputStream> response = newHttpClient().send(httpRequest, HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            if (status != 200) {
                discard(response.body());
                log.warn("ai chat upstream returned http status={}", status);
                throw mapHttpError(status);
            }
            boolean abortedFlag = readStream(response.body(), onDelta, aborted, content, finishReason);
            return new LlmChatResult(content.toString(), finishReason[0], abortedFlag);
        } catch (LlmException e) {
            throw e;
        } catch (HttpTimeoutException e) {
            throw new LlmException(LlmErrorCode.TIMEOUT, I18nMessageUtil.get("i18n.ai_chat_timeout.2f6a"), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new LlmChatResult(content.toString(), finishReason[0], true);
        } catch (IOException e) {
            if (aborted.getAsBoolean()) {
                return new LlmChatResult(content.toString(), finishReason[0], true);
            }
            throw new LlmException(LlmErrorCode.NETWORK_ERROR, I18nMessageUtil.get("i18n.ai_chat_network_error.e4d9"), e);
        }
    }

    private static HttpRequest buildRequest(AiEndpoint endpoint, LlmChatRequest request) {
        JSONObject body = new JSONObject();
        body.put("model", endpoint.model());
        body.put("stream", true);
        JSONArray messages = new JSONArray();
        for (LlmMessage message : request.getMessages()) {
            JSONObject item = new JSONObject();
            item.put("role", message.role());
            item.put("content", message.content());
            messages.add(item);
        }
        body.put("messages", messages);
        return HttpRequest.newBuilder(URI.create(completionsUrl(endpoint.baseUrl())))
            .timeout(REQUEST_TIMEOUT)
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .header("Authorization", "Bearer " + endpoint.apiKey())
            .POST(HttpRequest.BodyPublishers.ofString(body.toJSONString(), StandardCharsets.UTF_8))
            .build();
    }

    /**
     * 读取 SSE 分帧；返回 true 表示被调用方中止
     */
    private static boolean readStream(InputStream body, Consumer<String> onDelta, BooleanSupplier aborted,
                                      StringBuilder content, String[] finishReason) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (aborted.getAsBoolean()) {
                    return true;
                }
                if (handleLine(line, onDelta, content, finishReason)) {
                    return aborted.getAsBoolean();
                }
            }
        }
        return aborted.getAsBoolean();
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

    private static void discard(InputStream body) {
        try (InputStream ignored = body) {
            ignored.readNBytes(ERROR_BODY_LIMIT);
        } catch (IOException ignored) {
            // 忽略错误响应体读取失败
        }
    }

    static HttpClient newHttpClient() {
        HttpClient.Builder builder = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL);
        ProxySelector proxySelector = ProxySelector.getDefault();
        if (proxySelector != null) {
            builder.proxy(proxySelector);
        }
        return builder.build();
    }

    static String completionsUrl(String baseUrl) {
        String url = StrUtil.removeSuffix(StrUtil.trim(baseUrl), "/");
        if (StrUtil.endWith(url, "/chat/completions")) {
            return url;
        }
        return url + "/chat/completions";
    }

    static LlmException mapHttpError(int status) {
        if (status == 401 || status == 403) {
            return new LlmException(LlmErrorCode.AUTH_FAILED, I18nMessageUtil.get("i18n.ai_chat_auth_failed.9a2d"));
        }
        if (status == 404) {
            return new LlmException(LlmErrorCode.NOT_FOUND, I18nMessageUtil.get("i18n.ai_chat_not_found.b8e6"));
        }
        if (status == 429) {
            return new LlmException(LlmErrorCode.RATE_LIMITED, I18nMessageUtil.get("i18n.ai_chat_rate_limited.5f7c"));
        }
        return new LlmException(LlmErrorCode.UPSTREAM_ERROR, StrUtil.format(I18nMessageUtil.get("i18n.ai_chat_upstream_error.3d1a"), status));
    }
}