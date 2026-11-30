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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 按字节区间读取运行日志（分阶段日志的读取侧）
 * <p>
 * 关键不变量：只返回以换行结尾的完整行、{@code nextByte} 指向最后一条完整行之后、
 * 续读不重复不丢行、UTF-8 中文不被按字节切断。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public class PipelineLogReaderRangeTest {

    private File write(String content) throws Exception {
        File file = File.createTempFile("pipeline-range-", ".log");
        file.deleteOnExit();
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    @Test
    public void readsChineseLinesWithoutBreakingUtf8() throws Exception {
        String content = "第一行中文\n第二行-构建完成\n第三行 emoji 😀\n";
        File file = write(content);
        long size = file.length();
        PipelineLogReader.RangeWindow window = PipelineLogReader.readRange(file, 0, size, 100);
        Assertions.assertEquals(Arrays.asList("第一行中文", "第二行-构建完成", "第三行 emoji 😀"), window.getLines());
        Assertions.assertEquals(size, window.getNextByte(), "全部读完时游标停在文件末尾");
        Assertions.assertFalse(window.isHasMore());
        Assertions.assertEquals(size, window.getByteEnd());
    }

    @Test
    public void keepsTrailingHalfLineForNextRead() throws Exception {
        File file = write("a\nb\nhalf");
        long first = file.length();
        PipelineLogReader.RangeWindow window = PipelineLogReader.readRange(file, 0, first, 100);
        Assertions.assertEquals(Arrays.asList("a", "b"), window.getLines(), "末尾没有换行的半行不返回");
        Assertions.assertEquals(4L, window.getNextByte(), "游标停在最后一条完整行之后");
        Assertions.assertTrue(window.isHasMore(), "半行仍算未读内容");

        // 下一次写入把半行补全，从游标续读只能看到这一行（不能重复 a/b）
        try (RandomAccessFile raf = new RandomAccessFile(file, "rw")) {
            raf.seek(first);
            raf.write('\n');
        }
        PipelineLogReader.RangeWindow next = PipelineLogReader.readRange(file, window.getNextByte(), file.length(), 100);
        Assertions.assertEquals(Arrays.asList("half"), next.getLines());
        Assertions.assertEquals(file.length(), next.getNextByte());
        Assertions.assertFalse(next.isHasMore());
    }

    @Test
    public void pageSizeLimitsLinesAndCursorContinues() throws Exception {
        File file = write("l1\nl2\nl3\nl4\nl5\n");
        long size = file.length();
        PipelineLogReader.RangeWindow first = PipelineLogReader.readRange(file, 0, size, 2);
        Assertions.assertEquals(Arrays.asList("l1", "l2"), first.getLines());
        Assertions.assertEquals(6L, first.getNextByte());
        Assertions.assertTrue(first.isHasMore());

        PipelineLogReader.RangeWindow second = PipelineLogReader.readRange(file, first.getNextByte(), size, 2);
        Assertions.assertEquals(Arrays.asList("l3", "l4"), second.getLines());
        Assertions.assertTrue(second.isHasMore());

        PipelineLogReader.RangeWindow third = PipelineLogReader.readRange(file, second.getNextByte(), size, 2);
        Assertions.assertEquals(Arrays.asList("l5"), third.getLines());
        Assertions.assertFalse(third.isHasMore(), "最后一段没有更多内容");
        Assertions.assertEquals(size, third.getNextByte());
    }

    @Test
    public void byteEndBeyondFileLengthIsClamped() throws Exception {
        File file = write("一\n二\n");
        long size = file.length();
        PipelineLogReader.RangeWindow window = PipelineLogReader.readRange(file, 0, size + 99999, 100);
        Assertions.assertEquals(Arrays.asList("一", "二"), window.getLines());
        Assertions.assertEquals(size, window.getByteEnd(), "区间终点按实际文件长度夹紧");
        Assertions.assertEquals(size, window.getNextByte());
        Assertions.assertFalse(window.isHasMore());
    }

    @Test
    public void cursorIterationCoversEveryLineOnce() throws Exception {
        StringBuilder sb = new StringBuilder();
        List<String> expected = new ArrayList<>();
        for (int i = 1; i <= 37; i++) {
            String line = "第" + i + "行-阶段输出";
            expected.add(line);
            sb.append(line).append('\n');
        }
        File file = write(sb.toString());
        long size = file.length();
        List<String> actual = new ArrayList<>();
        long cursor = 0;
        int guard = 0;
        while (guard++ < 100) {
            PipelineLogReader.RangeWindow window = PipelineLogReader.readRange(file, cursor, size, 5);
            actual.addAll(window.getLines());
            Assertions.assertTrue(window.getNextByte() >= cursor, "游标只能前进");
            cursor = window.getNextByte();
            if (!window.isHasMore()) {
                break;
            }
        }
        Assertions.assertEquals(expected, actual, "分页续读不重复、不丢行");
        Assertions.assertEquals(size, cursor);
    }

    @Test
    public void invalidRangeReturnsEmptyWindow() throws Exception {
        File file = write("a\nb\n");
        PipelineLogReader.RangeWindow window = PipelineLogReader.readRange(file, 3, 3, 100);
        Assertions.assertTrue(window.getLines().isEmpty());
        Assertions.assertFalse(window.isHasMore());
        Assertions.assertEquals(3L, window.getNextByte());
        Assertions.assertEquals(3L, window.getByteEnd());

        PipelineLogReader.RangeWindow reversed = PipelineLogReader.readRange(file, 5, 2, 100);
        Assertions.assertTrue(reversed.getLines().isEmpty(), "byteEnd 小于 byteStart 按空窗口处理");
    }

    @Test
    public void negativeByteStartIsTreatedAsZero() throws Exception {
        File file = write("a\nb\n");
        PipelineLogReader.RangeWindow window = PipelineLogReader.readRange(file, -100, file.length(), 100);
        Assertions.assertEquals(Arrays.asList("a", "b"), window.getLines());
    }

    @Test
    public void missingFileReturnsEmptyWindow() throws Exception {
        File file = new File(System.getProperty("java.io.tmpdir"), "pipeline-range-missing-" + System.nanoTime() + ".log");
        PipelineLogReader.RangeWindow window = PipelineLogReader.readRange(file, 0, 1024, 100);
        Assertions.assertTrue(window.getLines().isEmpty());
        Assertions.assertFalse(window.isHasMore());
        Assertions.assertEquals(0L, window.getNextByte());
    }
}
