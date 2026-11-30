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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * 运行模式测试：重新发布不拉源、不构建；完整运行不受影响
 *
 * @author jpom
 * @since 2.11.16
 */
public class PipelineRunModeTest {

    @Test
    public void fullShouldSyncAndBuild() {
        PipelineRunMode mode = PipelineRunMode.FULL;
        Assertions.assertTrue(mode.syncSources());
        Assertions.assertTrue(mode.runBuildStages());
    }

    @Test
    public void reReleaseShouldSkipSyncAndBuild() {
        PipelineRunMode mode = PipelineRunMode.RE_RELEASE;
        Assertions.assertFalse(mode.syncSources());
        Assertions.assertFalse(mode.runBuildStages());
    }

    @Test
    public void shouldInferModeFromReReleaseFrom() {
        Assertions.assertEquals(PipelineRunMode.RE_RELEASE, PipelineRunMode.of(3, "run-1"));
        Assertions.assertEquals(PipelineRunMode.FULL, PipelineRunMode.of(3, null));
        Assertions.assertEquals(PipelineRunMode.FULL, PipelineRunMode.of(3, ""));
        Assertions.assertEquals(PipelineRunMode.FULL, PipelineRunMode.of(0, null));
    }
}
