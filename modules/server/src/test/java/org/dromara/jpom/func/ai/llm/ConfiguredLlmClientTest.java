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
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.func.ai.service.AiConfigService;
import org.dromara.jpom.func.ai.service.AiToolAuditService;
import org.dromara.jpom.func.ai.tool.AgentTool;
import org.dromara.jpom.func.ai.tool.ToolCallContext;
import org.dromara.jpom.func.ai.tool.ToolRegistry;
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
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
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
        return new ConfiguredLlmClient(configService, new ToolRegistry(Collections.emptyList()), Mockito.mock(AiToolAuditService.class));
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
            .streamChat(request(), LlmStreamListener.ofDelta(deltas::add), () -> false);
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
            .streamChat(request(), LlmStreamListener.ofDelta(deltas::add), () -> false);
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
                .streamChat(request(), LlmStreamListener.ofDelta(delta -> {
                }), () -> false));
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
            .streamChat(request(), LlmStreamListener.ofDelta(delta -> {
                deltas.add(delta);
                aborted.set(true);
            }), aborted::get);
        Assertions.assertTrue(result.isAborted());
        Assertions.assertEquals("first", result.getContent());
        Assertions.assertEquals(Arrays.asList("first"), deltas);
    }

    @Test
    public void testToolCallingLoopUsesCurrentUserContext() throws Exception {
        AtomicReference<String> secondBody = new AtomicReference<>();
        AtomicInteger counter = new AtomicInteger();
        String base = start(exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (counter.incrementAndGet() == 1) {
                String toolChunk = "data: {\"id\":\"c1\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"demo-model\",\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"tool_calls\":[{\"index\":0,\"id\":\"call_1\",\"type\":\"function\",\"function\":{\"name\":\"probe_tool\",\"arguments\":\"{\\\"q\\\":\\\"x\\\"}\"}}]},\"finish_reason\":null}]}";
                String doneChunk = "data: {\"id\":\"c1\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"demo-model\",\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"tool_calls\"}]}";
                writeSse(exchange, toolChunk, doneChunk, "data: [DONE]");
            } else {
                secondBody.set(body);
                writeSse(exchange, openAiChunk("工具结果已返回", null), openAiChunk(null, "stop"), "data: [DONE]");
            }
        });
        AtomicReference<String> seenUserId = new AtomicReference<>();
        AtomicReference<String> seenWorkspace = new AtomicReference<>();
        AgentTool tool = new AgentTool() {
            @Override
            public String name() {
                return "probe_tool";
            }

            @Override
            public String description() {
                return "probe tool";
            }

            @Override
            public String inputSchema() {
                return "{\"type\":\"object\",\"properties\":{\"q\":{\"type\":\"string\"}}}";
            }

            @Override
            public String execute(ToolCallContext context, JSONObject arguments) {
                seenUserId.set(context.userId());
                seenWorkspace.set(context.workspaceId());
                return "{\"ok\":true,\"data\":{\"q\":\"" + arguments.getString("q") + "\"}}";
            }
        };
        AiConfigService configService = Mockito.mock(AiConfigService.class);
        AiEndpoint modeEndpoint = endpoint(LlmProtocol.OPENAI_COMPAT, base + "/v1", 1024, 0.7d);
        Mockito.when(configService.requireEndpoint()).thenReturn(modeEndpoint);
        Mockito.when(configService.requireEndpoint(Mockito.any(), Mockito.any(), Mockito.any())).thenReturn(modeEndpoint);
        LlmClient client = new ConfiguredLlmClient(configService, new ToolRegistry(Collections.singletonList(tool)), Mockito.mock(AiToolAuditService.class));
        List<String> deltas = new ArrayList<>();
        LlmChatRequest request = new LlmChatRequest(Arrays.asList(new LlmMessage("user", "查询")), "user-u1", "WS1", "session-s1");
        LlmChatResult result = client.streamChat(request, LlmStreamListener.ofDelta(deltas::add), () -> false);
        Assertions.assertEquals("工具结果已返回", result.getContent());
        Assertions.assertEquals("user-u1", seenUserId.get());
        Assertions.assertEquals("WS1", seenWorkspace.get());
        Assertions.assertEquals(2, counter.get());
        Assertions.assertTrue(secondBody.get().contains("tool-result") || secondBody.get().contains("工具结果") || secondBody.get().contains("probe_tool"), "second body: " + secondBody.get());
    }

    @Test
    public void testToolRoundsLimit() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        String base = start(exchange -> {
            exchange.getRequestBody().readAllBytes();
            calls.incrementAndGet();
            String toolChunk = "data: {\"id\":\"c1\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"demo-model\",\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"tool_calls\":[{\"index\":0,\"id\":\"call_1\",\"type\":\"function\",\"function\":{\"name\":\"probe_tool\",\"arguments\":\"{}\"}}]},\"finish_reason\":null}]}";
            String doneChunk = "data: {\"id\":\"c1\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"demo-model\",\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"tool_calls\"}]}";
            writeSse(exchange, toolChunk, doneChunk, "data: [DONE]");
        });
        AtomicInteger invoked = new AtomicInteger();
        AgentTool tool = new AgentTool() {
            @Override
            public String name() {
                return "probe_tool";
            }

            @Override
            public String description() {
                return "probe tool";
            }

            @Override
            public String inputSchema() {
                return "{\"type\":\"object\",\"properties\":{}}";
            }

            @Override
            public String execute(ToolCallContext context, JSONObject arguments) {
                invoked.incrementAndGet();
                return "{\"ok\":true,\"data\":{}}";
            }
        };
        AiConfigService configService = Mockito.mock(AiConfigService.class);
        Mockito.when(configService.requireEndpoint()).thenReturn(endpoint(LlmProtocol.OPENAI_COMPAT, base + "/v1", 1024, 0.7d));
        LlmClient client = new ConfiguredLlmClient(configService, new ToolRegistry(Collections.singletonList(tool)), Mockito.mock(AiToolAuditService.class));
        LlmChatRequest request = new LlmChatRequest(Arrays.asList(new LlmMessage("user", "hi")), "user-u1", "WS1", "session-s1");
        Assertions.assertThrows(LlmException.class, () -> client.streamChat(request, LlmStreamListener.ofDelta(delta -> {
        }), () -> false));
        Assertions.assertEquals(4, invoked.get());
        Assertions.assertEquals(5, calls.get());
    }

    @Test
    public void testThinkingModeAndToolEvents() throws Exception {
        AtomicReference<String> firstBody = new AtomicReference<>();
        AtomicInteger counter = new AtomicInteger();
        String base = start(exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (counter.incrementAndGet() == 1) {
                firstBody.set(body);
                String toolChunk = "data: {\"id\":\"c1\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"demo-model\",\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\",\"tool_calls\":[{\"index\":0,\"id\":\"call_1\",\"type\":\"function\",\"function\":{\"name\":\"probe_tool\",\"arguments\":\"{}\"}}]},\"finish_reason\":null}]}";
                String doneChunk = "data: {\"id\":\"c1\",\"object\":\"chat.completion.chunk\",\"created\":1,\"model\":\"demo-model\",\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"tool_calls\"}]}";
                writeSse(exchange, toolChunk, doneChunk, "data: [DONE]");
            } else {
                writeSse(exchange, openAiChunk("完成", null), openAiChunk(null, "stop"), "data: [DONE]");
            }
        });
        AgentTool tool = new AgentTool() {
            @Override
            public String name() {
                return "probe_tool";
            }

            @Override
            public String description() {
                return "probe";
            }

            @Override
            public String inputSchema() {
                return "{\"type\":\"object\",\"properties\":{}}";
            }

            @Override
            public String execute(ToolCallContext context, JSONObject arguments) {
                return "{\"ok\":true,\"data\":{}}";
            }
        };
        AiConfigService configService = Mockito.mock(AiConfigService.class);
        AiEndpoint endpoint = new AiEndpoint(LlmProtocol.OPENAI_COMPAT, base + "/v1", "sk-test", "demo-model", 1024, 0.7d,
            "p1", "Provider A", 64000, "high", true);
        Mockito.when(configService.requireEndpoint()).thenReturn(endpoint);
        LlmClient client = new ConfiguredLlmClient(configService, new ToolRegistry(Collections.singletonList(tool)), Mockito.mock(AiToolAuditService.class));
        List<String> toolCalls = new ArrayList<>();
        List<String> toolResults = new ArrayList<>();
        LlmStreamListener listener = new LlmStreamListener() {
            @Override
            public void onDelta(String content) {
            }

            @Override
            public void onToolCall(String id, String name, String arguments) {
                toolCalls.add(name + ":" + arguments);
            }

            @Override
            public void onToolResult(String id, String name, boolean success, String result) {
                toolResults.add(name + ":" + success);
            }
        };
        LlmChatResult result = client.streamChat(request(), listener, () -> false);
        Assertions.assertEquals("完成", result.getContent());
        Assertions.assertEquals(1, result.getToolCalls().size());
        Assertions.assertEquals("probe_tool", result.getToolCalls().get(0).getString("name"));
        Assertions.assertEquals(1, toolCalls.size());
        Assertions.assertEquals(1, toolResults.size());
        Assertions.assertTrue(firstBody.get().contains("\"reasoning_effort\":\"high\""), "request body: " + firstBody.get());
    }

    @Test
    public void testAnthropicThinkingRequest() throws Exception {
        AtomicReference<String> body = new AtomicReference<>();
        String base = start(exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            writeSse(exchange,
                "event: message_start\ndata: {\"type\":\"message_start\",\"message\":{\"id\":\"msg_1\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"demo-model\",\"content\":[],\"stop_reason\":null,\"stop_sequence\":null,\"usage\":{\"input_tokens\":10,\"output_tokens\":1}}}",
                "event: content_block_start\ndata: {\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}",
                "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"ok\"}}",
                "event: content_block_stop\ndata: {\"type\":\"content_block_stop\",\"index\":0}",
                "event: message_delta\ndata: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\",\"stop_sequence\":null},\"usage\":{\"output_tokens\":1}}",
                "event: message_stop\ndata: {\"type\":\"message_stop\"}");
        });
        AiConfigService configService = Mockito.mock(AiConfigService.class);
        AiEndpoint endpoint = new AiEndpoint(LlmProtocol.ANTHROPIC, base, "sk-test", "demo-model", 2048, 0.3d,
            "p2", "Provider B", 64000, "high", true);
        Mockito.when(configService.requireEndpoint()).thenReturn(endpoint);
        LlmClient client = new ConfiguredLlmClient(configService, new ToolRegistry(Collections.emptyList()), Mockito.mock(AiToolAuditService.class));
        LlmChatResult result = client.streamChat(request(), LlmStreamListener.ofDelta(delta -> {
        }), () -> false);
        Assertions.assertEquals("ok", result.getContent());
        Assertions.assertTrue(body.get().contains("\"thinking\""), "request body: " + body.get());
        Assertions.assertTrue(body.get().contains("8192"), "request body: " + body.get());
    }

    @Test
    public void testWriteToolHiddenInReadonlyMode() throws Exception {
        AtomicReference<String> body = new AtomicReference<>();
        String base = start(exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            writeSse(exchange, openAiChunk("ok", null), openAiChunk(null, "stop"), "data: [DONE]");
        });
        AgentTool writeTool = new AgentTool() {
            @Override
            public String name() {
                return "probe_write";
            }

            @Override
            public String description() {
                return "write";
            }

            @Override
            public String inputSchema() {
                return "{\"type\":\"object\",\"properties\":{}}";
            }

            @Override
            public boolean readOnly() {
                return false;
            }

            @Override
            public String execute(ToolCallContext context, JSONObject arguments) {
                return "{\"ok\":true}";
            }
        };
        AgentTool readTool = new AgentTool() {
            @Override
            public String name() {
                return "probe_read";
            }

            @Override
            public String description() {
                return "read";
            }

            @Override
            public String inputSchema() {
                return "{\"type\":\"object\",\"properties\":{}}";
            }

            @Override
            public String execute(ToolCallContext context, JSONObject arguments) {
                return "{\"ok\":true}";
            }
        };
        AiConfigService configService = Mockito.mock(AiConfigService.class);
        AiEndpoint modeEndpoint = endpoint(LlmProtocol.OPENAI_COMPAT, base + "/v1", 1024, 0.7d);
        Mockito.when(configService.requireEndpoint()).thenReturn(modeEndpoint);
        Mockito.when(configService.requireEndpoint(Mockito.any(), Mockito.any(), Mockito.any())).thenReturn(modeEndpoint);
        LlmClient client = new ConfiguredLlmClient(configService,
            new ToolRegistry(Arrays.asList(writeTool, readTool)), Mockito.mock(AiToolAuditService.class));
        LlmChatRequest readonlyRequest = new LlmChatRequest(Arrays.asList(new LlmMessage("user", "hi")),
            "user-u1", "WS1", "session-s1", "p1", "demo-model", "off", "readonly");
        client.streamChat(readonlyRequest, LlmStreamListener.ofDelta(delta -> {
        }), () -> false);
        Assertions.assertTrue(body.get().contains("probe_read"), "request body: " + body.get());
        Assertions.assertFalse(body.get().contains("probe_write"), "request body: " + body.get());
        body.set(null);
        LlmChatRequest operateRequest = new LlmChatRequest(Arrays.asList(new LlmMessage("user", "hi")),
            "user-u1", "WS1", "session-s1", "p1", "demo-model", "off", "operate");
        client.streamChat(operateRequest, LlmStreamListener.ofDelta(delta -> {
        }), () -> false);
        Assertions.assertTrue(body.get().contains("probe_write"), "request body: " + body.get());
    }

    @Test
    public void testBaseUrlNormalization() {
        Assertions.assertEquals("https://api.example.com/v1", ConfiguredLlmClient.openAiBaseUrl("https://api.example.com/v1/chat/completions"));
        Assertions.assertEquals("https://api.example.com/v1", ConfiguredLlmClient.openAiBaseUrl("https://api.example.com/v1/"));
        Assertions.assertEquals("https://api.example.com", ConfiguredLlmClient.anthropicBaseUrl("https://api.example.com/v1/messages"));
        Assertions.assertEquals("https://api.example.com", ConfiguredLlmClient.anthropicBaseUrl("https://api.example.com/"));
    }
}
