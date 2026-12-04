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

import cn.hutool.core.io.FileUtil;
import org.dromara.jpom.pipeline.engine.PipelineContext;
import org.dromara.jpom.pipeline.model.PipelineDefinition;
import org.dromara.jpom.pipeline.model.PipelineInfoModel;
import org.dromara.jpom.pipeline.model.PipelineSource;
import org.dromara.jpom.pipeline.model.PipelineStageDef;
import org.dromara.jpom.pipeline.model.PipelineStageType;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 运行变量解析测试
 * <p>
 * 锁住三条契约：
 * 1) 工作空间环境变量必须进入运行变量（否则流水线静默丢用户的变量）；
 * 2) 在线构建脚本引用的 {@code BUILD_*} 必须存在（否则存量脚本迁移即失败）；
 * 3) 附加 .env 文件缺失必须失败，而不是静默少变量。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public class PipelineVariableResolverTest {

    private PipelineVariableResolver resolver(Map<String, String> workspaceEnv) {
        return new PipelineVariableResolver(null) {
            @Override
            protected Map<String, String> workspaceEnv(String workspaceId) {
                return workspaceEnv;
            }
        };
    }

    private PipelineContext context(File workspaceDir, int runNumber) {
        PipelineContext context = new PipelineContext();
        context.setPipelineId("p1");
        context.setPipelineName("演示流水线");
        context.setWorkspaceId("w1");
        context.setRunNumber(runNumber);
        context.setWorkspaceDir(workspaceDir);
        return context;
    }

    @Test
    public void shouldInjectWorkspaceEnvAndBuildAliases() {
        File dir = FileUtil.mkdir(new File(FileUtil.getTmpDir(), "pipeline-var-" + System.nanoTime()));
        try {
            Map<String, String> wsEnv = new LinkedHashMap<>();
            wsEnv.put("MAVEN_OPTS", "-Xmx1g");
            wsEnv.put("PIPELINE_ID", "workspace-should-be-overridden");
            PipelineDefinition definition = new PipelineDefinition();
            PipelineSource source = new PipelineSource();
            source.setId("backend");
            source.setMount("backend");
            source.setRef("branch:dev");
            definition.setSources(Arrays.asList(source));
            PipelineStageDef stage = new PipelineStageDef();
            stage.setId("b1");
            stage.setType(PipelineStageType.BUILD);
            stage.getConfig().put("outputs", Arrays.asList("target/*.jar", "dist/**"));
            definition.setStages(Arrays.asList(stage));

            PipelineContext context = this.context(dir, 7);
            PipelineInfoModel item = new PipelineInfoModel();
            item.setId("p1");
            item.setName("演示流水线");
            item.setWorkspaceId("w1");

            this.resolver(wsEnv).inject(context, item, definition);
            Map<String, String> vars = context.getVariables();

            Assertions.assertEquals("-Xmx1g", vars.get("MAVEN_OPTS"), "工作空间变量必须注入");
            Assertions.assertEquals("p1", vars.get("PIPELINE_ID"), "流水线内置变量优先于工作空间同名变量");
            Assertions.assertEquals("7", vars.get("BUILD_NUMBER_ID"));
            Assertions.assertEquals("p1", vars.get("BUILD_ID"));
            Assertions.assertEquals("演示流水线", vars.get("BUILD_NAME"));
            Assertions.assertEquals("dev", vars.get("BUILD_CONFIG_BRANCH_NAME"));
            Assertions.assertTrue(vars.get("BUILD_SOURCE_FILE").endsWith("backend"),
                "BUILD_SOURCE_FILE 应指向第一个源目录");
            Assertions.assertEquals("target/*.jar,dist/**", vars.get("BUILD_ORIGINAL_RESULT_DIR_FILE"));
        } finally {
            FileUtil.del(dir);
        }
    }

    @Test
    public void shouldReadAttachEnvFile() {
        File dir = FileUtil.mkdir(new File(FileUtil.getTmpDir(), "pipeline-env-" + System.nanoTime()));
        try {
            FileUtil.writeUtf8String("# 注释\nexport FOO=bar\nBAZ=qux\n", new File(dir, ".env"));
            Map<String, String> env = this.resolver(new LinkedHashMap<>()).resolveAttachEnv(dir, ".env", null);
            Assertions.assertEquals("bar", env.get("FOO"));
            Assertions.assertEquals("qux", env.get("BAZ"));
        } finally {
            FileUtil.del(dir);
        }
    }

    @Test
    public void shouldFailWhenAttachEnvMissing() {
        File dir = FileUtil.mkdir(new File(FileUtil.getTmpDir(), "pipeline-env-miss-" + System.nanoTime()));
        try {
            IllegalArgumentException error = Assertions.assertThrows(IllegalArgumentException.class,
                () -> this.resolver(new LinkedHashMap<>()).resolveAttachEnv(dir, ".env.none", null));
            Assertions.assertTrue(error.getMessage().contains(".env.none"));
        } finally {
            FileUtil.del(dir);
        }
    }

    @Test
    public void shouldBeEmptyWhenAttachEnvBlank() {
        Assertions.assertTrue(this.resolver(new LinkedHashMap<>()).resolveAttachEnv(null, "", null).isEmpty());
    }
}
