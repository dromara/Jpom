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

import cn.hutool.core.convert.Convert;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.io.IORuntimeException;
import cn.hutool.core.thread.ThreadUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpException;
import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.system.SystemUtil;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 安装包分片下载（升级包 / Go 升级容器）
 *
 * <p>为什么不用一次性流式下载：发布包有几十 MB，走下载中心（Cloudflare）时经常出现
 * 连接被 reset、长时间无进展。一次性下载一旦中断只能整包重来，且无法给出进度与原因。</p>
 *
 * <p>策略：</p>
 * <ul>
 *     <li>先请求首个分片判断服务端是否支持 Range（206）；支持则按 {@code chunk} 分片下载，每片独立超时与重试；</li>
 *     <li>分片落在 {@code <saveDir>/.jpom-download-<url hash>/part-<n>}，已存在的分片按大小续传（断点续传）；</li>
 *     <li>全部分片完成后按序合并为目标文件并删除分片目录；</li>
 *     <li>失败时保留分片以便下次续传，但由 {@link #cleanupStaleParts(File, long)} 清理超过 TTL 的残留（默认 24 小时），
 *     成功、403/404 等确定性失败立即清理；不会让碎片长期堆积。</li>
 * </ul>
 *
 * <p>超时语义：连接超时（默认 15s）与「分片读取空闲超时」（默认 120s）分开；空闲超时只在某次读取长时间
 * 没有数据时触发，慢而连续的下载不受总时长限制（有单测证明）。</p>
 */
@Slf4j
public final class HttpRangeDownloader {

    public static final String CHUNK_SIZE_ENV = "jpom.download.chunk-size-kb";
    public static final String CHUNK_TIMEOUT_ENV = "jpom.download.chunk-timeout-seconds";
    public static final String CONNECT_TIMEOUT_ENV = "jpom.download.connect-timeout-seconds";
    public static final String RETRY_DELAY_ENV = "jpom.download.retry-delay-seconds";
    public static final String PART_TTL_ENV = "jpom.download.part-ttl-hours";

    private static final int DEFAULT_CHUNK_SIZE_KB = 4096;
    private static final int DEFAULT_CHUNK_TIMEOUT_SECONDS = 120;
    private static final int DEFAULT_CONNECT_TIMEOUT_SECONDS = 15;
    private static final int DEFAULT_RETRY_DELAY_SECONDS = 2;
    private static final int DEFAULT_PART_TTL_HOURS = 24;
    private static final int CHUNK_MAX_ATTEMPTS = 3;
    /**
     * 单流回退的总尝试次数：首次失败后整体重试一次（半包/连接中断这类瞬时故障，重试一次即可恢复）
     */
    private static final int SINGLE_STREAM_MAX_ATTEMPTS = 2;

    private HttpRangeDownloader() {
    }

    /**
     * 下载到指定目录（文件名取 URL 末段）
     *
     * @param remoteUrl 下载地址（可能带授权 token，日志/异常会脱敏）
     * @param saveDir   保存目录
     * @return 保存的文件
     */
    public static File download(String remoteUrl, File saveDir) {
        cleanupStaleParts(saveDir, partTtlMillis());
        String fileName = fileNameOf(remoteUrl);
        File target = FileUtil.file(saveDir, fileName);
        // 文件名来自远端 URL：落盘前确认最终路径仍在保存目录内（文件名过滤之外的兜底）
        assertWithinSaveDir(saveDir, target);
        long startAt = System.currentTimeMillis();
        long totalSize = probeSize(remoteUrl);
        if (totalSize <= 0) {
            // 服务端不给长度（或不允许 HEAD）：退化为单流下载
            log.info("range download unsupported (unknown length), fallback to single stream: {}", mask(remoteUrl));
            return downloadSingleStream(remoteUrl, target, startAt);
        }
        int chunkSize = timeoutSeconds(CHUNK_SIZE_ENV, DEFAULT_CHUNK_SIZE_KB, 64, 65536) * 1024;
        File partDir = partDir(saveDir, remoteUrl);
        int chunks = (int) ((totalSize + chunkSize - 1) / chunkSize);
        log.info("range download start: {} -> {} size={} chunks={} chunkSize={}",
            mask(remoteUrl), target.getName(), totalSize, chunks, chunkSize);
        List<File> parts = new ArrayList<>(chunks);
        try {
            for (int index = 0; index < chunks; index++) {
                long from = (long) index * chunkSize;
                long to = Math.min(totalSize - 1, from + chunkSize - 1);
                File part = new File(partDir, "part-" + index);
                long expect = to - from + 1;
                if (part.isFile() && part.length() == expect) {
                    parts.add(part);
                    continue;
                }
                downloadChunk(remoteUrl, part, from, to, expect, index, chunks);
                parts.add(part);
            }
            merge(parts, target);
            log.info("range download done: {} bytes={} elapsed={}s", target.getName(), target.length(), elapsedSeconds(startAt));
            return target;
        } catch (DownloadException e) {
            // 确定性失败（403/404）：分片留着没有意义，直接清理
            if (e.isDiscardParts()) {
                FileUtil.del(partDir);
            }
            throw e;
        } catch (RuntimeException e) {
            // 传输类失败：保留分片供下次续传（由 TTL 清理兜底）
            log.warn("range download interrupted, parts kept for resume: {} dir={}", mask(remoteUrl), partDir);
            throw e;
        } finally {
            // 成功路径由 merge 后清理；这里兜底清理「目标已存在且分片目录残留」的情况
            if (target.isFile() && target.length() == totalSize && partDir.isDirectory()) {
                FileUtil.del(partDir);
            }
        }
    }

    /**
     * 清理超过 TTL 的残留分片目录（下载入口自动调用，也可单独用作定时清理）
     *
     * @param saveDir 保存目录
     * @param ttlMillis 存活时长（毫秒）
     * @return 清理的目录数
     */
    public static int cleanupStaleParts(File saveDir, long ttlMillis) {
        if (saveDir == null || !saveDir.isDirectory() || ttlMillis <= 0) {
            return 0;
        }
        File[] dirs = saveDir.listFiles((dir, name) -> name.startsWith(PART_DIR_PREFIX));
        if (dirs == null || dirs.length == 0) {
            return 0;
        }
        long deadline = System.currentTimeMillis() - ttlMillis;
        int removed = 0;
        for (File dir : dirs) {
            long modified = dir.lastModified();
            if (modified > 0 && modified < deadline) {
                FileUtil.del(dir);
                removed++;
                log.info("cleanup stale download parts: {} (lastModified={})", dir.getName(), modified);
            }
        }
        return removed;
    }

    private static final String PART_DIR_PREFIX = ".jpom-download-";

    private static File partDir(File saveDir, String remoteUrl) {
        File dir = FileUtil.file(saveDir, PART_DIR_PREFIX + hash(remoteUrl));
        FileUtil.mkdir(dir);
        return dir;
    }

    private static String hash(String remoteUrl) {
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] bytes = digest.digest(StrUtil.nullToEmpty(remoteUrl).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(StrUtil.nullToEmpty(remoteUrl).hashCode());
        }
    }

    private static long probeSize(String remoteUrl) {
        HttpRequest request = HttpUtil_Request(remoteUrl);
        try (HttpResponse response = request.header("Range", "bytes=0-0").execute()) {
            int status = response.getStatus();
            if (status == 403) {
                throw new DownloadException(mask(remoteUrl) + " " + I18nMessageUtil.get("i18n.error_message.44ce"), true, true);
            }
            if (status == 404) {
                throw new DownloadException(I18nMessageUtil.get("i18n.download_failed.65e2") + ": HTTP 404 " + mask(remoteUrl), true);
            }
            if (status == 206) {
                String range = response.header("Content-Range");
                // Content-Range: bytes 0-0/12345
                String total = StrUtil.subAfter(range, '/', true);
                return Convert.toLong(total, 0L);
            }
            // 非 206（典型：服务端忽略 Range 直接返回 200 全量）说明不支持分片下载。
            // 此时 Content-Length 是「整个文件」的长度，绝不等于任一单片应得的字节数：
            // 若按它算分片数，每一片都会拿到完整文件、长度校验必然不等 expect，重试 3 次后整包失败。
            // 因此只在 206 时返回总长度，其余一律交给单流下载。
            log.info("probe download size: server ignores Range (HTTP {}), fallback to single stream: {}", status, mask(remoteUrl));
            return 0L;
        } catch (HttpException | IORuntimeException e) {
            log.debug("probe download size failed, fallback to single stream: {} ({})", mask(remoteUrl), briefReason(e));
            return 0L;
        }
    }

    private static HttpRequest HttpUtil_Request(String remoteUrl) {
        HttpRequest request = HttpRequest.get(remoteUrl).setFollowRedirects(true);
        // 注意：hutool 的 timeout(int) 会同时覆盖连接超时与读取超时，所以必须先 timeout 再 setConnectionTimeout
        request.timeout((int) chunkTimeoutMillis());
        request.setConnectionTimeout((int) connectTimeoutMillis());
        return request;
    }

    private static void downloadChunk(String remoteUrl, File part, long from, long to, long expect, int index, int chunks) {
        DownloadException last = null;
        for (int attempt = 1; attempt <= CHUNK_MAX_ATTEMPTS; attempt++) {
            File tmp = new File(part.getParentFile(), part.getName() + ".tmp");
            HttpRequest request = HttpUtil_Request(remoteUrl).header("Range", "bytes=" + from + "-" + to);
            try (HttpResponse response = request.execute()) {
                int status = response.getStatus();
                if (status == 403) {
                    throw new DownloadException(mask(remoteUrl) + " " + I18nMessageUtil.get("i18n.error_message.44ce"), true, true);
                }
                if (status == 404) {
                    throw new DownloadException(I18nMessageUtil.get("i18n.download_failed.65e2") + ": HTTP 404 " + mask(remoteUrl), true);
                }
                if (status != 206 && status != 200) {
                    throw new DownloadException(I18nMessageUtil.get("i18n.download_failed.65e2")
                        + ": HTTP " + status + " " + mask(remoteUrl), false);
                }
                try (InputStream in = response.bodyStream(); OutputStream out = Files.newOutputStream(tmp.toPath())) {
                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                    }
                }
                if (tmp.length() != expect) {
                    throw new DownloadException(I18nMessageUtil.get("i18n.download_failed.65e2")
                        + ": chunk " + index + " size " + tmp.length() + " != " + expect + " " + mask(remoteUrl), false);
                }
                FileUtil.move(tmp, part, true);
                log.debug("chunk {}/{} done: bytes={}", index + 1, chunks, expect);
                return;
            } catch (DownloadException e) {
                last = e;
                FileUtil.del(tmp);
                if (e.isDiscardParts() || attempt >= CHUNK_MAX_ATTEMPTS) {
                    throw e;
                }
                int delay = timeoutSeconds(RETRY_DELAY_ENV, DEFAULT_RETRY_DELAY_SECONDS, 0, 60);
                log.warn("chunk {}/{} attempt {}/{} failed, retry in {}s: {}", index + 1, chunks, attempt,
                    CHUNK_MAX_ATTEMPTS, delay, e.getMessage());
                ThreadUtil.sleep(delay * 1000L);
            } catch (IOException | HttpException | IORuntimeException e) {
                FileUtil.del(tmp);
                // 用户可见消息只保留异常类别与短原因：e.getMessage() 里带本机绝对路径
                //（如 /tmp/.../part-4.tmp），回显出去既无助于排查也泄露目录结构
                last = new DownloadException(I18nMessageUtil.get("i18n.download_failed.65e2") + ": "
                    + briefReason(e) + " [chunk " + index + ", " + mask(remoteUrl) + "]", false);
                if (attempt >= CHUNK_MAX_ATTEMPTS) {
                    throw last;
                }
                int delay = timeoutSeconds(RETRY_DELAY_ENV, DEFAULT_RETRY_DELAY_SECONDS, 0, 60);
                log.warn("chunk {}/{} attempt {}/{} io error, retry in {}s: {}", index + 1, chunks, attempt,
                    CHUNK_MAX_ATTEMPTS, delay, briefReason(e));
                log.debug("chunk {} io error detail, remote={}", index, mask(remoteUrl), e);
                ThreadUtil.sleep(delay * 1000L);
            }
        }
        throw last == null ? new DownloadException(I18nMessageUtil.get("i18n.download_failed.65e2") + ": " + mask(remoteUrl), false) : last;
    }

    private static void merge(List<File> parts, File target) {
        File tmp = new File(target.getParentFile(), target.getName() + ".merge");
        try (OutputStream out = Files.newOutputStream(tmp.toPath())) {
            for (File part : parts) {
                Files.copy(part.toPath(), out);
            }
        } catch (IOException e) {
            FileUtil.del(tmp);
            // 同上：合并失败只给异常类别，绝对路径进 debug 日志
            log.debug("merge download parts failed: {}", target.getName(), e);
            throw new DownloadException(I18nMessageUtil.get("i18n.download_failed.65e2") + ": merge " + briefReason(e), false);
        }
        FileUtil.move(tmp, target, true);
        FileUtil.del(parts.isEmpty() ? null : parts.get(0).getParentFile());
    }

    /**
     * 单流回退下载（服务端不支持 Range 时走这里）
     *
     * <p>回退路径同样必须校验完整性：服务端通过 {@code Content-Length} 声明了长度、却只发送一半就断开时，
     * 读流会「正常」读到结尾（-1），若只以「读完了」为成功条件，就会把半包文件当成升级包落盘
     * （实测：声明 307200 字节、实际 153600 字节，被当作下载成功）。因此这里比对「声明的长度」与
     * 「实际写入的字节」，不一致即失败；并且失败后整体重试一次（总尝试 {@value #SINGLE_STREAM_MAX_ATTEMPTS} 次）。</p>
     *
     * <p>失败时删除 {@code .tmp} 与目标文件：半截包留在磁盘上比没有文件更危险，调用方只看到异常。</p>
     *
     * @param remoteUrl 下载地址（日志/异常均脱敏）
     * @param target    目标文件
     * @param startAt   开始时间（统计耗时）
     * @return 目标文件
     */
    private static File downloadSingleStream(String remoteUrl, File target, long startAt) {
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        DownloadException last = null;
        for (int attempt = 1; attempt <= SINGLE_STREAM_MAX_ATTEMPTS; attempt++) {
            try {
                long total = downloadSingleStreamOnce(remoteUrl, tmp);
                FileUtil.move(tmp, target, true);
                log.info("single stream download done: {} bytes={} elapsed={}s", target.getName(), total, elapsedSeconds(startAt));
                return target;
            } catch (DownloadException e) {
                last = e;
                discardSingleStreamArtifacts(tmp, target);
                // 403/404 等确定性失败重试无意义；其余失败允许整体重试一次
                if (e.isDiscardParts() || e.isAuthorize() || attempt >= SINGLE_STREAM_MAX_ATTEMPTS) {
                    throw e;
                }
                int delay = timeoutSeconds(RETRY_DELAY_ENV, DEFAULT_RETRY_DELAY_SECONDS, 0, 60);
                log.warn("single stream download attempt {}/{} failed, retry in {}s: {}", attempt,
                    SINGLE_STREAM_MAX_ATTEMPTS, delay, e.getMessage());
                ThreadUtil.sleep(delay * 1000L);
            }
        }
        throw last == null ? new DownloadException(I18nMessageUtil.get("i18n.download_failed.65e2") + ": " + mask(remoteUrl), false) : last;
    }

    /**
     * 单流下载的一次尝试：写入 {@code tmp}，返回实际写入字节数
     *
     * @param remoteUrl 下载地址
     * @param tmp       临时文件
     * @return 实际写入字节数
     */
    private static long downloadSingleStreamOnce(String remoteUrl, File tmp) {
        long total = 0;
        // 明确要求不压缩：否则 Content-Length 是压缩后的长度，与实际写出的解码字节不可比
        HttpRequest request = HttpUtil_Request(remoteUrl).header("Accept-Encoding", "identity");
        try (HttpResponse response = request.execute()) {
            int status = response.getStatus();
            if (status == 403) {
                throw new DownloadException(mask(remoteUrl) + " " + I18nMessageUtil.get("i18n.error_message.44ce"), true, true);
            }
            if (status < 200 || status >= 300) {
                throw new DownloadException(I18nMessageUtil.get("i18n.download_failed.65e2")
                    + ": HTTP " + status + " " + mask(remoteUrl), true);
            }
            // 服务端声明的长度（chunked 传输时为 -1/0，此时无法校验，只能按读到的字节为准）
            long declared = Convert.toLong(StrUtil.trim(response.header("Content-Length")), -1L);
            try (InputStream in = response.bodyStream(); OutputStream out = Files.newOutputStream(tmp.toPath())) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                    total += read;
                }
            }
            if (declared > 0 && total != declared) {
                // 半包：服务端声明了长度却提前断开，绝不能当成功
                throw new DownloadException(I18nMessageUtil.get("i18n.download_failed.65e2")
                    + ": incomplete body received=" + total + " expected=" + declared + " [" + mask(remoteUrl) + "]", false);
            }
            return total;
        } catch (IOException | HttpException | IORuntimeException e) {
            log.debug("single stream download io error: {} {}", mask(remoteUrl), e);
            throw new DownloadException(I18nMessageUtil.get("i18n.download_failed.65e2") + ": "
                + briefReason(e) + " [" + mask(remoteUrl) + "]", false);
        }
    }

    /**
     * 删除单流下载的中间产物：{@code .tmp} 与目标文件
     *
     * <p>目标文件只有单流成功时才会由 {@code .tmp} 移动生成，失败时若已存在，必定是历史残留的半截包，
     * 留着会被后续流程当成「已下载的升级包」，因此一并删除。</p>
     *
     * @param tmp    临时文件
     * @param target 目标文件
     */
    private static void discardSingleStreamArtifacts(File tmp, File target) {
        FileUtil.del(tmp);
        if (target.isFile()) {
            FileUtil.del(target);
        }
    }

    /**
     * 从下载地址推断保存文件名（去掉查询串）
     *
     * @param remoteUrl 下载地址
     * @return 文件名
     */
    public static String fileNameOf(String remoteUrl) {
        String path = StrUtil.subBefore(StrUtil.nullToEmpty(remoteUrl), '?', false);
        String name = StrUtil.subAfter(path, '/', true);
        // 文件名直接来自远端地址，必须拒绝路径穿越与非法名："." / ".." 交给 FileUtil.file 会拼出上一级目录
        if (StrUtil.isBlank(name) || StrUtil.equalsAny(name, ".", "..") || StrUtil.containsAny(name, "/", "\\")) {
            return "jpom-package.download";
        }
        return name;
    }

    /**
     * 断言最终目标文件仍在保存目录内
     *
     * @param saveDir 保存目录
     * @param target  目标文件
     */
    private static void assertWithinSaveDir(File saveDir, File target) {
        Path base = FileUtil.file(saveDir).toPath().toAbsolutePath().normalize();
        Path dest = target.toPath().toAbsolutePath().normalize();
        if (dest.equals(base) || !dest.startsWith(base)) {
            throw new DownloadException(I18nMessageUtil.get("i18n.download_failed.65e2")
                + ": invalid package file name", true);
        }
    }

    /**
     * 用户可见的简短失败原因：只给异常类别，绝不带本机/服务端绝对路径
     *
     * <p>历史问题：把 {@code e.getMessage()} 直接拼进用户可见异常，{@code FileSystemException} 的
     * message 形如 {@code /tmp/xxx/.jpom-download-yyy/part-4.tmp: No such file or directory}，
     * 等于把本机目录结构回显到界面。这里取最内层 cause 的类型名，并对常见磁盘/权限错误归一成固定词。</p>
     *
     * @param error 异常
     * @return 短原因（英文单词，无路径）
     */
    private static String briefReason(Throwable error) {
        Throwable root = error;
        int guard = 0;
        while (root != null && root.getCause() != null && root.getCause() != root && guard++ < 8) {
            root = root.getCause();
        }
        if (root == null) {
            return "IOError";
        }
        if (root instanceof FileSystemException) {
            String reason = StrUtil.nullToEmpty(((FileSystemException) root).getReason()).toLowerCase();
            if (reason.contains("space")) {
                return "NoSpaceLeft";
            }
            if (reason.contains("permission")) {
                return "AccessDenied";
            }
            if (reason.contains("read-only")) {
                return "ReadOnlyFileSystem";
            }
            if (reason.contains("no such file") || reason.contains("not a directory")) {
                return "PathUnavailable";
            }
        }
        String simpleName = root.getClass().getSimpleName();
        return StrUtil.blankToDefault(simpleName, "IOError");
    }

    private static String mask(String message) {
        return RemoteVersion.sanitizeDownloadMessage(message);
    }

    private static long elapsedSeconds(long startAt) {
        return Math.max(0L, (System.currentTimeMillis() - startAt) / 1000L);
    }

    private static long connectTimeoutMillis() {
        return timeoutSeconds(CONNECT_TIMEOUT_ENV, DEFAULT_CONNECT_TIMEOUT_SECONDS, 1, 120) * 1000L;
    }

    private static long chunkTimeoutMillis() {
        return timeoutSeconds(CHUNK_TIMEOUT_ENV, DEFAULT_CHUNK_TIMEOUT_SECONDS, 1, 3600) * 1000L;
    }

    private static long partTtlMillis() {
        return timeoutSeconds(PART_TTL_ENV, DEFAULT_PART_TTL_HOURS, 1, 24 * 30) * 3600_000L;
    }

    private static int timeoutSeconds(String key, int defaultValue, int min, int max) {
        String value = SystemUtil.get(key, "");
        if (StrUtil.isBlank(value)) {
            return defaultValue;
        }
        int parsed = Convert.toInt(StrUtil.trim(value), defaultValue);
        if (parsed < min || parsed > max) {
            log.warn("invalid download config {}={}, allow {}~{} seconds, use default {}", key, value, min, max, defaultValue);
            return defaultValue;
        }
        return parsed;
    }

    /**
     * 分片下载失败：discardParts=true 表示确定性失败（403/404 等），分片无续传价值
     */
    public static class DownloadException extends IllegalStateException {
        private final boolean discardParts;
        private final boolean authorize;

        public DownloadException(String message, boolean discardParts) {
            this(message, discardParts, false);
        }

        public DownloadException(String message, boolean discardParts, boolean authorize) {
            super(message);
            this.discardParts = discardParts;
            this.authorize = authorize;
        }

        public boolean isDiscardParts() {
            return discardParts;
        }

        /**
         * 是否为授权失败（403）：调用方不得再回退到备用下载地址
         *
         * @return true 授权失败
         */
        public boolean isAuthorize() {
            return authorize;
        }
    }

    /**
     * 仅供测试：列出某次下载的残留分片目录
     *
     * @param saveDir   保存目录
     * @param remoteUrl 下载地址
     * @return 分片目录（可能不存在）
     */
    public static File partDirOf(File saveDir, String remoteUrl) {
        return FileUtil.file(saveDir, PART_DIR_PREFIX + hash(remoteUrl));
    }

    /**
     * 仅供测试：分片列表
     *
     * @param partDir 分片目录
     * @return 文件列表
     */
    public static List<File> listParts(File partDir) {
        File[] files = partDir.listFiles();
        if (files == null) {
            return new ArrayList<>();
        }
        Arrays.sort(files);
        return new ArrayList<>(Arrays.asList(files));
    }
}
