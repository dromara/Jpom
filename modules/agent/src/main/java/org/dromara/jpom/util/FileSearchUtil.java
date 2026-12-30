/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.util;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Tuple;
import cn.hutool.core.util.ReUtil;
import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.common.i18n.I18nMessageUtil;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.LineNumberReader;
import java.nio.charset.Charset;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 文件搜索工具
 *
 * @author bwcx_jzy
 * @since 2022/5/15
 */
public class FileSearchUtil {

    /**
     * @param file             文件
     * @param charset          编码格式
     * @param searchKey        搜索关键词
     * @param cacheBeforeCount 关键词前多少行
     * @param afterCount       关键词后多少行
     * @param head             搜索文件头多少行
     * @param tailCount        文件后多少行
     * @param first            是否从头开始读取
     * @param consumer         回调
     * @return 结果描述
     * @throws IOException io
     */
    public static String searchList(File file, Charset charset,
                                    String searchKey,
                                    int cacheBeforeCount, int afterCount,
                                    int head, int tailCount,
                                    boolean first, Consumer<Tuple> consumer) throws IOException {

        int[] calculate = FileSearchUtil.calculate(head, tailCount, first);
        MatchState state = new MatchState(searchKey, cacheBeforeCount, afterCount, consumer);
        int windowSize;
        if (calculate.length == 1) {
            windowSize = streamLastLine(file, charset, calculate[0], state);
        } else {
            windowSize = streamRangeLine(file, charset, calculate, state);
        }
        return StrUtil.format(I18nMessageUtil.get("i18n.search_result_display.d2c3"), windowSize, state.shown());
    }

    /**
     * 逐行匹配状态机：与原「先取全部区间行再匹配」语义逐行一致，但不再驻留区间行。
     *
     * <p>旧实现先把区间行读成集合（`readRangeLine`/`readLastLine`）再遍历匹配，
     * 日志文件有多大就占多大堆（GB 级日志直接打满插件端内存）。匹配本身只需要
     * 「命中行号 + 最近 N 行 + 已输出行号」，因此改为边读边匹配。</p>
     */
    private static final class MatchState {
        private final String searchKey;
        private final int beforeCount;
        private final int afterCount;
        private final Consumer<Tuple> consumer;
        private final LimitQueue<Tuple> beforeQueue;
        private final Set<Integer> cacheLineNum;
        private int hitIndex;

        MatchState(String searchKey, int beforeCount, int afterCount, Consumer<Tuple> consumer) {
            this.searchKey = searchKey;
            this.beforeCount = Math.max(beforeCount, 0);
            this.afterCount = Math.max(afterCount, 0);
            this.consumer = consumer;
            this.beforeQueue = new LimitQueue<>(this.beforeCount);
            this.cacheLineNum = new HashSet<>();
        }

        void accept(Tuple tuple) {
            String text = tuple.get(1);
            int index = tuple.get(0);
            if (matches(text)) {
                for (Tuple before : beforeQueue) {
                    echo(before);
                }
                echo(tuple);
                hitIndex = index;
            }
            if (hitIndex > 0 && index > hitIndex && index <= hitIndex + afterCount) {
                echo(tuple);
            }
            if (beforeCount > 0) {
                beforeQueue.offerFirst(tuple);
            }
        }

        private boolean matches(String text) {
            if (StrUtil.isEmpty(searchKey)) {
                return true;
            }
            if (StrUtil.containsIgnoreCase(text, searchKey)) {
                return true;
            }
            try {
                return ReUtil.isMatch(searchKey, text);
            } catch (RuntimeException e) {
                // 关键词不是合法正则时只按 contains 匹配（与 ReUtil.isMatch 的容错口径一致）
                return false;
            }
        }

        private void echo(Tuple tuple) {
            Integer index = tuple.get(0);
            if (cacheLineNum.contains(index)) {
                return;
            }
            cacheLineNum.add(index);
            consumer.accept(tuple);
        }

        int shown() {
            return cacheLineNum.size();
        }
    }

    /**
     * 「读最后 N 行」的流式版本：只用 N 行的环形队列，返回窗口行数。
     */
    private static int streamLastLine(File file, Charset charset, int line, MatchState state) throws IOException {
        BufferedReader reader = FileUtil.getReader(file, charset);
        LineNumberReader lineNumberReader = new LineNumberReader(reader);
        LimitQueue<Tuple> limitQueue = new LimitQueue<>(line);
        while (true) {
            String readLine = lineNumberReader.readLine();
            if (readLine == null) {
                break;
            }
            limitQueue.add(new Tuple(lineNumberReader.getLineNumber(), readLine));
        }
        limitQueue.forEach(state::accept);
        return CollUtil.size(limitQueue);
    }

    /**
     * 「读区间行」的流式版本：边读边匹配，到达区间末尾立即返回，返回窗口行数。
     */
    private static int streamRangeLine(File file, Charset charset, int[] range, MatchState state) throws IOException {
        BufferedReader reader = FileUtil.getReader(file, charset);
        LineNumberReader lineNumberReader = new LineNumberReader(reader);
        int windowSize = 0;
        while (true) {
            String readLine = lineNumberReader.readLine();
            if (readLine == null) {
                break;
            }
            int lineNumber = lineNumberReader.getLineNumber();
            if (lineNumber >= range[0] && lineNumber <= range[1]) {
                windowSize++;
                state.accept(new Tuple(lineNumber, readLine));
            }
            if (lineNumber > range[1]) {
                break;
            }
        }
        return windowSize;
    }

    public static Collection<Tuple> readLastLine(File file, Charset charset, int line) throws IOException {
        BufferedReader reader = FileUtil.getReader(file, charset);
        LineNumberReader lineNumberReader = new LineNumberReader(reader);
        LimitQueue<Tuple> limitQueue = new LimitQueue<>(line);
        while (true) {
            String readLine = lineNumberReader.readLine();
            if (readLine == null) {
                break;
            }
            limitQueue.add(new Tuple(lineNumberReader.getLineNumber(), readLine));
        }
        return limitQueue;
    }

    public static Collection<Tuple> readRangeLine(File file, Charset charset, int[] range) throws IOException {
        BufferedReader reader = FileUtil.getReader(file, charset);
        LineNumberReader lineNumberReader = new LineNumberReader(reader);
        List<Tuple> list = new LinkedList<>();
        while (true) {
            String readLine = lineNumberReader.readLine();
            if (readLine == null) {
                break;
            }
            int lineNumber = lineNumberReader.getLineNumber();
            if (lineNumber >= range[0] && lineNumber <= range[1]) {
                list.add(new Tuple(lineNumber, readLine));
            }
            if (lineNumber > range[1]) {
                break;
            }
        }
        return list;
    }

    /**
     * 计算读取文件行数相关
     *
     * @param head     从文件头开始读取
     * @param tailLine 读最后几乎
     * @param first    是否从头开始读取
     * @return int
     */
    public static int[] calculate(int head, int tailLine, boolean first) {
        if (head > 0) {
            return first ? new int[]{Math.min(tailLine, head), head} : new int[]{Math.max(head - tailLine, 1), head};
        }
        return first ? new int[]{tailLine, Integer.MAX_VALUE} : new int[]{tailLine};
    }

}
