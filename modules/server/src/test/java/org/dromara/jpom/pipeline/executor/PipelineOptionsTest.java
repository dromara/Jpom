/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.executor;

import org.dromara.jpom.pipeline.model.PipelineOptions;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * 流水线运行选项测试
 * <p>
 * 关键契约：旧数据（optionsJson 为空）必须解析成「全部关闭」，否则升级后旧流水线会突然启用差异构建/保留策略。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public class PipelineOptionsTest {

    @Test
    public void shouldDefaultToAllDisabledWhenBlank() {
        PipelineOptions options = PipelineOptions.parse(null);
        Assertions.assertFalse(options.diffEnabled());
        Assertions.assertFalse(options.reuseWorkspace());
        Assertions.assertTrue(options.keepArtifact(), "默认保留产物，只有显式 false 才删除");
        Assertions.assertEquals(0, options.keepDay());
        Assertions.assertEquals(0, options.keepCount());
        Assertions.assertEquals(0, options.maxHistory());
        Assertions.assertFalse(options.hasRetention());
        Assertions.assertEquals("", options.cron());
    }

    @Test
    public void shouldDefaultWhenJsonInvalid() {
        PipelineOptions options = PipelineOptions.parse("{not-json");
        Assertions.assertFalse(options.diffEnabled());
        Assertions.assertFalse(options.hasRetention());
    }

    @Test
    public void shouldParseConfiguredValues() {
        PipelineOptions options = PipelineOptions.parse(
            "{\"checkRepositoryDiff\":true,\"diffIncludePath\":\"/modules/**\",\"autoBuildCron\":\" 0 0 2 * * ? \","
                + "\"cacheBuild\":true,\"saveBuildFile\":false,\"resultKeepDay\":7,\"resultKeepCount\":5,\"maxHistoryCount\":50}");
        Assertions.assertTrue(options.diffEnabled());
        Assertions.assertEquals("/modules/**", options.getDiffIncludePath());
        Assertions.assertTrue(options.reuseWorkspace());
        Assertions.assertFalse(options.keepArtifact());
        Assertions.assertEquals(7, options.keepDay());
        Assertions.assertEquals(5, options.keepCount());
        Assertions.assertEquals(50, options.maxHistory());
        Assertions.assertTrue(options.hasRetention());
        Assertions.assertEquals("0 0 2 * * ?", options.cron());
    }
}
