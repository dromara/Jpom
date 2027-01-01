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
 * Anthropic Messages 协议客户端回归：请求形状（x-api-key / anthropic-version / system / max_tokens）与流式事件解析
 *
 * @author jpom
 */
public class AnthropicLlmClientTest {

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
        server.createContext("/v1/messages", exchange -> handler.handle(exchange));
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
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

    private static LlmChatRequest request() {
        return new LlmChatRequest(Arrays.asList(new LlmMessage("system", "系统提示"), new LlmMessage("user", "你好")));
    }

    @Test
    public void testStreamParsesAnthropicEvents() throws Exception {
        AtomicReference<String> apiKey = new AtomicReference<>();
        AtomicReference<String> version = new AtomicReference<>();
        AtomicReference<String> bodyText = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        String baseUrl = start(exchange -> {
            path.set(exchange.getRequestURI().getPath());
            apiKey.set(exchange.getRequestHeaders().getFirst("x-api-key"));
            version.set(exchange.getRequestHeaders().getFirst("anthropic-version"));
            bodyText.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            writeSse(exchange,
                "data: {\"type\":\"message_start\",\"message\":{\"id\":\"msg_1\"}}",
                "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"你\"}}",
                "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"好\"}}",
                "data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}",
                "data: {\"type\":\"message_stop\"}");
        });
        List<String> deltas = new ArrayList<>();
        AiEndpoint endpoint = new AiEndpoint(LlmProtocol.ANTHROPIC, baseUrl, "sk-ant", "claude-demo", 2048, 0.3);
        LlmChatResult result = AnthropicLlmClient.stream(endpoint, request(), deltas::add, () -> false);
        Assertions.assertEquals("你好", result.getContent());
        Assertions.assertEquals("end_turn", result.getFinishReason());
        Assertions.assertFalse(result.isAborted());
        Assertions.assertEquals(Arrays.asList("你", "好"), deltas);
        Assertions.assertEquals("/v1/messages", path.get());
        Assertions.assertEquals("sk-ant", apiKey.get());
        Assertions.assertEquals("2023-06-01", version.get());
        Assertions.assertTrue(bodyText.get().contains("\"model\":\"claude-demo\""));
        Assertions.assertTrue(bodyText.get().contains("\"max_tokens\":2048"));
        Assertions.assertTrue(bodyText.get().contains("\"system\":\"系统提示\""));
        Assertions.assertTrue(bodyText.get().contains("\"stream\":true"));
    }

    @Test
    public void testHttpErrorMapping() throws Exception {
        String baseUrl = start(exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(401, 0);
            try (OutputStream outputStream = exchange.getResponseBody()) {
                outputStream.write("{\"error\":\"unauthorized\"}".getBytes(StandardCharsets.UTF_8));
            }
        });
        AiEndpoint endpoint = new AiEndpoint(LlmProtocol.ANTHROPIC, baseUrl, "sk-ant", "claude-demo", null, null);
        LlmException exception = Assertions.assertThrows(LlmException.class,
            () -> AnthropicLlmClient.stream(endpoint, request(), delta -> {
            }, () -> false));
        Assertions.assertEquals(LlmErrorCode.AUTH_FAILED, exception.getCode());
        Assertions.assertFalse(exception.getMessage().contains("sk-ant"));
    }

    @Test
    public void testAbortStopsReading() throws Exception {
        String baseUrl = start(exchange -> writeSse(exchange,
            "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"first\"}}",
            "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"second\"}}",
            "data: {\"type\":\"message_stop\"}"));
        AtomicBoolean aborted = new AtomicBoolean(false);
        List<String> deltas = new ArrayList<>();
        AiEndpoint endpoint = new AiEndpoint(LlmProtocol.ANTHROPIC, baseUrl, "sk-ant", "claude-demo", null, null);
        LlmChatResult result = AnthropicLlmClient.stream(endpoint, request(), delta -> {
            deltas.add(delta);
            aborted.set(true);
        }, aborted::get);
        Assertions.assertTrue(result.isAborted());
        Assertions.assertEquals("first", result.getContent());
    }

    @Test
    public void testMessagesUrlNormalization() {
        Assertions.assertEquals("https://api.anthropic.com/v1/messages", AnthropicLlmClient.messagesUrl("https://api.anthropic.com/v1/"));
        Assertions.assertEquals("https://api.anthropic.com/v1/messages", AnthropicLlmClient.messagesUrl("https://api.anthropic.com/v1"));
        Assertions.assertEquals("https://api.anthropic.com/v1/messages", AnthropicLlmClient.messagesUrl("https://api.anthropic.com/v1/messages"));
    }

    @Test
    public void testProtocolParse() {
        Assertions.assertEquals(LlmProtocol.OPENAI_COMPAT, LlmProtocol.parse(null));
        Assertions.assertEquals(LlmProtocol.OPENAI_COMPAT, LlmProtocol.parse("openai"));
        Assertions.assertEquals(LlmProtocol.ANTHROPIC, LlmProtocol.parse("anthropic"));
        Assertions.assertEquals(LlmProtocol.ANTHROPIC, LlmProtocol.parse("ANTHROPIC"));
        Assertions.assertNull(LlmProtocol.parse("unknown-protocol"));
    }
}