/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED,
 * INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.engine;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 运行日志按窗口读取
 * <p>
 * 前端每 2 秒按「下一行」翻页拉日志。旧实现每次 {@code readLines} 整个文件：长日志（几十 MB）下
 * 每次轮询都整文件读+整文件进内存，既慢又吃堆。这里只读到窗口末尾为止（多读一行判断是否还有更多），
 * 内存只保留一页。
 * </p>
 * <p>
 * {@code totalLines} 保留字段但不再统计（返回 -1）：统计总行数必须整文件扫描，与优化目标冲突，
 * 且前端只用 {@code dataLines} 与 {@code hasMore} 两个字段。
 * </p>
 * <p>
 * {@link #readRange} 按「字节区间」读取，供分阶段日志使用：阶段在日志文件里就是一段字节区间，
 * {@code seek} 直达起点后只读新增字节，不再从文件头逐行丢弃（行号定位在长日志下是 O(总行数)）。
 * 只返回以 {@code 0x0A} 结尾的完整行，末尾半行留到下次读取，因此续读不会重复也不会丢行。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public final class PipelineLogReader {

    /**
     * 区间读取的块大小（8KB：一次 syscall 覆盖数十行普通日志，内存占用恒定）
     */
    private static final int CHUNK_SIZE = 8192;

    private PipelineLogReader() {
    }

    /**
     * 读取结果
     */
    public static final class Window {
        private final List<String> lines;
        private final boolean hasMore;
        private final int totalLines;

        Window(List<String> lines, boolean hasMore, int totalLines) {
            this.lines = lines;
            this.hasMore = hasMore;
            this.totalLines = totalLines;
        }

        public List<String> getLines() {
            return lines;
        }

        public boolean isHasMore() {
            return hasMore;
        }

        /**
         * @return 总行数；-1 表示本实现不统计
         */
        public int getTotalLines() {
            return totalLines;
        }
    }

    /**
     * 区间读取结果
     * <p>
     * {@code nextByte} 与 {@code byteEnd} 都是文件内的绝对字节位置：前端把 {@code nextByte} 原样回传作为
     * 下一次的起点；{@code byteEnd} 是本次请求的区间终点（已按实际文件长度夹紧），用于判断「该阶段是否读完」。
     * </p>
     */
    public static final class RangeWindow {
        private final List<String> lines;
        private final long nextByte;
        private final boolean hasMore;
        private final long byteEnd;

        RangeWindow(List<String> lines, long nextByte, boolean hasMore, long byteEnd) {
            this.lines = lines;
            this.nextByte = nextByte;
            this.hasMore = hasMore;
            this.byteEnd = byteEnd;
        }

        public List<String> getLines() {
            return lines;
        }

        /**
         * @return 下次起点（最后一条完整行之后）；没有读到完整行时等于起点
         */
        public long getNextByte() {
            return nextByte;
        }

        /**
         * @return 是否还有未读内容（含末尾尚未写完的半行）
         */
        public boolean isHasMore() {
            return hasMore;
        }

        /**
         * @return 本次读取的区间终点（按实际文件长度夹紧后的值）
         */
        public long getByteEnd() {
            return byteEnd;
        }
    }

    /**
     * 从 {@code startLine}（1 开始）读取至多 {@code pageSize} 行
     *
     * @param file      日志文件
     * @param startLine 起始行号（&lt;1 按 1 处理）
     * @param pageSize  每页行数（&lt;1 按 1 处理）
     * @return 窗口；文件不存在返回空窗口
     * @throws IOException 读取失败
     */
    public static Window read(File file, int startLine, int pageSize) throws IOException {
        int start = Math.max(startLine, 1);
        int size = Math.max(pageSize, 1);
        if (file == null || !file.isFile()) {
            return new Window(Collections.<String>emptyList(), false, -1);
        }
        List<String> lines = new ArrayList<>(size);
        boolean hasMore = false;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            // 跳到起始行：只丢弃不缓存
            for (int skipped = 0; skipped < start - 1; skipped++) {
                if (reader.readLine() == null) {
                    return new Window(lines, false, -1);
                }
            }
            String line;
            while ((line = reader.readLine()) != null) {
                if (lines.size() < size) {
                    lines.add(line);
                } else {
                    hasMore = true;
                    break;
                }
            }
        }
        return new Window(lines, hasMore, -1);
    }

    /**
     * 读取 {@code [byteStart, byteEnd)} 内的至多 {@code pageSize} 行完整行
     * <p>
     * 语义约定：
     * </p>
     * <ul>
     *   <li>{@code byteStart < 0} 按 0 处理；{@code byteEnd <= byteStart} 返回空窗口（不读文件）；</li>
     *   <li>文件不存在或区间已越过文件末尾：返回空窗口，不抛异常（日志可能刚被清理/截断）；</li>
     *   <li>{@code byteEnd} 超过实际文件长度时按文件长度处理；</li>
     *   <li>只返回以 {@code \n} 结尾的完整行，末尾半行不返回、不计入 {@code nextByte}，留到下次读取；</li>
     *   <li>按单字节 {@code 0x0A} 切分：UTF-8 的多字节序列不含 0x0A，因此中文/emoji 不会被截断。</li>
     * </ul>
     *
     * @param file      日志文件
     * @param byteStart 起始字节（含）
     * @param byteEnd   结束字节（不含）
     * @param pageSize  最多返回的行数（&lt;1 按 1 处理）
     * @return 区间窗口
     * @throws IOException 读取失败
     */
    public static RangeWindow readRange(File file, long byteStart, long byteEnd, int pageSize) throws IOException {
        long from = Math.max(byteStart, 0L);
        if (file == null || !file.isFile() || byteEnd <= byteStart) {
            return new RangeWindow(Collections.<String>emptyList(), from, false, from);
        }
        long fileSize = file.length();
        long begin = Math.min(from, fileSize);
        long end = Math.min(byteEnd, fileSize);
        if (end <= begin) {
            return new RangeWindow(Collections.<String>emptyList(), begin, false, begin);
        }
        int size = Math.max(pageSize, 1);
        List<String> lines = new ArrayList<>(Math.min(size, 256));
        // 最后一条完整行之后的绝对位置：既是 nextByte，也用于判断是否还有未读内容
        long lastComplete = begin;
        ByteArrayOutputStream pending = new ByteArrayOutputStream(256);
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            raf.seek(begin);
            byte[] chunk = new byte[CHUNK_SIZE];
            long readTo = begin;
            read:
            while (readTo < end) {
                int limit = (int) Math.min(chunk.length, end - readTo);
                int read = raf.read(chunk, 0, limit);
                if (read <= 0) {
                    break;
                }
                int lineBegin = 0;
                for (int i = 0; i < read; i++) {
                    if (chunk[i] != '\n') {
                        continue;
                    }
                    pending.write(chunk, lineBegin, i - lineBegin);
                    lines.add(line(pending));
                    lastComplete = readTo + i + 1;
                    lineBegin = i + 1;
                    if (lines.size() >= size) {
                        break read;
                    }
                }
                if (lineBegin < read) {
                    // 本块末尾是半行：暂存到 pending，与下一块拼接后再判断
                    pending.write(chunk, lineBegin, read - lineBegin);
                }
                readTo += read;
            }
        }
        return new RangeWindow(lines, lastComplete, lastComplete < end, end);
    }

    /**
     * 取出 pending 里的一行并清空缓冲
     *
     * @param pending 行缓冲
     * @return 行文本（去掉行尾 {@code \r}，与 {@link BufferedReader#readLine} 行为一致）
     */
    private static String line(ByteArrayOutputStream pending) {
        String text = new String(pending.toByteArray(), StandardCharsets.UTF_8);
        pending.reset();
        int length = text.length();
        if (length > 0 && text.charAt(length - 1) == '\r') {
            return text.substring(0, length - 1);
        }
        return text;
    }
}
