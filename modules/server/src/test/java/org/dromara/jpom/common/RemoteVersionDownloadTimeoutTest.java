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

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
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
 * 把 merge 后的分片目录清理去掉 → {@link #testChunkedDownloadMergesParts()} 断言分片已清理会失败；
 * 让 {@code probeSize} 在 HTTP 200 时也返回 Content-Length → {@link #testServerWithoutRangeMultiChunkFallsBack()}
 * 会进入分片路径并因「每片拿到完整文件」逐片重试后失败。</p>
 */
public class RemoteVersionDownloadTimeoutTest {

    private HttpServer server;
    private ServerSocket rawServer;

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
        if (rawServer != null) {
            try {
                rawServer.close();
            } catch (Exception e) {
                // 忽略
            }
            rawServer = null;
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

    /**
     * 单流回退专用服务端（裸 socket）：忽略 Range（永远 200），响应头里的 Content-Length 是完整长度，
     * {@code truncateHits} 个「非探测请求」只写一半 body 就关闭 TCP 连接。
     *
     * <p>为什么不用 {@link HttpServer}：它在「声明了 Content-Length 却只写一半」时不会立刻关闭连接，
     * 客户端会一直读到 120s 读超时——那验证的是超时，而不是本用例要证明的
     * 「读到 EOF 后长度比对判定半包失败」。裸 socket 主动 close 才会给客户端一个干净的 EOF，
     * 也才是线上「服务端/中间层断开连接」的真实形态。</p>
     *
     * @param body         完整包内容
     * @param truncateHits 前 N 个非探测请求只发一半
     * @param plainHits    非探测请求计数（用于断言重试次数）
     */
    private void startSingleStreamServer(byte[] body, int truncateHits, AtomicInteger plainHits) throws Exception {
        rawServer = new ServerSocket(0, 20, InetAddress.getLoopbackAddress());
        Thread thread = new Thread(() -> {
            while (!rawServer.isClosed()) {
                try (Socket socket = rawServer.accept()) {
                    serveSingleStream(socket, body, truncateHits, plainHits);
                } catch (IOException e) {
                    // 服务端关闭/客户端提前断开时忽略
                }
            }
        }, "single-stream-test-server");
        thread.setDaemon(true);
        thread.start();
    }

    private void serveSingleStream(Socket socket, byte[] body, int truncateHits, AtomicInteger plainHits) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        InputStream in = socket.getInputStream();
        int matched = 0;
        int current;
        while ((current = in.read()) != -1) {
            head.write(current);
            matched = (current == "\r\n\r\n".charAt(matched)) ? matched + 1 : (current == '\r' ? 1 : 0);
            if (matched == 4) {
                break;
            }
        }
        String requestHead = new String(head.toByteArray(), StandardCharsets.ISO_8859_1);
        boolean probe = requestHead.toLowerCase().contains("\r\nrange:");
        int hit = probe ? 0 : plainHits.incrementAndGet();
        boolean truncate = hit > 0 && hit <= truncateHits;
        OutputStream out = socket.getOutputStream();
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: " + body.length
            + "\r\nAccept-Ranges: none\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
        if (!probe) {
            // 探测只读响应头，body 不必发
            out.write(body, 0, truncate ? body.length / 2 : body.length);
        }
        out.flush();
        // 关闭 socket（FIN）：半包场景下客户端在 153600 字节处读到 EOF，而不是等到读超时
    }

    private String url() {
        int port = server != null ? server.getAddress().getPort() : rawServer.getLocalPort();
        return "http://127.0.0.1:" + port + "/pkg.bin";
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
    public void testServerWithoutRangeMultiChunkFallsBack() throws Exception {
        // 服务端忽略 Range、每次都对 Range 请求返回 200 + 完整 body（大文件才会暴露问题）：
        // 若按 200 的 Content-Length 当总长度去切分片，每片都会拿到整个文件、长度校验必然失败，重试 3 次后整包报错。
        // 正确行为：探测到非 206 即退化为单流下载，一次拿全量。
        byte[] body = new byte[300 * 1024];
        for (int i = 0; i < body.length; i++) {
            body[i] = (byte) (i % 199);
        }
        System.setProperty(HttpRangeDownloader.CHUNK_SIZE_ENV, "64");
        System.setProperty(HttpRangeDownloader.RETRY_DELAY_ENV, "0");
        AtomicInteger hits = new AtomicInteger();
        startServer(body, false, 0, 0, hits);
        File dir = tempDir();
        String url = url();
        File file = RemoteVersion.downloadWithTimeout(url, dir);
        assertTrue(file.isFile(), "不支持 Range 的下载源必须仍能下载成功");
        assertTrue(Arrays.equals(body, Files.readAllBytes(file.toPath())),
            "单流回退后内容必须与源一致（300KB > 单个 64KB 分片）");
        assertTrue(hits.get() <= 2, "探测一次 + 单流下载一次即可，不应出现逐片重试：实际请求 " + hits.get() + " 次");
        assertFalse(HttpRangeDownloader.partDirOf(dir, url).exists(), "单流回退不产生分片目录：" + HttpRangeDownloader.partDirOf(dir, url));
    }

    @Test
    public void testSingleStreamTruncatedFails() throws Exception {
        // P1 回归：服务端在 Content-Length 里声明 307200 字节、只发 153600 就断开（不支持 Range → 走单流回退）。
        // 修复前：读流读到 -1 就当作「读完了」，153600 字节的半包被 move 成目标文件，downloadWithTimeout 正常返回，
        //        损坏包被当成下载成功（后续解压/校验才失败）。
        // 修复后：声明长度与实收字节比对不等即失败；单流整体重试一次（总尝试 2 次）；失败后不留下目标文件与 .tmp。
        System.setProperty(HttpRangeDownloader.RETRY_DELAY_ENV, "0");
        byte[] body = new byte[300 * 1024];
        for (int i = 0; i < body.length; i++) {
            body[i] = (byte) (i % 211);
        }
        AtomicInteger plainHits = new AtomicInteger();
        // truncateHits = 2：两次尝试都只发一半
        startSingleStreamServer(body, 2, plainHits);
        File dir = tempDir();
        String url = url();
        RemoteVersion.DownloadFailedException error = assertThrows(RemoteVersion.DownloadFailedException.class,
            () -> RemoteVersion.downloadWithTimeout(url, dir), "半包必须判失败，不能当作下载成功");
        assertEquals(2, plainHits.get(), "单流失败后必须且只能整体重试一次（总尝试 2 次）");
        assertFalse(new File(dir, "pkg.bin").exists(), "半包不得落盘为目标文件：" + error.getMessage());
        File[] tmpLeftovers = dir.listFiles((d, name) -> name.endsWith(".tmp"));
        assertTrue(tmpLeftovers == null || tmpLeftovers.length == 0,
            "失败后不得残留 .tmp：" + (tmpLeftovers == null ? "none" : Arrays.toString(tmpLeftovers)));
        assertEquals(0L, HttpRangeDownloader.listParts(HttpRangeDownloader.partDirOf(dir, url)).size(),
            "单流回退不产生分片");
        assertFalse(error.getMessage().contains(dir.getAbsolutePath()), "异常信息不得回显本机绝对路径：" + error.getMessage());
    }

    @Test
    public void testSingleStreamRetryOnce() throws Exception {
        // 首次断流、第二次完整：单流回退必须能靠「重试一次」成功（不需要用户重跑整包下载）
        System.setProperty(HttpRangeDownloader.RETRY_DELAY_ENV, "0");
        byte[] body = new byte[300 * 1024];
        for (int i = 0; i < body.length; i++) {
            body[i] = (byte) (i % 173);
        }
        AtomicInteger plainHits = new AtomicInteger();
        startSingleStreamServer(body, 1, plainHits);
        File file = RemoteVersion.downloadWithTimeout(url(), tempDir());
        assertEquals(2, plainHits.get(), "首次断流后应重试一次并成功");
        assertTrue(file.isFile(), "重试成功后必须生成目标文件");
        assertTrue(Arrays.equals(body, Files.readAllBytes(file.toPath())), "重试成功后内容必须与源一致");
    }

    @Test
    public void testChunkWriteFailureMessageHidesLocalPath() throws Exception {
        // P1 回归（异常泄漏绝对路径）：让分片目录的位置被普通文件占用，写 part-0.tmp 必然 IOException，
        // 且该异常的 message 一定是「<绝对路径>: Not a directory / No such file」。
        // 修复前该 message 被直接拼进用户可见异常（形如 /tmp/.../part-4.tmp ...）。
        System.setProperty(HttpRangeDownloader.RETRY_DELAY_ENV, "0");
        System.setProperty(HttpRangeDownloader.CHUNK_SIZE_ENV, "64");
        byte[] body = new byte[200 * 1024];
        startServer(body, true, 0, 0);
        File dir = tempDir();
        String url = url();
        File partDir = HttpRangeDownloader.partDirOf(dir, url);
        assertTrue(partDir.getParentFile().mkdirs() || partDir.getParentFile().isDirectory());
        Files.write(partDir.toPath(), new byte[]{1});
        RemoteVersion.DownloadFailedException error = assertThrows(RemoteVersion.DownloadFailedException.class,
            () -> RemoteVersion.downloadWithTimeout(url, dir), "分片不可写必须失败");
        String message = error.getMessage();
        assertFalse(message.contains(dir.getAbsolutePath()), "异常信息不得回显本机绝对路径：" + message);
        assertFalse(message.contains("part-0"), "异常信息不得回显分片文件路径：" + message);
        assertFalse(message.contains(".jpom-download-"), "异常信息不得回显分片目录名：" + message);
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
        // 路径穿越与空名统一回退固定文件名（文件名直接来自远端地址，不能当路径用）
        assertEquals("jpom-package.download", HttpRangeDownloader.fileNameOf("https://d2.example.com/beta/.."));
        assertEquals("jpom-package.download", HttpRangeDownloader.fileNameOf("https://d2.example.com/beta/."));
        assertEquals("jpom-package.download", HttpRangeDownloader.fileNameOf("https://d2.example.com/beta/ "));
        assertEquals("jpom-package.download", HttpRangeDownloader.fileNameOf(""));
    }
}
