/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You may use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.engine;

import org.dromara.jpom.model.enums.BuildStatus;
import org.dromara.jpom.pipeline.model.PipelineOptions;
import org.dromara.jpom.pipeline.model.PipelineRunModel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 运行记录与产物的保留裁剪（只做「算哪些该删」，不执行删除）
 * <p>
 * 规则与在线构建对齐但默认全关（{@link PipelineOptions} 全空即不清理）：
 * <ul>
 *     <li>{@code resultKeepDay}：超过天数的运行 → 记录 + 产物一起删；</li>
 *     <li>{@code resultKeepCount}：只按个数保留最近 N 次的<b>产物</b>（记录与日志保留）；</li>
 *     <li>{@code maxHistoryCount}：最近 N 条以外的<b>运行记录</b>（含产物）删掉；</li>
 *     <li>运行中/取消中的记录永不参与裁剪。</li>
 * </ul>
 * 纯函数：不碰数据库与磁盘，便于锁定「不该删的没删」这条数据安全契约。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public final class PipelineRunRetention {

    private PipelineRunRetention() {
    }

    /**
     * 裁剪计划
     */
    public static final class Plan {
        private final List<String> deleteRunIds = new ArrayList<>();
        private final List<String> trimArtifactRunIds = new ArrayList<>();

        public List<String> deleteRunIds() {
            return this.deleteRunIds;
        }

        public List<String> trimArtifactRunIds() {
            return this.trimArtifactRunIds;
        }

        public boolean isEmpty() {
            return this.deleteRunIds.isEmpty() && this.trimArtifactRunIds.isEmpty();
        }
    }

    /**
     * 计算裁剪计划
     *
     * @param runs    该流水线的全部运行记录（顺序无关）
     * @param options 流水线选项
     * @param now     当前时间（毫秒）
     * @return 计划（永不为 null）
     */
    public static Plan plan(List<PipelineRunModel> runs, PipelineOptions options, long now) {
        Plan plan = new Plan();
        if (runs == null || runs.isEmpty() || options == null || !options.hasRetention()) {
            return plan;
        }
        List<PipelineRunModel> finished = new ArrayList<>();
        for (PipelineRunModel run : runs) {
            if (run != null && !isRunning(run.getStatus())) {
                finished.add(run);
            }
        }
        // 最近的排前面：按运行号，其次按开始时间（运行号在同一条流水线内单调递增）
        finished.sort(Comparator.comparing((PipelineRunModel run) -> run.getRunNumber() == null ? 0 : run.getRunNumber())
            .thenComparing(run -> run.getStartTime() == null ? 0L : run.getStartTime())
            .reversed());

        Set<String> deleteIds = new HashSet<>();
        int keepDay = options.keepDay();
        long deadline = keepDay <= 0 ? 0L : now - keepDay * 24L * 60L * 60L * 1000L;
        for (PipelineRunModel run : finished) {
            if (deadline > 0 && run.getStartTime() != null && run.getStartTime() < deadline) {
                deleteIds.add(run.getId());
            }
        }
        int maxHistory = options.maxHistory();
        if (maxHistory > 0) {
            for (int i = maxHistory; i < finished.size(); i++) {
                deleteIds.add(finished.get(i).getId());
            }
        }
        int keepCount = options.keepCount();
        if (keepCount > 0) {
            for (int i = keepCount; i < finished.size(); i++) {
                String id = finished.get(i).getId();
                // 整条删除优先；否则只裁剪产物（记录与日志保留）
                if (!deleteIds.contains(id)) {
                    plan.trimArtifactRunIds.add(id);
                }
            }
        }
        plan.deleteRunIds.addAll(deleteIds);
        return plan;
    }

    /**
     * @param status 状态码
     * @return true 表示仍在执行（不参与裁剪）
     */
    private static boolean isRunning(Integer status) {
        if (status == null) {
            return false;
        }
        return status == BuildStatus.Ing.getCode()
            || status == BuildStatus.PubIng.getCode()
            || status == BuildStatus.WaitExec.getCode()
            || status == BuildStatus.CancelRequested.getCode();
    }
}
