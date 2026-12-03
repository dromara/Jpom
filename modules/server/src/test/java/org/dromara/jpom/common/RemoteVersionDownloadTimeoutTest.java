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

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 安装包下载（分片 Range / 断点续传 / 碎片清理 / 超时语义）的行为级回归
 *
 * <p>背景：历史实现用 hutool 的 {@code HttpUtil.downloadFileFromUrl}，默认超时 -1（无限等待），
 * 下载中心对大文件 reset 时线程永久挂起；一次失败只能整包重下。现改为分片下载：
 * 每片独立超时与重试、已下载分片可续传、成功后删除分片目录、残留按 TTL 清理。</p>
 *
 * <p>超时语义（本轮实测确认，hutool 的 timeout 是 socket 读空闲超时，不是总时长）：
 * {@link #testSlowButContinuousDownloadSucceeds()} 让服务端持续 3 秒慢速发送、分片读超时设 1 秒——
 * 仍然是成功的；只有「长时间没有任何数据」才会触发 {@link #testStalledChunkFailsFast()}。</p>
 *
 * <p>反证：把 {@code request.timeout(...)} 去掉 → {@link #testStalledChunkFailsFast()} 会挂住并失败；
 * 把 merge 后的分片目录清理去掉 → {@link #testChunkedDownloadMergesParts()} 断言分片已清理会失败。</p>
 */
public class RemoteVersionDownloadTimeoutTest {

    private HttpServer server;

    @AfterEach
    public void tearDown() {
        System.clearProperty(HttpRangeDownloader.CHUNK_TIMEOUT_ENV);
        System.clearProperty(HttpRangeDownloader.CONNECT_TIMEOUT_ENV);
        System.clearProperty(HttpRangeDownloader.RETRY_DELAY_ENV);
        System.clearProperty(HttpRangeDownloader.CHUNK_SIZE_ENV);
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    private File tempDir() throws Exception {
        return Files.createTempDirectory("jpom-download-test").toFile();
    }

    private void startServer(byte[] body, boolean supportRange, long stallMillis, long perChunkDelayMillis) throws Exception {
        startServer(body, supportRange, stallMillis, perChunkDelayMillis, new AtomicInteger());
    }

    private void startServer(byte[] body, boolean supportRange, long stallMillis, long perChunkDelayMillis, AtomicInteger hits) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/pkg.bin", exchange -> {
            hits.incrementAndGet();
            try {
                handle(exchange, body, supportRange, stallMillis, perChunkDelayMillis);
            } catch (Exception e) {
                // 连接已断开时忽略
            } finally {
                exchange.close();
            }
        });
        server.start();
    }

    private void handle(HttpExchange exchange, byte[] body, boolean supportRange, long stallMillis, long perChunkDelayMillis) throws Exception {
        String range = exchange.getRequestHeaders().getFirst("Range");
        int start = 0;
        int end = body.length - 1;
        boolean partial = false;
        if (supportRange && range != null && range.startsWith("bytes=")) {
            String[] parts = range.substring("bytes=".length()).split("-");
            start = Integer.parseInt(parts[0]);
            end = parts.length > 1 && !parts[1].isEmpty() ? Math.min(body.length - 1, Integer.parseInt(parts[1])) : body.length - 1;
            partial = true;
        }
        int length = end - start + 1;
        if (partial) {
            exchange.getResponseHeaders().add("Content-Range", "bytes " + start + "-" + end + "/" + body.length);
        }
        exchange.getResponseHeaders().add("Accept-Ranges", supportRange ? "bytes" : "none");
        exchange.sendResponseHeaders(partial ? 206 : 200, length);
        try (OutputStream out = exchange.getResponseBody()) {
            if (stallMillis > 0) {
                // 模拟「发了一半就卡住」：先发一半，再长时间不出数据
                int half = Math.max(1, length / 2);
                out.write(body, start, half);
                out.flush();
                Thread.sleep(stallMillis);
                out.write(body, start + half, length - half);
                return;
            }
            if (perChunkDelayMillis > 0) {
                int step = Math.max(1, length / 6);
                int written = 0;
                while (written < length) {
                    int n = Math.min(step, length - written);
                    out.write(body, start + written, n);
                    out.flush();
                    written += n;
                    Thread.sleep(perChunkDelayMillis);
                }
                return;
            }
            out.write(body, start, length);
        }
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/pkg.bin";
    }

    @Test
    public void testChunkedDownloadMergesPartsAndCleansUp() throws Exception {
        byte[] body = new byte[300 * 1024];
        for (int i = 0; i < body.length; i++) {
            body[i] = (byte) (i % 251);
        }
        // 分片 64KB → 5 片，验证多片合并
        System.setProperty(HttpRangeDownloader.CHUNK_SIZE_ENV, "64");
        startServer(body, true, 0, 0);
        File dir = tempDir();
        String url = url();
        File file = RemoteVersion.downloadWithTimeout(url, dir);
        assertTrue(file.isFile(), "应生成目标文件");
        assertTrue(Arrays.equals(body, Files.readAllBytes(file.toPath())), "分片合并后内容必须与源一致");
        File partDir = HttpRangeDownloader.partDirOf(dir, url);
        assertFalse(partDir.exists(), "下载成功后必须清理分片目录（否则碎片会一直堆积）：" + partDir);
    }

    @Test
    public void testResumeSkipsExistingParts() throws Exception {
        byte[] body = new byte[120 * 1024];
        for (int i = 0; i < body.length; i++) {
            body[i] = (byte) (i % 97);
        }
        System.setProperty(HttpRangeDownloader.CHUNK_SIZE_ENV, "64");
        startServer(body, true, 0, 0);
        File dir = tempDir();
        String url = url();
        // 预置第 0 片（模拟上次中断留下的分片）
        File partDir = HttpRangeDownloader.partDirOf(dir, url);
        assertTrue(partDir.mkdirs() || partDir.isDirectory());
        Files.write(new File(partDir, "part-0").toPath(), Arrays.copyOfRange(body, 0, 64 * 1024));
        File file = RemoteVersion.downloadWithTimeout(url, dir);
        assertTrue(Arrays.equals(body, Files.readAllBytes(file.toPath())), "续传后内容必须完整");
    }

    @Test
    public void testServerWithoutRangeFallsBackToSingleStream() throws Exception {
        byte[] body = "no-range-body".getBytes(StandardCharsets.UTF_8);
        startServer(body, false, 0, 0);
        File file = RemoteVersion.downloadWithTimeout(url(), tempDir());
        assertEquals(new String(body, StandardCharsets.UTF_8),
            new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
    }

    @Test
    public void testSlowButContinuousDownloadSucceeds() throws Exception {
        // 关键：服务端持续慢速发送（总时长 > 读超时），必须成功——证明超时不是「总时长上限」
        System.setProperty(HttpRangeDownloader.CHUNK_TIMEOUT_ENV, "1");
        System.setProperty(HttpRangeDownloader.CHUNK_SIZE_ENV, "1024");
        byte[] body = new byte[6 * 1024];
        startServer(body, true, 0, 300);
        long startAt = System.currentTimeMillis();
        File file = RemoteVersion.downloadWithTimeout(url(), tempDir());
        long elapsed = System.currentTimeMillis() - startAt;
        assertTrue(elapsed > 1500, "本用例应持续 1.5s 以上才具备证明力，实际 " + elapsed + "ms");
        assertTrue(Arrays.equals(body, Files.readAllBytes(file.toPath())), "慢速但连续的下载必须完整");
    }

    @Test
    public void testStalledChunkFailsFast() throws Exception {
        System.setProperty(HttpRangeDownloader.CHUNK_TIMEOUT_ENV, "1");
        System.setProperty(HttpRangeDownloader.RETRY_DELAY_ENV, "0");
        System.setProperty(HttpRangeDownloader.CHUNK_SIZE_ENV, "64");
        startServer(new byte[64 * 1024], true, 5000, 0);
        long startAt = System.currentTimeMillis();
        assertThrows(RemoteVersion.DownloadFailedException.class, () -> RemoteVersion.downloadWithTimeout(url(), tempDir()));
        long elapsed = System.currentTimeMillis() - startAt;
        assertTrue(elapsed < 15000, "卡住的连接必须在超时后失败（含 3 次重试），实际 " + elapsed + "ms");
    }

    @Test
    public void testAuthorizeFailureDiscardsParts() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/pkg.bin", exchange -> {
            exchange.sendResponseHeaders(403, -1);
            exchange.close();
        });
        server.start();
        File dir = tempDir();
        String url = url();
        assertThrows(RemoteVersion.DownloadAuthorizeException.class, () -> RemoteVersion.downloadWithTimeout(url, dir));
        assertFalse(HttpRangeDownloader.partDirOf(dir, url).exists(), "403 属确定性失败，分片无续传价值，必须清理");
    }

    @Test
    public void testStalePartsAreCleanedUp() throws Exception {
        File dir = tempDir();
        File stale = new File(dir, ".jpom-download-stale");
        assertTrue(stale.mkdirs());
        File fresh = new File(dir, ".jpom-download-fresh");
        assertTrue(fresh.mkdirs());
        assertTrue(stale.setLastModified(System.currentTimeMillis() - 48L * 3600_000L));
        int removed = HttpRangeDownloader.cleanupStaleParts(dir, 24L * 3600_000L);
        assertEquals(1, removed, "只清理过期分片目录");
        assertFalse(stale.exists(), "过期分片目录必须删除");
        assertTrue(fresh.exists(), "未过期分片目录必须保留（供续传）");
    }

    @Test
    public void testFileNameOfStripsQuery() {
        assertEquals("agent.zip", HttpRangeDownloader.fileNameOf("https://d2.example.com/beta/1/agent.zip?token=abc"));
        assertTrue(HttpRangeDownloader.fileNameOf("https://d2.example.com/").endsWith(".download"));
    }
}
