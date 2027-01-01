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
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;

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

/**
 * 模型协议客户端的公共 HTTP 支撑：代理、超时、SSE 读取循环、错误映射；协议差异由各协议实现的行解析回调决定
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Slf4j
final class LlmHttpSupport {

    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(120);
    private static final int ERROR_BODY_LIMIT = 4096;

    private LlmHttpSupport() {
    }

    /**
     * 单行 SSE 解析回调；返回 true 表示流结束
     */
    interface SseLineHandler {
        boolean onLine(String line);
    }

    /**
     * 发送请求并读取 SSE 流，返回累积结果
     *
     * @param httpRequest  已构建的请求
     * @param lineHandler  单行处理回调
     * @param aborted      中止标记
     * @param content      回答文本累积
     * @param finishReason 结束原因（下标 0）
     * @return 结果
     */
    static LlmChatResult streamSse(HttpRequest httpRequest, SseLineHandler lineHandler, BooleanSupplier aborted,
                                   StringBuilder content, String[] finishReason) {
        try {
            HttpResponse<InputStream> response = newHttpClient().send(httpRequest, HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            if (status != 200) {
                discard(response.body());
                log.warn("ai chat upstream returned http status={}", status);
                throw mapHttpError(status);
            }
            boolean abortedFlag = readSse(response.body(), lineHandler, aborted);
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

    private static boolean readSse(InputStream body, SseLineHandler lineHandler, BooleanSupplier aborted) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (aborted.getAsBoolean()) {
                    return true;
                }
                if (lineHandler.onLine(line)) {
                    return aborted.getAsBoolean();
                }
            }
        }
        return aborted.getAsBoolean();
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

    static HttpRequest.Builder requestBuilder(String url) {
        return HttpRequest.newBuilder(URI.create(url))
            .timeout(REQUEST_TIMEOUT)
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream");
    }

    static HttpRequest.Builder getJsonRequest(String url) {
        return HttpRequest.newBuilder(URI.create(url))
            .timeout(REQUEST_TIMEOUT)
            .header("Accept", "application/json")
            .GET();
    }

    /**
     * GET 请求并读取响应文本（非 200 映射为 {@link LlmException}）
     */
    static String getText(HttpRequest request) {
        try {
            HttpResponse<InputStream> response = newHttpClient().send(request, HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            if (status != 200) {
                discard(response.body());
                log.warn("ai model list upstream returned http status={}", status);
                throw mapHttpError(status);
            }
            try (InputStream body = response.body()) {
                return new String(body.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (LlmException e) {
            throw e;
        } catch (HttpTimeoutException e) {
            throw new LlmException(LlmErrorCode.TIMEOUT, I18nMessageUtil.get("i18n.ai_chat_timeout.2f6a"), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException(LlmErrorCode.NETWORK_ERROR, I18nMessageUtil.get("i18n.ai_chat_network_error.e4d9"), e);
        } catch (IOException e) {
            throw new LlmException(LlmErrorCode.NETWORK_ERROR, I18nMessageUtil.get("i18n.ai_chat_network_error.e4d9"), e);
        }
    }

    static HttpRequest.BodyPublisher jsonBody(JSONObject body) {
        return HttpRequest.BodyPublishers.ofString(body.toJSONString(), StandardCharsets.UTF_8);
    }

    private static void discard(InputStream body) {
        try (InputStream ignored = body) {
            ignored.readNBytes(ERROR_BODY_LIMIT);
        } catch (IOException ignored) {
            // 忽略错误响应体读取失败
        }
    }

    private static LlmException mapHttpError(int status) {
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
