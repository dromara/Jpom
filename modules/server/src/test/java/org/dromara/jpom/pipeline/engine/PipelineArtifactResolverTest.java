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

import cn.hutool.core.io.FileUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.Map;

/**
 * 重新发布的产物来源解析：只认「成功且非空」的阶段目录
 *
 * @author jpom
 * @since 2.11.16
 */
public class PipelineArtifactResolverTest {

    @Test
    public void shouldResolveOnlySuccessfulNonEmptyStages() {
        File dataDir = FileUtil.mkdir(new File(FileUtil.getTmpDir(), "pipeline-resolver-" + System.nanoTime()));
        try {
            PipelineArtifactStore store = new PipelineArtifactStore(dataDir);
            File ok = FileUtil.mkdir(FileUtil.file(store.runDir("p1", 3), "b1"));
            FileUtil.writeUtf8String("x", new File(ok, "a.jar"));
            FileUtil.mkdir(FileUtil.file(store.runDir("p1", 3), "b2")); // 成功但空目录
            String json = "[{\"stageId\":\"b1\",\"status\":\"SUCCESS\"},"
                + "{\"stageId\":\"b2\",\"status\":\"SUCCESS\"},"
                + "{\"stageId\":\"b3\",\"status\":\"FAILED\"}]";
            Map<String, File> map = PipelineArtifactResolver.resolve(store, "p1", 3, json);
            Assertions.assertEquals(1, map.size());
            Assertions.assertTrue(map.containsKey("b1"));
        } finally {
            FileUtil.del(dataDir);
        }
    }

    @Test
    public void shouldBeEmptyOnBadInput() {
        PipelineArtifactStore store = new PipelineArtifactStore(FileUtil.mkdir(new File(FileUtil.getTmpDir(), "pipeline-resolver-bad-" + System.nanoTime())));
        Assertions.assertTrue(PipelineArtifactResolver.resolve(store, "p1", 1, null).isEmpty());
        Assertions.assertTrue(PipelineArtifactResolver.resolve(store, "p1", 1, "{bad").isEmpty());
        Assertions.assertTrue(PipelineArtifactResolver.resolve(null, "p1", 1, "[]").isEmpty());
    }
}
