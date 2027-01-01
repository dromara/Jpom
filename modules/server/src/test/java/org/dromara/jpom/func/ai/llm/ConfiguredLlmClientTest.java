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
import org.dromara.jpom.func.ai.service.AiConfigService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 基于 Spring AI 的模型调用回归：OpenAI 兼容 / Anthropic 流式解析、请求形状、错误映射与中止
 *
 * @author jpom
 */
public class ConfiguredLlmClientTest {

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

    private String start(Handler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> handler.handle(exchange));
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static void writeSse(HttpExchange exchange, String... payloads) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
        exchange.sendResponseHeaders(200, 0);
        try (OutputStream outputStream = exchange.getResponseBody()) {
            for (String payload : payloads) {
                outputStream.write((payload + "\n\n").getBytes(StandardCharsets.UTF_8));
                outputStream.flush();
            }
        }
    }

    private static void writeJson(HttpExchange exchange, int status, String body) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, 0);
        try (OutputStream outputStream = exchange.getResponseBody()) {
            outputStream.write(body.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String openAiChunk(String content, String finishReason) {
        String reason = finishReason == null ? "null" : "\"" + finishReason + "\"";
        String delta = content == null ? "{}" : "{\"content\":\"" + content + "\"}";
        return "data: {\"id\":\"chatcmpl-1\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"demo-model\",\"choices\":[{\"index\":0,\"delta\":" + delta + ",\"finish_reason\":" + reason + "}]}";
    }

    private static LlmChatRequest request() {
        return new LlmChatRequest(Arrays.asList(new LlmMessage("system", "系统提示"), new LlmMessage("user", "你好")));
    }

    private static AiEndpoint endpoint(LlmProtocol protocol, String baseUrl, int maxTokens, double temperature) {
        return new AiEndpoint(protocol, baseUrl, "sk-test", "demo-model", maxTokens, temperature);
    }

    private static LlmClient client(AiEndpoint endpoint) {
        AiConfigService configService = Mockito.mock(AiConfigService.class);
        Mockito.when(configService.requireEndpoint()).thenReturn(endpoint);
        return new ConfiguredLlmClient(configService);
    }

    @Test
    public void testOpenAiCompatibleStream() throws Exception {
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> auth = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        String base = start(exchange -> {
            path.set(exchange.getRequestURI().getPath());
            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            writeSse(exchange, openAiChunk("你", null), openAiChunk("好", null), openAiChunk(null, "stop"), "data: [DONE]");
        });
        List<String> deltas = new ArrayList<>();
        LlmChatResult result = client(endpoint(LlmProtocol.OPENAI_COMPAT, base + "/v1", 1024, 0.7d))
            .streamChat(request(), deltas::add, () -> false);
        Assertions.assertEquals("你好", result.getContent());
        Assertions.assertFalse(result.isAborted());
        Assertions.assertEquals(Arrays.asList("你", "好"), deltas);
        Assertions.assertEquals("/v1/chat/completions", path.get());
        Assertions.assertEquals("Bearer sk-test", auth.get());
        Assertions.assertTrue(body.get().contains("\"model\":\"demo-model\""), "request body: " + body.get());
        Assertions.assertTrue(body.get().contains("\"stream\":true"), "request body: " + body.get());
        Assertions.assertTrue(body.get().contains("1024"), "request body: " + body.get());
        Assertions.assertTrue(body.get().contains("0.7"), "request body: " + body.get());
        Assertions.assertTrue(body.get().contains("系统提示"), "request body: " + body.get());
    }

    @Test
    public void testAnthropicStream() throws Exception {
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> headers = new AtomicReference<>();
        AtomicReference<String> apiKey = new AtomicReference<>();
        AtomicReference<String> version = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        String base = start(exchange -> {
            path.set(exchange.getRequestURI().getPath());
            headers.set(exchange.getRequestHeaders().toString());
            apiKey.set(exchange.getRequestHeaders().getFirst("x-api-key"));
            version.set(exchange.getRequestHeaders().getFirst("anthropic-version"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            writeSse(exchange,
                "event: message_start\ndata: {\"type\":\"message_start\",\"message\":{\"id\":\"msg_1\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"demo-model\",\"content\":[],\"stop_reason\":null,\"stop_sequence\":null,\"usage\":{\"input_tokens\":10,\"output_tokens\":1}}}",
                "event: content_block_start\ndata: {\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}",
                "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"你\"}}",
                "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"好\"}}",
                "event: content_block_stop\ndata: {\"type\":\"content_block_stop\",\"index\":0}",
                "event: message_delta\ndata: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\",\"stop_sequence\":null},\"usage\":{\"output_tokens\":2}}",
                "event: message_stop\ndata: {\"type\":\"message_stop\"}");
        });
        List<String> deltas = new ArrayList<>();
        LlmChatResult result = client(endpoint(LlmProtocol.ANTHROPIC, base, 2048, 0.3d))
            .streamChat(request(), deltas::add, () -> false);
        Assertions.assertEquals("你好", result.getContent());
        Assertions.assertFalse(result.isAborted());
        Assertions.assertEquals(Arrays.asList("你", "好"), deltas);
        Assertions.assertEquals("/v1/messages", path.get());
        Assertions.assertTrue(headers.get().contains("sk-test") && headers.get().contains("sk-test") , "headers: " + headers.get());
        Assertions.assertNotNull(version.get(), "headers: " + headers.get());
        Assertions.assertTrue(body.get().contains("demo-model"), "request body: " + body.get());
        Assertions.assertTrue(body.get().contains("2048"), "request body: " + body.get());
        Assertions.assertTrue(body.get().contains("系统提示"), "request body: " + body.get());
    }

    @Test
    public void testOpenAiErrorMapping() throws Exception {
        assertOpenAiError(401, LlmErrorCode.AUTH_FAILED);
        assertOpenAiError(404, LlmErrorCode.NOT_FOUND);
        assertOpenAiError(429, LlmErrorCode.RATE_LIMITED);
        assertOpenAiError(500, LlmErrorCode.UPSTREAM_ERROR);
    }

    private void assertOpenAiError(int status, LlmErrorCode expect) throws Exception {
        String base = start(exchange -> writeJson(exchange, status, "{\"error\":{\"message\":\"failed\",\"type\":\"invalid_request_error\"}}"));
        LlmException exception = Assertions.assertThrows(LlmException.class,
            () -> client(endpoint(LlmProtocol.OPENAI_COMPAT, base + "/v1", 1024, 0.7d))
                .streamChat(request(), delta -> {
                }, () -> false));
        Assertions.assertEquals(expect, exception.getCode());
        Assertions.assertFalse(exception.getMessage().contains("sk-test"));
        tearDown();
    }

    @Test
    public void testAbortStopsStreaming() throws Exception {
        String base = start(exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream outputStream = exchange.getResponseBody()) {
                for (int i = 0; i < 20; i++) {
                    outputStream.write((openAiChunk(i == 0 ? "first" : "x", null) + "\n\n").getBytes(StandardCharsets.UTF_8));
                    outputStream.flush();
                    try {
                        Thread.sleep(200);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
        });
        AtomicBoolean aborted = new AtomicBoolean(false);
        List<String> deltas = new ArrayList<>();
        LlmChatResult result = client(endpoint(LlmProtocol.OPENAI_COMPAT, base + "/v1", 1024, 0.7d))
            .streamChat(request(), delta -> {
                deltas.add(delta);
                aborted.set(true);
            }, aborted::get);
        Assertions.assertTrue(result.isAborted());
        Assertions.assertEquals("first", result.getContent());
        Assertions.assertEquals(Arrays.asList("first"), deltas);
    }

    @Test
    public void testBaseUrlNormalization() {
        Assertions.assertEquals("https://api.example.com/v1", ConfiguredLlmClient.openAiBaseUrl("https://api.example.com/v1/chat/completions"));
        Assertions.assertEquals("https://api.example.com/v1", ConfiguredLlmClient.openAiBaseUrl("https://api.example.com/v1/"));
        Assertions.assertEquals("https://api.example.com", ConfiguredLlmClient.anthropicBaseUrl("https://api.example.com/v1/messages"));
        Assertions.assertEquals("https://api.example.com", ConfiguredLlmClient.anthropicBaseUrl("https://api.example.com/"));
    }
}