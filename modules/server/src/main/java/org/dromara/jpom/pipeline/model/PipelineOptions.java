/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.model;

import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSON;
import lombok.Data;

/**
 * 流水线运行选项（存 {@code PIPELINE_INFO.optionsJson}）
 * <p>
 * 用一条 JSON 承载全部流水线级开关，而不是给配置表加一排列：新增一个选项只改本类与前端，
 * 不必再做一次表结构变更；旧数据该字段为空，{@link #parse(String)} 返回全默认值，行为与升级前一致。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
@Data
public class PipelineOptions {

    /**
     * 是否开启差异构建：代码未变化（或变更文件不匹配路径规则）时不执行后续阶段
     */
    private Boolean checkRepositoryDiff;

    /**
     * 差异构建 — 包含路径规则（Ant 风格，逗号分隔），空表示所有变更都触发
     */
    private String diffIncludePath;

    /**
     * 差异构建 — 排除路径规则（Ant 风格，逗号分隔）
     */
    private String diffExcludePath;

    /**
     * 定时构建表达式（cron），空表示不定时
     */
    private String autoBuildCron;

    /**
     * 是否复用同一流水线的工作区目录（不随运行号变化），便于增量编译
     */
    private Boolean cacheBuild;

    /**
     * 是否保留本次运行产物；显式 false 表示成功后删除产物目录（保留日志与记录）
     */
    private Boolean saveBuildFile;

    /**
     * 产物保留天数（≤0 表示不按天数清理）
     */
    private Integer resultKeepDay;

    /**
     * 产物保留个数（≤0 表示不按个数清理）
     */
    private Integer resultKeepCount;

    /**
     * 运行记录保留条数上限（≤0 表示不清理）
     */
    private Integer maxHistoryCount;

    /**
     * 解析选项（空/非法 JSON 一律返回默认值，不抛异常：旧数据必须能正常打开）
     *
     * @param json JSON 文本
     * @return 选项对象（永不为 null）
     */
    public static PipelineOptions parse(String json) {
        if (StrUtil.isBlank(json)) {
            return new PipelineOptions();
        }
        try {
            PipelineOptions options = JSON.parseObject(json, PipelineOptions.class);
            return options == null ? new PipelineOptions() : options;
        } catch (Exception e) {
            // 手工改库/历史脏数据：按默认（全部关闭）处理，避免流水线无法打开
            return new PipelineOptions();
        }
    }

    /**
     * @return 是否开启差异构建
     */
    public boolean diffEnabled() {
        return Boolean.TRUE.equals(this.checkRepositoryDiff);
    }

    /**
     * @return 是否复用工作区目录
     */
    public boolean reuseWorkspace() {
        return Boolean.TRUE.equals(this.cacheBuild);
    }

    /**
     * @return 是否保留运行产物（默认保留，只有显式 false 才删除）
     */
    public boolean keepArtifact() {
        return !Boolean.FALSE.equals(this.saveBuildFile);
    }

    /**
     * @return 生效的产物保留天数（≤0 视为不清理）
     */
    public int keepDay() {
        return this.resultKeepDay == null || this.resultKeepDay <= 0 ? 0 : this.resultKeepDay;
    }

    /**
     * @return 生效的产物保留个数（≤0 视为不清理）
     */
    public int keepCount() {
        return this.resultKeepCount == null || this.resultKeepCount <= 0 ? 0 : this.resultKeepCount;
    }

    /**
     * @return 生效的运行记录条数上限（≤0 视为不清理）
     */
    public int maxHistory() {
        return this.maxHistoryCount == null || this.maxHistoryCount <= 0 ? 0 : this.maxHistoryCount;
    }

    /**
     * @return 是否有任何保留策略生效
     */
    public boolean hasRetention() {
        return this.keepDay() > 0 || this.keepCount() > 0 || this.maxHistory() > 0;
    }

    /**
     * @return 定时表达式（去空白）
     */
    public String cron() {
        return StrUtil.trimToEmpty(this.autoBuildCron);
    }
}
