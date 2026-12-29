/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.transport.tunnel.ws;

import com.sun.net.httpserver.HttpServer;
import org.dromara.jpom.transport.tunnel.TunnelFrame;
import org.dromara.jpom.transport.tunnel.TunnelFrameType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 隧道本机 HTTP 转发：逐跳头（hop-by-hop）匹配必须与 JVM 默认 Locale 无关。
 * <p>
 * 土耳其语 Locale 下大写 I 小写化得到无点 ı（{@code ACCEPT-ENCODING -> accept-encodıng}），
 * 若不使用 {@link Locale#ROOT}，逐跳头会绕过跳过集合被转发到本机接口或回传服务端。
 */
public class LocalHttpTunnelHandlerLocaleTest {

    private Locale originalLocale;

    @AfterEach
    public void restoreLocale() {
        if (originalLocale != null) {
            Locale.setDefault(originalLocale);
            originalLocale = null;
        }
    }

    @Test
    public void testSkipHopByHopHeadersUnderTurkishLocale() throws Exception {
        originalLocale = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));

        AtomicReference<Map<String, String>> received = new AtomicReference<>();
        HttpServer stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stub.createContext("/echo", exchange -> {
            Map<String, String> headers = new HashMap<>();
            exchange.getRequestHeaders().forEach((name, values) -> headers.put(name.toLowerCase(Locale.ROOT), String.join(",", values)));
            received.set(headers);
            exchange.getResponseHeaders().add("KEEP-ALIVE", "timeout=5");
            exchange.getResponseHeaders().add("X-CUSTOM", "ok");
            byte[] body = "ok".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream outputStream = exchange.getResponseBody()) {
                outputStream.write(body);
            }
        });
        stub.start();
        try {
            LocalHttpTunnelHandler handler = new LocalHttpTunnelHandler("http://127.0.0.1:" + stub.getAddress().getPort(), Collections.emptyMap(), 5);
            TunnelFrame frame = new TunnelFrame(TunnelFrameType.REQ);
            frame.setMethod("GET");
            frame.setPath("/echo");
            Map<String, String> requestHeaders = new LinkedHashMap<>();
            requestHeaders.put("ACCEPT-ENCODING", "gzip");
            requestHeaders.put("X-Trace", "t1");
            frame.setHeaders(requestHeaders);

            Map<String, String> responseHeaders = new LinkedHashMap<>();
            AtomicInteger status = new AtomicInteger();
            handler.handle(frame, new byte[0], new TunnelResponseSender() {
                @Override
                public void head(int code, Map<String, String> headers) {
                    status.set(code);
                    responseHeaders.putAll(headers);
                }

                @Override
                public void write(byte[] payload) {
                }

                @Override
                public void end() {
                }

                @Override
                public void abort(int code, String msg) {
                    Assertions.fail("不应中止响应：" + code + " " + msg);
                }
            });

            Assertions.assertEquals(200, status.get());
            Map<String, String> got = received.get();
            Assertions.assertNotNull(got);
            Assertions.assertFalse(got.containsKey("accept-encoding"), "逐跳请求头不得转发到本机接口：" + got);
            Assertions.assertEquals("t1", got.get("x-trace"));
            boolean keepAliveForwarded = responseHeaders.keySet().stream().anyMatch(name -> "keep-alive".equalsIgnoreCase(name));
            Assertions.assertFalse(keepAliveForwarded, "逐跳响应头不得回传服务端：" + responseHeaders);
            String custom = responseHeaders.entrySet().stream()
                .filter(entry -> "x-custom".equalsIgnoreCase(entry.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
            Assertions.assertEquals("ok", custom);
        } finally {
            stub.stop(0);
        }
    }
}
