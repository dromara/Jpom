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

import com.alibaba.fastjson2.JSONObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

/**
 * 阶段索引的折叠规则
 * <p>
 * 索引是派生数据：日志本身不动，只有「哪一段字节属于哪个阶段」记在这里。折叠必须如实反映
 * 写入侧的状态——不能把「只开始没结束」当成成功，也不能让被跳过的阶段占掉别人的字节。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public class PipelineStageLogIndexTest {

    private static final long FILE_SIZE = 500L;

    private File indexFile() throws Exception {
        File dir = Files.createTempDirectory("pipeline-stage-index-").toFile();
        dir.deleteOnExit();
        return new File(dir, "1.stages");
    }

    private static JSONObject start(String stageId, int order, long byteStart, long time) {
        JSONObject record = new JSONObject();
        record.put("v", 1);
        record.put("event", "start");
        record.put("stageId", stageId);
        record.put("stageName", "阶段-" + stageId);
        record.put("stageType", "BUILD");
        record.put("system", false);
        record.put("order", order);
        record.put("time", time);
        record.put("byteStart", byteStart);
        return record;
    }

    private static JSONObject end(String stageId, String status, String message, long byteStart, long byteEnd, long time) {
        JSONObject record = new JSONObject();
        record.put("v", 1);
        record.put("event", "end");
        record.put("stageId", stageId);
        record.put("stageName", "阶段-" + stageId);
        record.put("stageType", "BUILD");
        record.put("system", false);
        record.put("time", time);
        record.put("byteStart", byteStart);
        record.put("byteEnd", byteEnd);
        record.put("status", status);
        record.put("message", message);
        return record;
    }

    @Test
    public void pairsStartAndEndIntoContiguousRanges() throws Exception {
        File file = indexFile();
        PipelineStageLogIndex.append(file, start("build-1", 0, 0L, 1000L));
        PipelineStageLogIndex.append(file, end("build-1", "SUCCESS", "退出码 0", 0L, 120L, 1500L));
        PipelineStageLogIndex.append(file, start("release-1", 1, 120L, 1600L));
        PipelineStageLogIndex.append(file, end("release-1", "FAILED", "目标不可达", 120L, 500L, 2600L));

        List<PipelineStageLogIndex.Segment> segments = PipelineStageLogIndex.read(file, FILE_SIZE, false);
        Assertions.assertEquals(2, segments.size());
        PipelineStageLogIndex.Segment build = segments.get(0);
        Assertions.assertEquals("build-1", build.getStageId());
        Assertions.assertEquals("SUCCESS", build.getStatus());
        Assertions.assertEquals("退出码 0", build.getMessage());
        Assertions.assertEquals(0L, build.getByteStart());
        Assertions.assertEquals(120L, build.getByteEnd());
        Assertions.assertEquals(500L, build.duration(), "耗时按起止时间算");

        PipelineStageLogIndex.Segment release = segments.get(1);
        Assertions.assertEquals(build.getByteEnd(), release.getByteStart(), "相邻阶段首尾相接");
        Assertions.assertEquals(500L, release.getByteEnd());
        Assertions.assertEquals("FAILED", release.getStatus());
        Assertions.assertEquals(1, release.getOrder());
    }

    @Test
    public void skippedStageBecomesZeroLengthSegment() throws Exception {
        File file = indexFile();
        PipelineStageLogIndex.append(file, end("notify-1", "SKIPPED", "前置阶段失败，未执行", 80L, 80L, 900L));

        List<PipelineStageLogIndex.Segment> segments = PipelineStageLogIndex.read(file, FILE_SIZE, false);
        Assertions.assertEquals(1, segments.size());
        PipelineStageLogIndex.Segment skipped = segments.get(0);
        Assertions.assertEquals(80L, skipped.getByteStart());
        Assertions.assertEquals(80L, skipped.getByteEnd(), "跳过的阶段不占字节");
        Assertions.assertEquals(0L, skipped.length());
        Assertions.assertEquals("SKIPPED", skipped.getStatus());
        Assertions.assertEquals("前置阶段失败，未执行", skipped.getMessage());
    }

    @Test
    public void unclosedStageFollowsCurrentFileSizeWhileRunning() throws Exception {
        File file = indexFile();
        PipelineStageLogIndex.append(file, start("build-1", 0, 0L, 1000L));
        PipelineStageLogIndex.append(file, end("build-1", "SUCCESS", null, 0L, 100L, 1200L));
        PipelineStageLogIndex.append(file, start("build-2", 1, 100L, 1300L));

        List<PipelineStageLogIndex.Segment> segments = PipelineStageLogIndex.read(file, 420L, true);
        PipelineStageLogIndex.Segment running = segments.get(1);
        Assertions.assertEquals(PipelineStageLogIndex.STATUS_RUNNING, running.getStatus());
        Assertions.assertNull(running.getEndTime());
        Assertions.assertEquals(100L, running.getByteStart());
        Assertions.assertEquals(420L, running.getByteEnd(), "运行中的段结束于当前文件长度");
        Assertions.assertTrue(running.duration() >= 0L);
    }

    @Test
    public void unclosedStageAfterRunFinishedIsInterrupted() throws Exception {
        File file = indexFile();
        PipelineStageLogIndex.append(file, start("build-1", 0, 0L, 1000L));

        List<PipelineStageLogIndex.Segment> segments = PipelineStageLogIndex.read(file, 300L, false);
        PipelineStageLogIndex.Segment interrupted = segments.get(0);
        Assertions.assertEquals(PipelineStageLogIndex.STATUS_INTERRUPTED, interrupted.getStatus(), "运行已结束但段没闭合，不能伪造成功");
        Assertions.assertNotNull(interrupted.getMessage());
        Assertions.assertFalse(interrupted.getMessage().trim().isEmpty(), "中断必须给出原因");
        Assertions.assertEquals(300L, interrupted.getByteEnd());
    }

    @Test
    public void clampsRangesWhenLogFileIsShorterThanIndex() throws Exception {
        File file = indexFile();
        PipelineStageLogIndex.append(file, start("build-1", 0, 0L, 1000L));
        PipelineStageLogIndex.append(file, end("build-1", "SUCCESS", null, 0L, 5000L, 1500L));
        PipelineStageLogIndex.append(file, start("build-2", 1, 6000L, 1600L));
        PipelineStageLogIndex.append(file, end("build-2", "SUCCESS", null, 6000L, 9000L, 1700L));

        List<PipelineStageLogIndex.Segment> segments = PipelineStageLogIndex.read(file, 100L, false);
        Assertions.assertEquals(2, segments.size());
        Assertions.assertEquals(100L, segments.get(0).getByteEnd(), "日志被截断时结束字节夹紧到文件长度");
        PipelineStageLogIndex.Segment beyond = segments.get(1);
        Assertions.assertEquals(100L, beyond.getByteStart(), "起点越界时夹紧到文件末尾");
        Assertions.assertEquals(100L, beyond.getByteEnd());
        Assertions.assertEquals(0L, beyond.length(), "夹紧后不出现负长度");
    }

    @Test
    public void findMatchesByStageIdOnly() throws Exception {
        File file = indexFile();
        PipelineStageLogIndex.append(file, start("build-1", 0, 0L, 1000L));
        PipelineStageLogIndex.append(file, end("build-1", "SUCCESS", null, 0L, 200L, 1200L));
        List<PipelineStageLogIndex.Segment> segments = PipelineStageLogIndex.read(file, FILE_SIZE, false);

        PipelineStageLogIndex.Segment found = PipelineStageLogIndex.find(segments, "build-1");
        Assertions.assertNotNull(found);
        Assertions.assertEquals(200L, found.getByteEnd());
        Assertions.assertNull(PipelineStageLogIndex.find(segments, "build-not-exists"));
        Assertions.assertNull(PipelineStageLogIndex.find(segments, "  "));
        Assertions.assertNull(PipelineStageLogIndex.find(null, "build-1"));
    }

    @Test
    public void findKeepsOriginalRangeWhenStageEndedTwice() throws Exception {
        File file = indexFile();
        PipelineStageLogIndex.append(file, start("build-1", 0, 0L, 1000L));
        PipelineStageLogIndex.append(file, end("build-1", "SUCCESS", null, 0L, 200L, 1200L));
        // 异常路径可能补写一条 end（重复收尾）：不得覆盖已闭合的真实区间
        PipelineStageLogIndex.append(file, end("build-1", "INTERRUPTED", null, 200L, 200L, 1300L));

        List<PipelineStageLogIndex.Segment> segments = PipelineStageLogIndex.read(file, FILE_SIZE, false);
        PipelineStageLogIndex.Segment found = PipelineStageLogIndex.find(segments, "build-1");
        Assertions.assertNotNull(found);
        Assertions.assertEquals(0L, found.getByteStart());
        Assertions.assertEquals(200L, found.getByteEnd(), "按阶段 ID 查区间命中第一条（真实区间）");
    }

    @Test
    public void missingIndexFileReturnsEmptyList() throws Exception {
        File file = new File(System.getProperty("java.io.tmpdir"), "pipeline-stage-index-missing-" + System.nanoTime() + ".stages");
        Assertions.assertTrue(PipelineStageLogIndex.read(file, FILE_SIZE, false).isEmpty());
        Assertions.assertTrue(PipelineStageLogIndex.read(null, FILE_SIZE, false).isEmpty());
    }
}
