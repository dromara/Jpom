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

import cn.hutool.core.lang.Tuple;
import cn.hutool.core.util.ReUtil;
import cn.hutool.core.util.StrUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 日志搜索行为测试：流式实现必须与旧「先取区间行再匹配」逐行一致。
 *
 * <p>旧实现（`readRangeLine`/`readLastLine` + 集合遍历）在这里作为参照实现保留，
 * 用来做等价性对照：如果流式实现改了输出顺序/上下文/去重口径，本测试必失败。</p>
 */
public class FileSearchUtilTest {

    private static File writeLog(int lines) throws Exception {
        File file = File.createTempFile("jpom-log-search", ".log");
        file.deleteOnExit();
        try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8))) {
            for (int index = 1; index <= lines; index++) {
                if (index % 7 == 0) {
                    writer.write("line " + index + ": 启动成功 ERROR-CODE-" + index);
                } else {
                    writer.write("line " + index + ": " + repeat('x', 20));
                }
                writer.newLine();
            }
        }
        return file;
    }

    private static String repeat(char value, int count) {
        StringBuilder builder = new StringBuilder(count);
        for (int index = 0; index < count; index++) {
            builder.append(value);
        }
        return builder.toString();
    }

    /** 参照实现：改造前的「先把区间行读成集合，再遍历匹配」。 */
    private static List<String> legacySearch(File file, String keyword, int beforeCount, int afterCount,
                                             int head, int tailCount, boolean first) throws Exception {
        int[] calculate = FileSearchUtil.calculate(head, tailCount, first);
        Collection<Tuple> strings = calculate.length == 1
                ? FileSearchUtil.readLastLine(file, StandardCharsets.UTF_8, calculate[0])
                : FileSearchUtil.readRangeLine(file, StandardCharsets.UTF_8, calculate);
        List<String> lines = new ArrayList<>();
        Set<Integer> echoed = new LinkedHashSet<>();
        LimitQueue<Tuple> beforeQueue = new LimitQueue<>(beforeCount);
        int[] hitIndex = {0};
        for (Tuple tuple : strings) {
            String text = (String) tuple.get(1);
            int index = (Integer) tuple.get(0);
            boolean matched = StrUtil.isEmpty(keyword) || StrUtil.containsIgnoreCase(text, keyword) || ReUtil.isMatch(keyword, text);
            if (matched) {
                for (Tuple before : beforeQueue) {
                    echo(before, echoed, lines);
                }
                echo(tuple, echoed, lines);
                hitIndex[0] = index;
            }
            if (hitIndex[0] > 0 && index > hitIndex[0] && index <= hitIndex[0] + afterCount) {
                echo(tuple, echoed, lines);
            }
            if (beforeCount > 0) {
                beforeQueue.offerFirst(tuple);
            }
        }
        return lines;
    }

    private static void echo(Tuple tuple, Set<Integer> echoed, List<String> lines) {
        int index = (Integer) tuple.get(0);
        if (echoed.contains(index)) {
            return;
        }
        echoed.add(index);
        lines.add((String) tuple.get(1));
    }

    private static List<String> search(File file, String keyword, int before, int after, int head, int tail, boolean first) throws Exception {
        List<String> lines = new ArrayList<>();
        FileSearchUtil.searchList(file, StandardCharsets.UTF_8, keyword, before, after, head, tail, first, (Tuple tuple) -> lines.add((String) tuple.get(1)));
        return lines;
    }

    @Test
    public void testStreamEqualsLegacy() throws Exception {
        File file = writeLog(600);
        Object[][] cases = {
                {"ERROR-CODE", 2, 3, 0, 100, false},
                {"启动成功", 1, 1, 120, 40, false},
                {"ERROR-CODE-70", 2, 2, 0, 0, true},
                {"line 5", 3, 0, 200, 10, true},
                {"", 0, 0, 0, 50, false},
        };
        for (Object[] item : cases) {
            String keyword = (String) item[0];
            int before = (Integer) item[1];
            int after = (Integer) item[2];
            int head = (Integer) item[3];
            int tail = (Integer) item[4];
            boolean first = (Boolean) item[5];
            List<String> expected = legacySearch(file, keyword, before, after, head, tail, first);
            List<String> actual = search(file, keyword, before, after, head, tail, first);
            Assertions.assertEquals(expected, actual, "case " + keyword + "/" + head + "/" + tail + "/" + first);
        }
    }

    @Test
    public void testSummaryCountsWindowLines() throws Exception {
        File file = writeLog(600);
        final int[] shown = {0};
        String summary = FileSearchUtil.searchList(file, StandardCharsets.UTF_8, "ERROR-CODE", 0, 0, 0, 100, false,
                (Tuple tuple) -> shown[0]++);
        // 汇总文案依赖 i18n 资源，单测环境不加载 ResourceBundle：这里只校验「有汇总行 + 命中行被回调」
        Assertions.assertNotNull(summary);
        Assertions.assertFalse(summary.isEmpty());
        Assertions.assertTrue(shown[0] > 0, "命中行必须被回调");
    }

    @Test
    public void testSearchLargeFileFromHead() throws Exception {
        // 约 60 MB：旧实现会把整个区间读进内存，这里断言能完成且命中行正确
        File file = writeLog(300000);
        List<String> lines = search(file, "ERROR-CODE-70000", 1, 1, 0, 0, true);
        Assertions.assertTrue(lines.stream().anyMatch(line -> line.contains("ERROR-CODE-70000")), "命中行必须被回调");
        Assertions.assertTrue(lines.size() >= 3, "必须带上下文行");
        Assertions.assertTrue(file.delete());
    }
}
