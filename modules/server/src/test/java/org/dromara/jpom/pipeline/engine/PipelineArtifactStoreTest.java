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
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.File;

/**
 * 产物目录收口点测试：打包、无产物返回 null、删除只影响目标运行
 *
 * @author jpom
 * @since 2.11.16
 */
public class PipelineArtifactStoreTest {

    @Test
    public void shouldPackAndDeleteScopedArtifact() {
        File dataDir = FileUtil.mkdir(new File(FileUtil.getTmpDir(), "pipeline-artifact-" + System.nanoTime()));
        try {
            File stageDir = FileUtil.mkdir(FileUtil.file(dataDir, "pipeline", "artifacts", "p1", "1", "b1"));
            FileUtil.writeUtf8String("hello", new File(stageDir, "a.jar"));
            File other = FileUtil.mkdir(FileUtil.file(dataDir, "pipeline", "artifacts", "p1", "2", "b1"));
            FileUtil.writeUtf8String("keep", new File(other, "b.jar"));

            PipelineArtifactStore store = new PipelineArtifactStore(dataDir);
            File zip = store.pack("p1", 1, "b1");
            Assertions.assertNotNull(zip);
            Assertions.assertTrue(zip.length() > 0);

            Assertions.assertNull(store.pack("p1", 9, "b1"), "没有产物的运行必须返回 null（调用方给 404）");
            Assertions.assertNull(store.pack("p1", 1, "nope"));

            Assertions.assertEquals(1, store.stageDirs("p1", 1).size());
            Assertions.assertTrue(store.deleteRun("p1", 1));
            Assertions.assertFalse(FileUtil.exist(stageDir));
            Assertions.assertTrue(FileUtil.exist(other), "删除一次运行不得影响其它运行");
        } finally {
            FileUtil.del(dataDir);
        }
    }

    @Test
    public void shouldRejectTraversalSegment() {
        File dataDir = FileUtil.mkdir(new File(FileUtil.getTmpDir(), "pipeline-artifact-safe-" + System.nanoTime()));
        try {
            PipelineArtifactStore store = new PipelineArtifactStore(dataDir);
            Assertions.assertThrows(IllegalArgumentException.class, () -> store.pack("../x", 1, null));
        } finally {
            FileUtil.del(dataDir);
        }
    }
}
