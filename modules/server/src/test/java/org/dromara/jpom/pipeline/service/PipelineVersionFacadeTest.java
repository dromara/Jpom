/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.service;

import org.dromara.jpom.model.log.BuildHistoryLog;
import org.dromara.jpom.pipeline.model.PipelineInfoModel;
import org.dromara.jpom.pipeline.model.PipelineRunModel;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * 版本快照合成键测试：流水线 id 当构建 id、运行号当构建编号，且只认支持快照的发布方式
 *
 * @author jpom
 * @since 2.11.16
 */
public class PipelineVersionFacadeTest {

    private PipelineVersionFacade facade() {
        return new PipelineVersionFacade(null, null);
    }

    private PipelineInfoModel pipeline(String stagesJson) {
        PipelineInfoModel item = new PipelineInfoModel();
        item.setId("p1");
        item.setName("演示流水线");
        item.setWorkspaceId("w1");
        item.setStagesJson(stagesJson);
        return item;
    }

    private PipelineRunModel run(int number) {
        PipelineRunModel run = new PipelineRunModel();
        run.setPipelineId("p1");
        run.setRunNumber(number);
        return run;
    }

    @Test
    public void shouldMapPipelineRunToBuildKey() {
        String stages = "[{\"id\":\"b1\",\"type\":\"BUILD\",\"config\":{}},"
            + "{\"id\":\"r1\",\"type\":\"RELEASE\",\"config\":{\"targets\":[{\"method\":7,"
            + "\"extra\":{\"releasePath\":\"/app\"}}]}}]";
        BuildHistoryLog log = this.facade().synthetic(this.pipeline(stages), this.run(9));
        Assertions.assertNotNull(log);
        Assertions.assertEquals("p1", log.getBuildDataId());
        Assertions.assertEquals(9, log.getBuildNumberId());
        Assertions.assertEquals(7, log.getReleaseMethod());
        Assertions.assertTrue(log.getExtraData().contains("/app"), "发布目标 extra 必须原样带上（版本落点靠它）");
    }

    @Test
    public void shouldReturnNullWhenNoSnapshotTarget() {
        // 发布方式 0 = 不发布，不产生版本快照
        String stages = "[{\"id\":\"r1\",\"type\":\"RELEASE\",\"config\":{\"targets\":[{\"method\":0}]}}]";
        Assertions.assertNull(this.facade().synthetic(this.pipeline(stages), this.run(1)));
    }

    @Test
    public void shouldReturnNullOnEmptyStages() {
        Assertions.assertNull(this.facade().synthetic(this.pipeline("[]"), this.run(1)));
    }
}
