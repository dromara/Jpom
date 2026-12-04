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
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 保留策略测试：默认全关、运行中不删、只裁自己的历史
 *
 * @author jpom
 * @since 2.11.16
 */
public class PipelineRunRetentionTest {

    private static final long DAY = 24L * 60L * 60L * 1000L;

    private PipelineRunModel run(String id, int number, long start, int status) {
        PipelineRunModel run = new PipelineRunModel();
        run.setId(id);
        run.setRunNumber(number);
        run.setStartTime(start);
        run.setStatus(status);
        return run;
    }

    private List<PipelineRunModel> runs() {
        List<PipelineRunModel> list = new ArrayList<>();
        list.add(run("r5", 5, 5 * DAY, BuildStatus.Success.getCode()));
        list.add(run("r4", 4, 4 * DAY, BuildStatus.Success.getCode()));
        list.add(run("r3", 3, 3 * DAY, BuildStatus.Success.getCode()));
        list.add(run("r2", 2, 2 * DAY, BuildStatus.Error.getCode()));
        list.add(run("r1", 1, 1 * DAY, BuildStatus.Success.getCode()));
        return list;
    }

    @Test
    public void shouldDoNothingWhenDisabled() {
        PipelineRunRetention.Plan plan = PipelineRunRetention.plan(runs(), new PipelineOptions(), 20 * DAY);
        Assertions.assertTrue(plan.isEmpty(), "默认全关：一条都不许删");
    }

    @Test
    public void shouldKeepNewestByCount() {
        PipelineOptions options = new PipelineOptions();
        options.setResultKeepCount(2);
        PipelineRunRetention.Plan plan = PipelineRunRetention.plan(runs(), options, 20 * DAY);
        Assertions.assertTrue(plan.deleteRunIds().isEmpty());
        Assertions.assertEquals(3, plan.trimArtifactRunIds().size(), "只裁产物，记录保留");
        Assertions.assertTrue(plan.trimArtifactRunIds().contains("r3"));
    }

    @Test
    public void shouldDeleteOldRunsByDay() {
        PipelineOptions options = new PipelineOptions();
        options.setResultKeepDay(3);
        PipelineRunRetention.Plan plan = PipelineRunRetention.plan(runs(), options, 6 * DAY);
        Assertions.assertEquals(2, plan.deleteRunIds().size(), "超过 3 天的 r1/r2 应整条删除");
        Assertions.assertTrue(plan.deleteRunIds().contains("r1"));
        Assertions.assertTrue(plan.deleteRunIds().contains("r2"));
        Assertions.assertFalse(plan.deleteRunIds().contains("r3"), "恰好等于保留期的记录不删（边界）");
        Assertions.assertFalse(plan.deleteRunIds().contains("r5"));
    }

    @Test
    public void shouldCapHistory() {
        PipelineOptions options = new PipelineOptions();
        options.setMaxHistoryCount(3);
        PipelineRunRetention.Plan plan = PipelineRunRetention.plan(runs(), options, 20 * DAY);
        Assertions.assertEquals(2, plan.deleteRunIds().size());
        Assertions.assertTrue(plan.deleteRunIds().contains("r1"));
        Assertions.assertTrue(plan.deleteRunIds().contains("r2"));
    }

    @Test
    public void shouldNeverDeleteRunning() {
        List<PipelineRunModel> list = runs();
        list.add(run("r9", 9, 1 * DAY, BuildStatus.Ing.getCode()));
        PipelineOptions options = new PipelineOptions();
        options.setMaxHistoryCount(1);
        PipelineRunRetention.Plan plan = PipelineRunRetention.plan(list, options, 20 * DAY);
        Assertions.assertFalse(plan.deleteRunIds().contains("r9"), "运行中的记录不参与裁剪");
    }
}
