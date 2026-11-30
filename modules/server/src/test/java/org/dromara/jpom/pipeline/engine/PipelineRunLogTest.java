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

import cn.hutool.core.io.FileUtil;
import org.dromara.jpom.pipeline.model.PipelineStageDef;
import org.dromara.jpom.pipeline.model.PipelineStageType;
import org.dromara.jpom.util.LogRecorder;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * 运行日志写入器：阶段区间与并发写入
 * <p>
 * 写入侧的不变量只有两条，但都影响读取侧的正确性：
 * </p>
 * <ul>
 *   <li>相邻阶段的区间首尾相接（不重不漏），整文件等于所有区间之和；</li>
 *   <li>所有写入经过同一把锁，并行输出不会出现半行/交错（否则阶段字节边界会漂移）。</li>
 * </ul>
 *
 * @author jpom
 * @since 2.11.16
 */
public class PipelineRunLogTest {

    private static PipelineStageDef stage(String id, String name, PipelineStageType type) {
        PipelineStageDef stage = new PipelineStageDef();
        stage.setId(id);
        stage.setName(name);
        stage.setType(type);
        return stage;
    }

    private static File tempDir() throws Exception {
        File dir = Files.createTempDirectory("pipeline-run-log-").toFile();
        dir.deleteOnExit();
        return dir;
    }

    @Test
    public void threeStagesChainContiguouslyAndFinishIsIdempotent() throws Exception {
        File dir = tempDir();
        File logFile = new File(dir, "1.log");
        File indexFile = new File(dir, "1.stages");
        LogRecorder recorder = LogRecorder.builder().file(logFile).build();
        PipelineRunLog log = new PipelineRunLog(recorder, indexFile);
        try {
            log.beginSystem(PipelineStageLogIndex.SYSTEM_PREPARE, "运行准备");
            log.info("拉取 2 个源");
            log.endSystem(PipelineStageLogIndex.SYSTEM_PREPARE, "SUCCESS", "拉取 2 个源");

            PipelineStageDef build = stage("build-1", "构建", PipelineStageType.BUILD);
            log.stageStart(build);
            log.info("编译完成");
            log.stageEnd(build, StageResult.of("build-1", "构建", StageResult.Status.SUCCESS, "退出码 0", System.currentTimeMillis()));

            PipelineStageDef release = stage("release-1", "发布", PipelineStageType.RELEASE);
            log.stageStart(release);
            log.info("发布完成");
            log.stageEnd(release, StageResult.of("release-1", "发布", StageResult.Status.SUCCESS, null, System.currentTimeMillis()));

            log.finish();

            long fileSize = logFile.length();
            Assertions.assertTrue(fileSize > 0L);
            List<PipelineStageLogIndex.Segment> segments = PipelineStageLogIndex.read(indexFile, fileSize, false);
            Assertions.assertEquals(3, segments.size(), "三个段都应该闭合");
            Assertions.assertEquals(0L, segments.get(0).getByteStart(), "第一段从文件头开始");
            for (int i = 0; i < segments.size() - 1; i++) {
                PipelineStageLogIndex.Segment current = segments.get(i);
                PipelineStageLogIndex.Segment next = segments.get(i + 1);
                Assertions.assertEquals(current.getByteEnd(), next.getByteStart(), "区间必须首尾相接：" + current.getStageId());
                Assertions.assertTrue(current.length() > 0L, "有输出的阶段不能是零长段：" + current.getStageId());
            }
            Assertions.assertEquals(fileSize, segments.get(2).getByteEnd(), "最后一段结束于文件末尾");
            Assertions.assertEquals("SUCCESS", segments.get(1).getStatus());
            Assertions.assertEquals("SUCCESS", segments.get(2).getStatus());
            Assertions.assertEquals(PipelineStageLogIndex.SYSTEM_PREPARE, segments.get(0).getStageId());

            // finish 幂等：重复收尾不得写新的日志行或索引记录
            int indexLines = FileUtil.readUtf8Lines(indexFile).size();
            log.finish();
            log.finish();
            Assertions.assertEquals(indexLines, FileUtil.readUtf8Lines(indexFile).size(), "重复 finish 不写索引");
            Assertions.assertEquals(fileSize, logFile.length(), "重复 finish 不写日志");
        } finally {
            log.close();
            recorder.close();
        }
    }

    @Test
    public void concurrentWritesProduceCompleteInterleavingFreeLines() throws Exception {
        File dir = tempDir();
        File logFile = new File(dir, "2.log");
        File indexFile = new File(dir, "2.stages");
        LogRecorder recorder = LogRecorder.builder().file(logFile).build();
        PipelineRunLog log = new PipelineRunLog(recorder, indexFile);
        int threads = 8;
        int perThread = 2000;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(1);
        try {
            for (int t = 0; t < threads; t++) {
                final int thread = t;
                pool.submit(() -> {
                    try {
                        ready.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    for (int n = 0; n < perThread; n++) {
                        log.info("T" + thread + "-" + n);
                    }
                });
            }
            ready.countDown();
            pool.shutdown();
            Assertions.assertTrue(pool.awaitTermination(120, TimeUnit.SECONDS), "并发写入应在超时前结束");
            log.finish();

            List<String> lines = FileUtil.readUtf8Lines(logFile);
            Assertions.assertEquals(threads * perThread, lines.size(), "行数等于写入次数");
            Pattern pattern = Pattern.compile("^\\[SYSTEM-INFO] T\\d+-\\d+$");
            long expectedBytes = 0L;
            for (String line : lines) {
                Assertions.assertTrue(pattern.matcher(line).matches(), "行被截断或交错：" + line);
                expectedBytes += line.getBytes(StandardCharsets.UTF_8).length + 1L;
            }
            Assertions.assertEquals(expectedBytes, logFile.length(), "总长度等于各行字节之和");
            Assertions.assertEquals(logFile.length(), log.position(), "position 与文件长度一致");
        } finally {
            pool.shutdownNow();
            log.close();
            recorder.close();
        }
    }

    @Test
    public void positionTracksFlushedLength() throws Exception {
        File dir = tempDir();
        File logFile = new File(dir, "3.log");
        File indexFile = new File(dir, "3.stages");
        LogRecorder recorder = LogRecorder.builder().file(logFile).build();
        PipelineRunLog log = new PipelineRunLog(recorder, indexFile);
        try {
            Assertions.assertEquals(0L, log.position());
            log.info("一");
            long afterFirst = log.position();
            Assertions.assertTrue(afterFirst > 0L);
            Assertions.assertEquals(logFile.length(), afterFirst, "position 先 flush 再取长度");
            log.info("二");
            Assertions.assertTrue(log.position() > afterFirst);
        } finally {
            log.close();
            recorder.close();
        }
    }
    @Test
    public void skippedStageCoversInterStageLinesAndFileIsFullyCovered() throws Exception {
        File dir = tempDir();
        File logFile = new File(dir, "3.log");
        File indexFile = new File(dir, "3.stages");
        LogRecorder recorder = LogRecorder.builder().file(logFile).build();
        PipelineRunLog log = new PipelineRunLog(recorder, indexFile);
        try {
            log.beginSystem(PipelineStageLogIndex.SYSTEM_PREPARE, "运行准备");
            log.info("拉取源码");
            log.endSystem(PipelineStageLogIndex.SYSTEM_PREPARE, "SUCCESS", null);

            PipelineStageDef build = stage("build-1", "构建", PipelineStageType.BUILD);
            log.stageStart(build);
            log.info("编译完成");
            log.stageEnd(build, StageResult.of("build-1", "构建", StageResult.Status.SUCCESS, "退出码 0", System.currentTimeMillis()));

            // 引擎在回调 onStageEnd 之前写「跳过原因」：这段日志必须归到被跳过的阶段，不能落在区间之外
            log.info("前置阶段失败（失败即停），跳过阶段：通知");
            PipelineStageDef notify = stage("notify-1", "通知", PipelineStageType.NOTIFY);
            log.stageEnd(notify, StageResult.of("notify-1", "通知", StageResult.Status.SKIPPED, "blocked by previous failure", System.currentTimeMillis()));

            PipelineStageDef release = stage("release-1", "发布", PipelineStageType.RELEASE);
            log.stageStart(release);
            log.info("发布完成");
            log.stageEnd(release, StageResult.of("release-1", "发布", StageResult.Status.SUCCESS, null, System.currentTimeMillis()));
            log.info("运行收尾行");
            log.finish();

            long fileSize = logFile.length();
            List<PipelineStageLogIndex.Segment> segments = PipelineStageLogIndex.read(indexFile, fileSize, false);
            // 4 个阶段段 + 1 个收尾段（最后一段之后的「运行收尾行」）
            Assertions.assertEquals(5, segments.size());
            Assertions.assertEquals(PipelineRunLog.SYSTEM_TAIL, segments.get(4).getStageId(), "尾部日志必须有归属");
            Assertions.assertEquals(fileSize, segments.get(4).getByteEnd(), "整文件 = 各区间之和");
            Assertions.assertEquals(0L, segments.get(0).getByteStart(), "第一段从文件头开始");
            for (int i = 0; i < segments.size() - 1; i++) {
                Assertions.assertEquals(segments.get(i).getByteEnd(), segments.get(i + 1).getByteStart(),
                    "区间必须首尾相接：" + segments.get(i).getStageId() + " -> " + segments.get(i + 1).getStageId());
            }
            PipelineStageLogIndex.Segment skipped = segments.get(2);
            Assertions.assertEquals("notify-1", skipped.getStageId());
            Assertions.assertEquals("SKIPPED", skipped.getStatus());
            Assertions.assertTrue(skipped.length() > 0L, "跳过原因行必须落在被跳过阶段的区间里");
        } finally {
            log.close();
            recorder.close();
        }
    }

    @Test
    public void writesAfterFinishOpenATailSegmentAndStillCoverTheFile() throws Exception {
        File dir = tempDir();
        File logFile = new File(dir, "4.log");
        File indexFile = new File(dir, "4.stages");
        LogRecorder recorder = LogRecorder.builder().file(logFile).build();
        PipelineRunLog log = new PipelineRunLog(recorder, indexFile);
        try {
            PipelineStageDef build = stage("build-1", "构建", PipelineStageType.BUILD);
            log.stageStart(build);
            log.info("编译完成");
            log.stageEnd(build, StageResult.of("build-1", "构建", StageResult.Status.SUCCESS, null, System.currentTimeMillis()));
            log.finish();
            // 收尾之后才发生的写入（保留策略/旁路组件）：必须重新开段，不能落在区间之外
            log.info("保留策略已生效");
            log.finish();

            long fileSize = logFile.length();
            List<PipelineStageLogIndex.Segment> segments = PipelineStageLogIndex.read(indexFile, fileSize, false);
            Assertions.assertTrue(segments.size() >= 2, "应包含阶段段与收尾段：" + segments.size());
            Assertions.assertEquals(fileSize, segments.get(segments.size() - 1).getByteEnd(), "整文件 = 各区间之和");
            long prevEnd = 0L;
            for (PipelineStageLogIndex.Segment segment : segments) {
                Assertions.assertEquals(prevEnd, segment.getByteStart(), "区间必须首尾相接：" + segment.getStageId());
                prevEnd = segment.getByteEnd();
            }
        } finally {
            log.close();
            recorder.close();
        }
    }

    @Test
    public void discardDoesNotWriteIndexAfterPipelineDeleted() throws Exception {
        File dir = tempDir();
        File logFile = new File(dir, "5.log");
        File indexFile = new File(dir, "5.stages");
        LogRecorder recorder = LogRecorder.builder().file(logFile).build();
        PipelineRunLog log = new PipelineRunLog(recorder, indexFile);
        try {
            PipelineStageDef build = stage("build-1", "构建", PipelineStageType.BUILD);
            log.stageStart(build);
            log.info("进行中");
            // 模拟「流水线被删除」：索引与日志已被删除，运行线程随后收尾
            FileUtil.del(indexFile);
            FileUtil.del(logFile);
            log.discard();
            log.info("删除后迟到的行");
            log.finish();
            Assertions.assertFalse(indexFile.exists(), "丢弃后不应再写索引（避免删除流水线后重建孤儿文件）");
        } finally {
            recorder.close();
        }
    }

}