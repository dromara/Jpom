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

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 模型列表拉取回归：OpenAI 兼容 {baseUrl}/models、Anthropic /models 分页与请求头、401 错误映射
 *
 * @author jpom
 */
public class LlmModelCatalogTest {

    private HttpServer server;

    @AfterEach
    public void tearDown() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    private interface Handler {
        void handle(HttpExchange exchange) throws IOException;
    }

    private String start(String path, Handler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(path, exchange -> handler.handle(exchange));
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    private static void writeJson(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, 0);
        try (OutputStream outputStream = exchange.getResponseBody()) {
            outputStream.write(bytes);
        }
    }

    @Test
    public void testOpenAiCompatibleModels() throws Exception {
        AtomicReference<String> auth = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        String baseUrl = start("/v1/models", exchange -> {
            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            path.set(exchange.getRequestURI().getPath());
            writeJson(exchange, 200, "{\"object\":\"list\",\"data\":[{\"id\":\"gpt-4o\"},{\"id\":\"gpt-4o-mini\"}]}");
        });
        List<LlmModelCatalog.LlmModelItem> items = LlmModelCatalog.list(LlmProtocol.OPENAI_COMPAT, baseUrl, "sk-test");
        Assertions.assertEquals(2, items.size());
        Assertions.assertEquals("gpt-4o", items.get(0).id());
        Assertions.assertEquals("gpt-4o-mini", items.get(1).id());
        Assertions.assertEquals("/v1/models", path.get());
        Assertions.assertEquals("Bearer sk-test", auth.get());
    }

    @Test
    public void testOpenAiCompatiblePlainArrayAndModelsKey() throws Exception {
        String baseUrl = start("/v1/models", exchange -> writeJson(exchange, 200, "[{\"id\":\"a\"},{\"name\":\"b\"}]"));
        List<LlmModelCatalog.LlmModelItem> items = LlmModelCatalog.list(LlmProtocol.OPENAI_COMPAT, baseUrl, "sk-test");
        Assertions.assertEquals(2, items.size());
        Assertions.assertEquals("a", items.get(0).id());
        Assertions.assertEquals("b", items.get(1).id());
    }

    @Test
    public void testAnthropicModelsWithDisplayName() throws Exception {
        AtomicReference<String> apiKey = new AtomicReference<>();
        AtomicReference<String> version = new AtomicReference<>();
        String baseUrl = start("/v1/models", exchange -> {
            apiKey.set(exchange.getRequestHeaders().getFirst("x-api-key"));
            version.set(exchange.getRequestHeaders().getFirst("anthropic-version"));
            writeJson(exchange, 200, "{\"data\":[{\"id\":\"claude-demo\",\"display_name\":\"Claude Demo\"}],\"has_more\":false,\"last_id\":\"claude-demo\"}");
        });
        List<LlmModelCatalog.LlmModelItem> items = LlmModelCatalog.list(LlmProtocol.ANTHROPIC, baseUrl, "sk-ant");
        Assertions.assertEquals(1, items.size());
        Assertions.assertEquals("claude-demo", items.get(0).id());
        Assertions.assertEquals("Claude Demo", items.get(0).name());
        Assertions.assertEquals("sk-ant", apiKey.get());
        Assertions.assertEquals("2023-06-01", version.get());
    }

    @Test
    public void testAuthErrorMapping() throws Exception {
        String baseUrl = start("/v1/models", exchange -> writeJson(exchange, 401, "{\"error\":\"unauthorized\"}"));
        LlmException exception = Assertions.assertThrows(LlmException.class,
            () -> LlmModelCatalog.list(LlmProtocol.OPENAI_COMPAT, baseUrl, "sk-bad"));
        Assertions.assertEquals(LlmErrorCode.AUTH_FAILED, exception.getCode());
        Assertions.assertFalse(exception.getMessage().contains("sk-bad"));
    }

    @Test
    public void testModelsUrlNormalization() {
        Assertions.assertEquals("https://api.example.com/v1/models", LlmModelCatalog.modelsUrl("https://api.example.com/v1/"));
        Assertions.assertEquals("https://api.example.com/v1/models", LlmModelCatalog.modelsUrl("https://api.example.com/v1"));
        Assertions.assertEquals("https://api.example.com/v1/models", LlmModelCatalog.modelsUrl("https://api.example.com/v1/models"));
    }
}