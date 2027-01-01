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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * OpenAI 兼容 LlmClient 回归：本地假模型服务验证流式分帧、中止、HTTP 错误映射与协议错误
 *
 * @author jpom
 */
public class OpenAiCompatibleLlmClientTest {

    private HttpServer server;

    @AfterEach
    public void tearDown() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    private String start(Handler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> handler.handle(exchange));
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    private interface Handler {
        void handle(HttpExchange exchange) throws IOException;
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

    private static String chunk(String content, String finishReason) {
        String reason = finishReason == null ? "null" : "\"" + finishReason + "\"";
        return "data: {\"choices\":[{\"delta\":{\"content\":\"" + content + "\"},\"finish_reason\":" + reason + "}]}";
    }

    private static LlmChatRequest request() {
        return new LlmChatRequest(Arrays.asList(new LlmMessage("user", "你好")));
    }

    @Test
    public void testStreamParsesDeltasAndRequestShape() throws Exception {
        AtomicReference<String> authHeader = new AtomicReference<>();
        AtomicReference<String> bodyText = new AtomicReference<>();
        AtomicReference<String> method = new AtomicReference<>();
        String baseUrl = start(exchange -> {
            authHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            method.set(exchange.getRequestMethod());
            bodyText.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            writeSse(exchange, chunk("你", null), chunk("好", "stop"), "data: [DONE]");
        });
        List<String> deltas = new ArrayList<>();
        LlmChatResult result = OpenAiCompatibleLlmClient.stream(new AiEndpoint(LlmProtocol.OPENAI_COMPAT, baseUrl, "sk-test", "demo-model", 1024, 0.7), request(), deltas::add, () -> false);
        Assertions.assertEquals("你好", result.getContent());
        Assertions.assertEquals("stop", result.getFinishReason());
        Assertions.assertFalse(result.isAborted());
        Assertions.assertEquals(Arrays.asList("你", "好"), deltas);
        Assertions.assertEquals("Bearer sk-test", authHeader.get());
        Assertions.assertEquals("POST", method.get());
        Assertions.assertTrue(bodyText.get().contains("\"model\":\"demo-model\""));
        Assertions.assertTrue(bodyText.get().contains("\"stream\":true"));
        Assertions.assertTrue(bodyText.get().contains("\"max_tokens\":1024"));
        Assertions.assertTrue(bodyText.get().contains("\"temperature\":0.7"));
        Assertions.assertTrue(bodyText.get().contains("你好"));
    }

    @Test
    public void testAbortStopsReading() throws Exception {
        String baseUrl = start(exchange -> writeSse(exchange, chunk("first", null), chunk("second", null), "data: [DONE]"));
        AtomicBoolean aborted = new AtomicBoolean(false);
        List<String> deltas = new ArrayList<>();
        Consumer<String> consumer = deltas::add;
        LlmChatResult result = OpenAiCompatibleLlmClient.stream(new AiEndpoint(LlmProtocol.OPENAI_COMPAT, baseUrl, "sk-test", "demo-model", 1024, 0.7), request(), delta -> {
            consumer.accept(delta);
            aborted.set(true);
        }, aborted::get);
        Assertions.assertTrue(result.isAborted());
        Assertions.assertEquals("first", result.getContent());
        Assertions.assertEquals(Arrays.asList("first"), deltas);
    }

    @Test
    public void testHttpErrorMapping() throws Exception {
        assertErrorCode(401, LlmErrorCode.AUTH_FAILED);
        assertErrorCode(403, LlmErrorCode.AUTH_FAILED);
        assertErrorCode(404, LlmErrorCode.NOT_FOUND);
        assertErrorCode(429, LlmErrorCode.RATE_LIMITED);
        assertErrorCode(500, LlmErrorCode.UPSTREAM_ERROR);
    }

    private void assertErrorCode(int status, LlmErrorCode expect) throws Exception {
        String baseUrl = start(exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, 0);
            try (OutputStream outputStream = exchange.getResponseBody()) {
                outputStream.write("{\"error\":\"failed\"}".getBytes(StandardCharsets.UTF_8));
            }
        });
        LlmException exception = Assertions.assertThrows(LlmException.class,
            () -> OpenAiCompatibleLlmClient.stream(new AiEndpoint(LlmProtocol.OPENAI_COMPAT, baseUrl, "sk-test", "demo-model", 1024, 0.7), request(), delta -> {
            }, () -> false));
        Assertions.assertEquals(expect, exception.getCode());
        Assertions.assertFalse(exception.getMessage().contains("sk-test"));
        tearDown();
    }

    @Test
    public void testMalformedStreamRaisesProtocolError() throws Exception {
        String baseUrl = start(exchange -> writeSse(exchange, "data: not-json"));
        LlmException exception = Assertions.assertThrows(LlmException.class,
            () -> OpenAiCompatibleLlmClient.stream(new AiEndpoint(LlmProtocol.OPENAI_COMPAT, baseUrl, "sk-test", "demo-model", 1024, 0.7), request(), delta -> {
            }, () -> false));
        Assertions.assertEquals(LlmErrorCode.PROTOCOL_ERROR, exception.getCode());
    }

    @Test
    public void testCompletionsUrlNormalization() {
        Assertions.assertEquals("https://api.example.com/v1/chat/completions", OpenAiCompatibleLlmClient.completionsUrl("https://api.example.com/v1/"));
        Assertions.assertEquals("https://api.example.com/v1/chat/completions", OpenAiCompatibleLlmClient.completionsUrl("https://api.example.com/v1"));
        Assertions.assertEquals("https://api.example.com/chat/completions", OpenAiCompatibleLlmClient.completionsUrl("https://api.example.com/chat/completions"));
    }
}