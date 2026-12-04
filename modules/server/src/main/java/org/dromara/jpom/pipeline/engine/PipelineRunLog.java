/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.engine;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.pipeline.model.PipelineStageDef;
import org.dromara.jpom.util.LogRecorder;

import java.io.File;
import java.io.PrintWriter;
import java.util.Date;

/**
 * 运行日志写入器：运行日志 + 阶段索引
 * <p>
 * 所有阶段输出都经过同一把锁写入：命令输出、发布目标（可并行）、通知脚本、引擎状态行。
 * 这既保证行不交错，也保证「阶段开始的字节位置」与「阶段结束的字节位置」是准确的——
 * 并行发布写同一文件时，未加锁的 PrintWriter 会出现半行与偏移。
 * </p>
 * <p>
 * 日志内容保持既有格式（{@code [SYSTEM-INFO]} / {@code [SYSTEM-ERROR]} 前缀），阶段头尾是额外的人读标记；
 * 机器数据只写进 {@link PipelineStageLogIndex}，读取侧不解析文本。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public final class PipelineRunLog implements PipelineLog, AutoCloseable {

    /**
     * 收尾段 ID：阶段区间之外的尾部日志（终态钩子、异常行）归到这里，保证整文件被区间铺满
     */
    public static final String SYSTEM_TAIL = "__tail";

    private final LogRecorder recorder;
    private final File indexFile;
    private PipelineStageLogIndex.Segment current;
    private int order;
    /**
     * 已丢弃：流水线被删除后不再补写任何日志/索引
     */
    private boolean discarded;
    /**
     * 上一个已闭合区间的结束字节：未执行阶段（禁用/跳过/取消）的区间从这里开始，
     * 把「阶段之间」的日志行（跳过原因、前置失败说明）归给该阶段，保证整文件被区间铺满。
     */
    private long lastEnd;
    private boolean finished;

    public PipelineRunLog(LogRecorder recorder, File indexFile) {
        this.recorder = recorder;
        this.indexFile = indexFile;
    }

    @Override
    public synchronized void info(String message) {
        if (this.recorder == null || this.discarded) {
            return;
        }
        this.ensureWritable();
        this.recorder.system(message);
    }

    @Override
    public synchronized void error(String message) {
        if (this.recorder == null || this.discarded) {
            return;
        }
        this.ensureWritable();
        this.recorder.systemError(message);
    }

    /**
     * 收尾之后仍有写入（保留策略说明、旁路组件晚到的行）：重新开一个收尾段，
     * 保证这些字节仍落在某个区间里，整文件始终等于各区间之和。
     */
    private void ensureWritable() {
        if (this.finished) {
            this.finished = false;
            this.begin(SYSTEM_TAIL, message("i18n.pipeline_stage_log_finish.7c06", "运行收尾"), "SYSTEM", true);
        }
    }

    /**
     * 开始一个系统段（运行准备：源码同步 / 产物预填 / 差异判定）
     *
     * @param id   段 ID
     * @param name 展示名
     */
    public synchronized void beginSystem(String id, String name) {
        this.begin(id, name, "SYSTEM", true);
    }

    /**
     * 结束系统段
     *
     * @param id      段 ID
     * @param status  状态
     * @param message 说明
     */
    public synchronized void endSystem(String id, String status, String message) {
        this.end(id, null, null, true, status, message);
    }

    /**
     * 开始一个阶段：记录起始字节并写阶段头
     *
     * @param stage 阶段
     */
    public synchronized void stageStart(PipelineStageDef stage) {
        if (stage == null) {
            return;
        }
        this.begin(stage.getId(), stage.getName(), String.valueOf(stage.getType()), false);
    }

    /**
     * 结束一个阶段：写阶段尾并记录结束字节
     *
     * @param stage  阶段
     * @param result 结果（可为 null，按中断处理）
     */
    public synchronized void stageEnd(PipelineStageDef stage, StageResult result) {
        if (stage == null) {
            return;
        }
        String status = result == null || result.getStatus() == null
            ? PipelineStageLogIndex.STATUS_INTERRUPTED : String.valueOf(result.getStatus());
        String message = result == null ? null : result.getMessage();
        this.end(stage.getId(), stage.getName(), String.valueOf(stage.getType()), false, status, message);
    }

    /**
     * 当前写入位置（字节）；写索引前必须先 flush，否则取到的长度可能落后于已写内容
     *
     * @return 日志文件长度
     */
    public synchronized long position() {
        if (this.recorder == null) {
            return 0;
        }
        PrintWriter writer = this.recorder.getPrintWriter();
        if (writer != null) {
            writer.flush();
        }
        File file = this.recorder.getFile();
        return file == null ? 0 : file.length();
    }

    /**
     * 收尾：关闭未结束的段（不伪造成功），之后不再接受写入
     */
    public synchronized void finish() {
        if (this.finished) {
            return;
        }
        if (this.current != null) {
            String message = message("i18n.pipeline_stage_log_interrupted.7c05", "阶段未正常结束（运行中断）");
            this.end(this.current.getStageId(), this.current.getStageName(), this.current.getStageType(),
                this.current.isSystem(), PipelineStageLogIndex.STATUS_INTERRUPTED, message);
        }
        // 最后一段之后仍可能有日志（终态钩子、异常行）：补一个收尾段，保证「整文件 = 各区间之和」
        long end = this.position();
        if (end > this.lastEnd) {
            this.appendEndOnly(SYSTEM_TAIL, message("i18n.pipeline_stage_log_finish.7c06", "运行收尾"),
                "SYSTEM", true, "SUCCESS", null, this.lastEnd, end);
            this.lastEnd = end;
        }
        this.finished = true;
    }

    /**
     * 丢弃收尾：流水线已被删除时使用——不再补写任何索引/日志，避免删除后又被重建
     */
    public synchronized void discard() {
        this.current = null;
        this.finished = true;
        this.discarded = true;
    }

    /**
     * @return 索引文件
     */
    public File indexFile() {
        return this.indexFile;
    }

    /**
     * @return 底层日志写入器（发布 / 节点构建复用同一文件）
     */
    public LogRecorder recorder() {
        return this.recorder;
    }

    @Override
    public void close() {
        this.finish();
    }

    private void begin(String id, String name, String type, boolean system) {
        if (this.finished || StrUtil.isBlank(id) || this.recorder == null) {
            return;
        }
        if (this.current != null && StrUtil.equals(this.current.getStageId(), id)) {
            // 同一个段重复 begin（例如收尾段在异常路径与 finally 各开一次）：保持已有起点
            return;
        }
        if (this.current != null) {
            // 上一段没有正常结束（执行器异常/新段抢占）：如实记中断，不吞掉
            String message = message("i18n.pipeline_stage_log_interrupted.7c05", "阶段未正常结束（运行中断）");
            this.end(this.current.getStageId(), this.current.getStageName(), this.current.getStageType(),
                this.current.isSystem(), PipelineStageLogIndex.STATUS_INTERRUPTED, message);
        }
        PipelineStageLogIndex.Segment segment = new PipelineStageLogIndex.Segment();
        segment.setStageId(id);
        segment.setStageName(StrUtil.emptyToDefault(name, id));
        segment.setStageType(StrUtil.emptyToDefault(type, "SYSTEM"));
        segment.setSystem(system);
        segment.setOrder(this.order++);
        segment.setStartTime(System.currentTimeMillis());
        segment.setByteStart(this.position());
        this.current = segment;
        this.recorder.info(StrUtil.format("===== 阶段开始 [{}] ({}) {} =====",
            segment.getStageName(), segment.getStageId(), DateUtil.format(new Date(), "yyyy-MM-dd HH:mm:ss")));
        JSONObject record = new JSONObject();
        record.put("v", 1);
        record.put("event", "start");
        record.put("stageId", segment.getStageId());
        record.put("stageName", segment.getStageName());
        record.put("stageType", segment.getStageType());
        record.put("system", segment.isSystem());
        record.put("order", segment.getOrder());
        record.put("time", segment.getStartTime());
        record.put("byteStart", segment.getByteStart());
        PipelineStageLogIndex.append(this.indexFile, record);
    }

    /**
     * 只写结束记录（不写日志头尾）：用于未执行阶段与收尾段，区间仍然落在文件里
     */
    private void appendEndOnly(String id, String name, String type, boolean system, String status,
                               String message, long byteStart, long byteEnd) {
        JSONObject record = new JSONObject();
        record.put("v", 1);
        record.put("event", "end");
        record.put("stageId", id);
        record.put("stageName", StrUtil.emptyToDefault(name, id));
        record.put("stageType", StrUtil.emptyToDefault(type, "SYSTEM"));
        record.put("system", system);
        record.put("order", this.order++);
        record.put("time", System.currentTimeMillis());
        record.put("byteStart", byteStart);
        record.put("byteEnd", byteEnd);
        record.put("status", status);
        record.put("message", message);
        PipelineStageLogIndex.append(this.indexFile, record);
    }

    private void end(String id, String name, String type, boolean system, String status, String message) {
        if (this.finished || this.recorder == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (this.current == null || !StrUtil.equals(this.current.getStageId(), id)) {
            // 没有执行过的阶段（禁用 / 前置失败 / 取消）：不写头尾标记，但区间必须从上一段结束处开始，
            // 否则「跳过原因」这类阶段之间的日志行会落在所有区间之外（整文件不再等于各区间之和）
            long position = this.position();
            long start = Math.max(0, Math.min(this.lastEnd, position));
            this.appendEndOnly(id, name, type, system, status, message, start, position);
            this.lastEnd = position;
            return;
        }
        PipelineStageLogIndex.Segment segment = this.current;
        long duration = Math.max(0, now - (segment.getStartTime() == null ? now : segment.getStartTime()));
        this.recorder.info(StrUtil.format("===== 阶段结束 [{}] {} 耗时 {} =====",
            segment.getStageName(), status, formatDuration(duration)));
        segment.setStatus(status);
        segment.setMessage(message);
        segment.setEndTime(now);
        segment.setByteEnd(this.position());
        JSONObject record = new JSONObject();
        record.put("v", 1);
        record.put("event", "end");
        record.put("stageId", segment.getStageId());
        record.put("stageName", segment.getStageName());
        record.put("stageType", segment.getStageType());
        record.put("system", segment.isSystem());
        record.put("order", segment.getOrder());
        record.put("time", now);
        record.put("byteStart", segment.getByteStart());
        record.put("byteEnd", segment.getByteEnd());
        record.put("status", status);
        record.put("message", message);
        PipelineStageLogIndex.append(this.indexFile, record);
        this.lastEnd = segment.getByteEnd();
        this.current = null;
    }

    /**
     * 取文案：无 Spring 上下文（单测）时回落到内置模板，避免日志收尾本身抛错
     *
     * @param key      i18n key
     * @param fallback 回落模板
     * @return 文案
     */
    private static String message(String key, String fallback) {
        try {
            return I18nMessageUtil.get(key);
        } catch (Throwable e) {
            return fallback;
        }
    }

    /**
     * 耗时展示（阶段尾标记用；精确值在索引里）
     *
     * @param duration 毫秒
     * @return 文本
     */
    static String formatDuration(long duration) {
        if (duration < 1000) {
            return duration + "ms";
        }
        long seconds = duration / 1000;
        if (seconds < 60) {
            return seconds + "s";
        }
        long minutes = seconds / 60;
        return minutes + "m " + (seconds % 60) + "s";
    }
}