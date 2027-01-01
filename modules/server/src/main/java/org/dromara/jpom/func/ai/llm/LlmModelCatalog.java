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

import java.io.IOException;
import java.io.InputStream;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 按协议拉取模型服务的可用模型列表（模型发现，Spring AI 未提供统一接口，走各协议的标准 REST）：
 * <ul>
 *     <li>OpenAI 兼容：{@code GET {baseUrl}/models}（{@code Authorization: Bearer <apiKey>}），取 {@code data[].id} 或 {@code models[].id}；</li>
 *     <li>Anthropic：{@code GET {baseUrl}/models?limit=1000}（{@code x-api-key} + {@code anthropic-version}），按 {@code has_more}/{@code last_id} 翻页。</li>
 * </ul>
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Slf4j
public final class LlmModelCatalog {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final String ANTHROPIC_VERSION = "2023-06-01";
    private static final int ANTHROPIC_PAGE_LIMIT = 1000;
    private static final int MAX_PAGES = 5;
    private static final int ERROR_BODY_LIMIT = 4096;

    private LlmModelCatalog() {
    }

    /**
     * 模型条目：id 为发送给模型服务的模型名，name 为展示名（没有则为 id）
     */
    public record LlmModelItem(String id, String name) {
    }

    /**
     * 拉取模型列表
     */
    public static List<LlmModelItem> list(LlmProtocol protocol, String baseUrl, String apiKey) {
        if (protocol == LlmProtocol.ANTHROPIC) {
            return listAnthropic(baseUrl, apiKey);
        }
        return listOpenAi(baseUrl, apiKey);
    }

    private static List<LlmModelItem> listOpenAi(String baseUrl, String apiKey) {
        HttpRequest request = getJsonRequest(modelsUrl(baseUrl))
            .header("Authorization", "Bearer " + apiKey)
            .build();
        JSONArray array = extractArray(getText(request));
        List<LlmModelItem> items = new ArrayList<>();
        if (array == null) {
            return items;
        }
        for (int i = 0; i < array.size(); i++) {
            JSONObject item = array.getJSONObject(i);
            if (item == null) {
                continue;
            }
            String id = StrUtil.blankToDefault(item.getString("id"), item.getString("name"));
            if (StrUtil.isBlank(id)) {
                continue;
            }
            items.add(new LlmModelItem(id, StrUtil.blankToDefault(item.getString("name"), id)));
        }
        return items;
    }

    private static List<LlmModelItem> listAnthropic(String baseUrl, String apiKey) {
        List<LlmModelItem> items = new ArrayList<>();
        String afterId = null;
        for (int page = 0; page < MAX_PAGES; page++) {
            StringBuilder url = new StringBuilder(modelsUrl(baseUrl)).append("?limit=").append(ANTHROPIC_PAGE_LIMIT);
            if (StrUtil.isNotBlank(afterId)) {
                url.append("&after_id=").append(URLEncoder.encode(afterId, StandardCharsets.UTF_8));
            }
            HttpRequest request = getJsonRequest(url.toString())
                .header("x-api-key", apiKey)
                .header("anthropic-version", ANTHROPIC_VERSION)
                .build();
            JSONObject json = parseObject(getText(request));
            if (json == null) {
                break;
            }
            JSONArray array = json.getJSONArray("data");
            if (array == null) {
                break;
            }
            for (int i = 0; i < array.size(); i++) {
                JSONObject item = array.getJSONObject(i);
                if (item == null) {
                    continue;
                }
                String id = item.getString("id");
                if (StrUtil.isBlank(id)) {
                    continue;
                }
                items.add(new LlmModelItem(id, StrUtil.blankToDefault(item.getString("display_name"), id)));
            }
            String lastId = json.getString("last_id");
            boolean hasMore = Boolean.TRUE.equals(json.getBoolean("has_more"));
            if (!hasMore || StrUtil.isBlank(lastId) || StrUtil.equals(lastId, afterId)) {
                break;
            }
            afterId = lastId;
        }
        return items;
    }

    private static JSONArray extractArray(String text) {
        try {
            Object parsed = JSON.parse(text);
            if (parsed instanceof JSONArray) {
                return (JSONArray) parsed;
            }
            if (parsed instanceof JSONObject) {
                JSONObject json = (JSONObject) parsed;
                JSONArray data = json.getJSONArray("data");
                return data != null ? data : json.getJSONArray("models");
            }
        } catch (Exception e) {
            throw new LlmException(LlmErrorCode.PROTOCOL_ERROR, I18nMessageUtil.get("i18n.ai_chat_protocol_error.7c5b"));
        }
        return null;
    }

    private static JSONObject parseObject(String text) {
        try {
            return JSON.parseObject(text);
        } catch (Exception e) {
            throw new LlmException(LlmErrorCode.PROTOCOL_ERROR, I18nMessageUtil.get("i18n.ai_chat_protocol_error.7c5b"));
        }
    }

    static String modelsUrl(String baseUrl) {
        String url = StrUtil.removeSuffix(StrUtil.trim(baseUrl), "/");
        if (StrUtil.endWith(url, "/models")) {
            return url;
        }
        return url + "/models";
    }

    private static HttpRequest.Builder getJsonRequest(String url) {
        return HttpRequest.newBuilder(URI.create(url))
            .timeout(REQUEST_TIMEOUT)
            .header("Accept", "application/json")
            .GET();
    }

    private static String getText(HttpRequest request) {
        try {
            HttpResponse<InputStream> response = newHttpClient().send(request, HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            if (status != 200) {
                try (InputStream ignored = response.body()) {
                    ignored.readNBytes(ERROR_BODY_LIMIT);
                }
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

    private static HttpClient newHttpClient() {
        HttpClient.Builder builder = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL);
        ProxySelector proxySelector = ProxySelector.getDefault();
        if (proxySelector != null) {
            builder.proxy(proxySelector);
        }
        return builder.build();
    }

    private static LlmException mapHttpError(int status) {
        // 模型列表接口不是所有兼容服务都提供（如火山方舟 Agent Plan 的 /models 返回 401/404）：
        // 不能直接按鉴权失败提示，否则用户会误以为 Key 无效，实际对话接口可用。
        if (status == 401 || status == 403 || status == 404 || status == 405) {
            return new LlmException(LlmErrorCode.AUTH_FAILED,
                StrUtil.format(I18nMessageUtil.get("i18n.ai_models_list_unsupported.c7a1"), status));
        }
        if (status == 429) {
            return new LlmException(LlmErrorCode.RATE_LIMITED, I18nMessageUtil.get("i18n.ai_chat_rate_limited.5f7c"));
        }
        return new LlmException(LlmErrorCode.UPSTREAM_ERROR, StrUtil.format(I18nMessageUtil.get("i18n.ai_chat_upstream_error.3d1a"), status));
    }
}
