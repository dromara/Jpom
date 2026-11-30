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

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import lombok.Getter;
import lombok.Setter;

import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 运行日志的阶段索引（追加式 NDJSON，派生数据）
 * <p>
 * 运行日志仍然是一个文件：阶段只是文件里的字节区间。索引只记录「哪一段属于哪个阶段」，
 * 不复制日志内容；索引丢失只影响按阶段筛选，日志本身与下载不受影响。
 * </p>
 * <p>
 * 写入顺序固定为「先 flush 日志、再取文件长度、再追加索引」，因此相邻阶段首尾相接、不重不漏；
 * 多行输出（堆栈、脚本多行）也不会让区间偏移，这一点是按行号索引做不到的。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public final class PipelineStageLogIndex {

    /**
     * 运行准备段（源码同步 / 产物预填 / 差异判定）
     */
    public static final String SYSTEM_PREPARE = "__prepare";
    /**
     * 运行中阶段的状态（只有开始没有结束）
     */
    public static final String STATUS_RUNNING = "RUNNING";
    /**
     * 运行已结束但阶段没有结束记录（进程被杀 / 重启）
     */
    public static final String STATUS_INTERRUPTED = "INTERRUPTED";

    private PipelineStageLogIndex() {
    }

    /**
     * 一个阶段在日志文件里的区间
     */
    @Getter
    @Setter
    public static final class Segment {
        /**
         * 阶段 ID（系统段用 {@link #SYSTEM_PREPARE} 等固定值）
         */
        private String stageId;
        /**
         * 展示名
         */
        private String stageName;
        /**
         * 阶段类型（BUILD / COMMAND / RELEASE / NOTIFY / SYSTEM）
         */
        private String stageType;
        /**
         * 是否系统段（不属于用户配置的阶段，不参与成功判定）
         */
        private boolean system;
        /**
         * 执行顺序（从 0 开始）
         */
        private int order;
        /**
         * 状态；运行中为 {@link #STATUS_RUNNING}
         */
        private String status;
        /**
         * 状态说明
         */
        private String message;
        /**
         * 开始时间（毫秒）
         */
        private Long startTime;
        /**
         * 结束时间（毫秒）；运行中为 null
         */
        private Long endTime;
        /**
         * 日志文件里的起始字节（含阶段头）
         */
        private long byteStart;
        /**
         * 日志文件里的结束字节（含阶段尾）；运行中为当前文件长度
         */
        private long byteEnd;

        /**
         * @return 耗时（毫秒）；运行中按传入的当前时间计算
         */
        public long duration() {
            if (startTime == null) {
                return 0;
            }
            long end = endTime == null ? System.currentTimeMillis() : endTime;
            return Math.max(0, end - startTime);
        }

        /**
         * @return 日志区间的字节长度
         */
        public long length() {
            return Math.max(0, byteEnd - byteStart);
        }
    }

    /**
     * 追加一条索引记录（同步：同一运行只允许一个写入者，索引文件也不接受并发写）
     *
     * @param file   索引文件
     * @param record 记录
     */
    public static synchronized void append(File file, JSONObject record) {
        if (file == null || record == null) {
            return;
        }
        FileUtil.mkParentDirs(file);
        FileUtil.appendUtf8String(JSON.toJSONString(record) + StrUtil.LF, file);
    }

    /**
     * 读取并折叠索引
     * <p>
     * 只有开始没有结束的段：运行中显示为 {@link #STATUS_RUNNING}、结束字节跟随当前文件长度；
     * 运行已结束（调用方传入的 {@code running=false}）则显示 {@link #STATUS_INTERRUPTED}，
     * 不伪造成功。文件被截断时把区间夹紧到有效范围，避免负长度。
     * </p>
     *
     * @param file      索引文件
     * @param fileSize  当前日志文件长度
     * @param running   该运行是否仍在执行
     * @return 阶段列表（按开始顺序，永不为 null）
     */
    public static List<Segment> read(File file, long fileSize, boolean running) {
        List<Segment> segments = new ArrayList<>();
        if (file == null || !file.isFile()) {
            return segments;
        }
        Map<String, Segment> opened = new LinkedHashMap<>();
        int order = 0;
        for (String line : FileUtil.readUtf8Lines(file)) {
            if (StrUtil.isBlank(line)) {
                continue;
            }
            JSONObject record;
            try {
                record = JSON.parseObject(line);
            } catch (Exception e) {
                // 半行（进程崩溃时最后一行可能不完整）直接忽略，不影响已完整的段
                continue;
            }
            if (record == null) {
                continue;
            }
            String event = record.getString("event");
            String stageId = record.getString("stageId");
            if (StrUtil.isBlank(stageId)) {
                continue;
            }
            if (StrUtil.equals(event, "start")) {
                Segment segment = new Segment();
                segment.setStageId(stageId);
                segment.setStageName(record.getString("stageName"));
                segment.setStageType(record.getString("stageType"));
                segment.setSystem(record.getBooleanValue("system"));
                segment.setOrder(record.getIntValue("order"));
                segment.setStartTime(record.getLong("time"));
                segment.setByteStart(record.getLongValue("byteStart"));
                segment.setByteEnd(segment.getByteStart());
                segment.setStatus(STATUS_RUNNING);
                opened.put(stageId, segment);
                segments.add(segment);
                order = Math.max(order, segment.getOrder() + 1);
            } else if (StrUtil.equals(event, "end")) {
                Segment segment = opened.remove(stageId);
                if (segment == null) {
                    // 被禁用 / 前置失败跳过 / 取消的阶段没有执行，只有结束记录：零长段
                    segment = new Segment();
                    segment.setStageId(stageId);
                    segment.setStageName(record.getString("stageName"));
                    segment.setStageType(record.getString("stageType"));
                    segment.setSystem(record.getBooleanValue("system"));
                    segment.setOrder(record.getIntValue("order", order));
                    segment.setStartTime(record.getLong("time"));
                    segment.setByteStart(record.getLongValue("byteStart"));
                    segments.add(segment);
                    order = Math.max(order, segment.getOrder() + 1);
                }
                segment.setStatus(record.getString("status"));
                segment.setMessage(record.getString("message"));
                segment.setEndTime(record.getLong("time"));
                long byteEnd = record.getLongValue("byteEnd");
                segment.setByteEnd(byteEnd <= 0 ? segment.getByteStart() : byteEnd);
            }
        }
        // 未闭合的段：按运行状态给 RUNNING / INTERRUPTED，并把结束字节夹紧到当前文件长度
        for (Iterator<Segment> iterator = segments.iterator(); iterator.hasNext(); ) {
            Segment segment = iterator.next();
            if (opened.containsValue(segment)) {
                segment.setStatus(running ? STATUS_RUNNING : STATUS_INTERRUPTED);
                if (!running && StrUtil.isBlank(segment.getMessage())) {
                    segment.setMessage("i18n.pipeline_stage_log_interrupted.7c05");
                }
                segment.setByteEnd(Math.max(segment.getByteStart(), fileSize));
            }
            long start = Math.max(0, Math.min(segment.getByteStart(), fileSize));
            long end = Math.max(start, Math.min(segment.getByteEnd(), fileSize));
            segment.setByteStart(start);
            segment.setByteEnd(end);
        }
        return segments;
    }

    /**
     * 按阶段 ID 查区间
     *
     * @param segments 阶段列表
     * @param stageId  阶段 ID
     * @return 区间；不存在返回 null
     */
    public static Segment find(List<Segment> segments, String stageId) {
        if (segments == null || StrUtil.isBlank(stageId)) {
            return null;
        }
        for (Segment segment : segments) {
            if (StrUtil.equals(segment.getStageId(), stageId)) {
                return segment;
            }
        }
        return null;
    }
}
