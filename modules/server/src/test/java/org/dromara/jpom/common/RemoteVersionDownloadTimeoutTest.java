/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.common;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 安装包下载的健壮性回归（升级包 / Go 升级容器共用 {@link RemoteVersion#downloadWithTimeout}）
 *
 * <p>背景：历史实现直接用 hutool 的 {@code HttpUtil.downloadFileFromUrl(url, dir)}，默认超时是 -1（无限等待）。
 * 下载中心（Cloudflare）对大文件响应慢或连接半开时，请求线程会一直挂住——页面「下载升级包」点了没反应、
 * 升级包永远停留在旧版本，于是每次发版的插件端升级都失败，历次只能改文案/断言绕过。</p>
 *
 * <p>反证：把 {@code request.timeout(...)} 去掉（或把超时配置改回 0/-1）后，{@link #testReadTimeoutDoesNotHang()}
 * 会一直等下去并超时失败。</p>
 */
public class RemoteVersionDownloadTimeoutTest {

    private HttpServer server;

    @AfterEach
    public void tearDown() {
        System.clearProperty(RemoteVersion.READ_TIMEOUT_ENV);
        System.clearProperty(RemoteVersion.RETRY_DELAY_ENV);
        System.clearProperty(RemoteVersion.CONNECT_TIMEOUT_ENV);
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    private String startServer(int delayMillis, int status, byte[] body) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/pkg.zip", exchange -> {
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(status, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/pkg.zip";
    }

    private File tempDir() throws Exception {
        return Files.createTempDirectory("jpom-download-test").toFile();
    }

    @Test
    public void testReadTimeoutDoesNotHang() throws Exception {
        System.setProperty(RemoteVersion.READ_TIMEOUT_ENV, "1");
        System.setProperty(RemoteVersion.RETRY_DELAY_ENV, "0");
        String url = startServer(4000, 200, "payload".getBytes(StandardCharsets.UTF_8));
        long startAt = System.currentTimeMillis();
        RemoteVersion.DownloadFailedException error = assertThrows(RemoteVersion.DownloadFailedException.class,
            () -> RemoteVersion.downloadWithTimeout(url, tempDir()));
        long elapsed = System.currentTimeMillis() - startAt;
        assertTrue(elapsed < 3500, "读取超时必须生效，实际耗时 " + elapsed + "ms");
        assertTrue(error.getMessage().contains("readTimeout"), "提示要带超时配置，便于用户自查：" + error.getMessage());
        assertTrue(error.getMessage().contains("pkg.zip"), "提示要带下载地址：" + error.getMessage());
    }

    @Test
    public void testAuthorizeFailureIsNotSilentlyFallingBack() throws Exception {
        String url = startServer(0, 403, "forbidden".getBytes(StandardCharsets.UTF_8));
        assertThrows(RemoteVersion.DownloadAuthorizeException.class,
            () -> RemoteVersion.downloadWithTimeout(url, tempDir()));
    }

    @Test
    public void testServerErrorIsFailingFast() throws Exception {
        String url = startServer(0, 500, "boom".getBytes(StandardCharsets.UTF_8));
        RemoteVersion.DownloadFailedException error = assertThrows(RemoteVersion.DownloadFailedException.class,
            () -> RemoteVersion.downloadWithTimeout(url, tempDir()));
        assertTrue(error.getMessage().contains("HTTP 500"), error.getMessage());
    }

    @Test
    public void testSuccessSavesFile() throws Exception {
        byte[] body = "agent-package-bytes".getBytes(StandardCharsets.UTF_8);
        String url = startServer(0, 200, body);
        File dir = tempDir();
        File file = RemoteVersion.downloadWithTimeout(url, dir);
        assertTrue(file.isFile(), "应保存下载文件");
        assertEquals(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8),
            new String(body, StandardCharsets.UTF_8));
    }

    @Test
    public void testFileNameOfStripsQuery() {
        assertEquals("agent.zip", RemoteVersion.fileNameOf("https://d2.example.com/beta/1/agent.zip?token=abc"));
        assertTrue(RemoteVersion.fileNameOf("https://d2.example.com/").endsWith(".download"));
    }
}
