/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.monitor;

import com.alibaba.fastjson2.JSONObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.dromara.jpom.model.data.MonitorModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HTTP 监控检查器单测（本地 HttpServer，不访问外部网络）
 *
 * @author jpom
 * @since 2026/12/31
 */
public class HttpMonitorCheckerTest {

    private HttpServer server;
    private int port;
    private String baseUrl;
    private HttpMonitorChecker checker;

    @BeforeEach
    public void setUp() throws IOException {
        checker = new HttpMonitorChecker();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        baseUrl = "http://127.0.0.1:" + port;
        server.createContext("/ok", exchange -> respond(exchange, 200, "hello"));
        server.createContext("/bad", exchange -> respond(exchange, 500, "error"));
        server.createContext("/keyword", exchange -> respond(exchange, 200, "alpha beta gamma"));
        server.createContext("/large", exchange -> {
            StringBuilder body = new StringBuilder();
            for (int i = 0; i < 8500; i++) {
                body.append('a');
            }
            body.append("MARKER");
            respond(exchange, 200, body.toString());
        });
        server.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().add("Location", baseUrl + "/ok");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/head", exchange -> {
            if ("HEAD".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
            } else {
                respond(exchange, 200, "hello");
            }
        });
        server.start();
    }

    @AfterEach
    public void tearDown() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
        exchange.close();
    }

    private MonitorCheckResult check(MonitorModel.MonitorTarget target) {
        MonitorModel model = new MonitorModel();
        model.targets(Collections.singletonList(target));
        List<MonitorCheckResult> results = checker.check(model);
        assertEquals(1, results.size());
        return results.get(0);
    }

    private MonitorModel.MonitorTarget target(String path) {
        MonitorModel.MonitorTarget target = new MonitorModel.MonitorTarget();
        target.setName("test-" + path);
        target.setUrl(baseUrl + path);
        return target;
    }

    @Test
    public void testOkWithDefaults() {
        MonitorCheckResult result = check(target("/ok"));
        assertTrue(result.isOk());
        assertEquals(baseUrl + "/ok", result.getTargetKey());
        JSONObject metrics = result.getMetrics();
        assertNotNull(metrics);
        assertEquals(200, metrics.getIntValue("statusCode"));
        assertTrue(metrics.getLongValue("responseMs") >= 0);
        assertNotNull(result.getContent());
        assertFalse(result.getContent().trim().isEmpty());
    }

    @Test
    public void testStatusMismatch() {
        MonitorModel.MonitorTarget target = target("/bad");
        target.setExpectStatus("200");
        MonitorCheckResult result = check(target);
        assertFalse(result.isOk());
        assertNotNull(result.getTitle());
        assertNotNull(result.getContent());
        assertFalse(result.getContent().trim().isEmpty());
        assertFalse(result.getContent().contains("\n"));
        assertEquals(500, result.getMetrics().getIntValue("statusCode"));
    }

    @Test
    public void testKeywordMatchAndInversion() {
        MonitorModel.MonitorTarget matched = target("/keyword");
        matched.setKeyword("alpha");
        assertTrue(check(matched).isOk());

        MonitorModel.MonitorTarget missing = target("/keyword");
        missing.setKeyword("missing");
        MonitorCheckResult missingResult = check(missing);
        assertFalse(missingResult.isOk());
        assertNotNull(missingResult.getContent());
        assertFalse(missingResult.getContent().trim().isEmpty());

        MonitorModel.MonitorTarget forbidden = target("/keyword");
        forbidden.setKeyword("alpha");
        forbidden.setKeywordInverted(Boolean.TRUE);
        MonitorCheckResult forbiddenResult = check(forbidden);
        assertFalse(forbiddenResult.isOk());
        assertNotNull(forbiddenResult.getContent());
        assertFalse(forbiddenResult.getContent().trim().isEmpty());

        MonitorModel.MonitorTarget invertedOk = target("/keyword");
        invertedOk.setKeyword("missing");
        invertedOk.setKeywordInverted(Boolean.TRUE);
        assertTrue(check(invertedOk).isOk());
    }

    @Test
    public void testHeadMethod() {
        MonitorModel.MonitorTarget target = target("/head");
        target.setMethod("HEAD");
        MonitorCheckResult result = check(target);
        assertTrue(result.isOk());
        assertEquals(200, result.getMetrics().getIntValue("statusCode"));
    }

    @Test
    public void testRedirectFollowed() {
        MonitorModel.MonitorTarget target = target("/redirect");
        target.setExpectStatus("200");
        MonitorCheckResult result = check(target);
        assertTrue(result.isOk());
        assertEquals(200, result.getMetrics().getIntValue("statusCode"));
    }

    @Test
    public void testBodyReadLimitedTo8Kb() {
        MonitorModel.MonitorTarget beyond = target("/large");
        beyond.setKeyword("MARKER");
        assertFalse(check(beyond).isOk());

        MonitorModel.MonitorTarget inside = target("/large");
        inside.setKeyword("aaaa");
        assertTrue(check(inside).isOk());
    }

    @Test
    public void testConnectionFailure() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            closedPort = socket.getLocalPort();
        }
        MonitorModel.MonitorTarget target = new MonitorModel.MonitorTarget();
        target.setName("closed");
        target.setUrl("http://127.0.0.1:" + closedPort + "/");
        target.setTimeoutSeconds(1);
        MonitorCheckResult result = check(target);
        assertFalse(result.isOk());
        assertNotNull(result.getTitle());
        assertNotNull(result.getContent());
        assertFalse(result.getContent().contains("\n"));
        assertTrue(result.getContent().length() <= 300);
    }
}
