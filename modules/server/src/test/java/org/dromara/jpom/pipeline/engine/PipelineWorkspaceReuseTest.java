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
import org.dromara.jpom.pipeline.model.PipelineSource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.File;

/**
 * 工作区复用（cacheBuild）路径契约：同一流水线固定目录、不同运行互不影响、越级拒绝
 *
 * @author jpom
 * @since 2.11.16
 */
public class PipelineWorkspaceReuseTest {

    private PipelineSource source(String id, String mount) {
        PipelineSource source = new PipelineSource();
        source.setId(id);
        source.setMount(mount);
        return source;
    }

    @Test
    public void shouldReuseFixedDirWhenEnabled() {
        File dataDir = FileUtil.mkdir(new File(FileUtil.getTmpDir(), "pipeline-ws-reuse-" + System.nanoTime()));
        try {
            PipelineWorkspace workspace = new PipelineWorkspace(dataDir);
            File first = workspace.workspace("p1", 1, true);
            File second = workspace.workspace("p1", 2, true);
            Assertions.assertEquals(first, second, "cacheBuild=true 时两次运行必须落在同一目录");
            Assertions.assertNotEquals(workspace.workspace("p1", 1, false), workspace.workspace("p1", 2, false),
                "未开启时每次运行独立目录");
            Assertions.assertEquals(first, workspace.mountDir("p1", 5, this.source("srv", ""), true));
            Assertions.assertTrue(workspace.mountDir("p1", 5, this.source("srv", "srv"), true)
                .getAbsolutePath().startsWith(first.getAbsolutePath()));
        } finally {
            FileUtil.del(dataDir);
        }
    }

    @Test
    public void shouldRejectTraversalInReuseMode() {
        File dataDir = FileUtil.mkdir(new File(FileUtil.getTmpDir(), "pipeline-ws-reuse-bad-" + System.nanoTime()));
        try {
            PipelineWorkspace workspace = new PipelineWorkspace(dataDir);
            Assertions.assertThrows(IllegalArgumentException.class,
                () -> workspace.mountDir("p1", 1, this.source("srv", "../escape"), true));
        } finally {
            FileUtil.del(dataDir);
        }
    }
}
