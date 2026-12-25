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

import cn.hutool.core.exceptions.ValidateException;
import org.dromara.jpom.build.DockerYmlDsl;
import org.dromara.jpom.func.assets.server.MachineDockerServer;
import org.dromara.jpom.service.docker.DockerInfoService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 流水线容器构建 DSL 构造安全测试
 * <p>
 * image 必须满足 fromTag 白名单；DSL 结构化构造后只包含 runsOn/fromTag/steps，
 * 不能再通过换行把 hostConfig/binds/copy 等顶层字段注入进去。
 */
class PipelineContainerBuildRunnerSecurityTest {

    @Test
    void buildDslRejectsImageInjectionPayload() {
        String payload = "maven:3.9\nhostConfig:\n  privileged: true\nbinds:\n  - /:/host\ncopy:\n  - /etc/passwd:/host/passwd:true";
        Assertions.assertThrows(ValidateException.class, () -> PipelineContainerBuildRunner.buildDsl(payload, "id"));
    }

    @Test
    void buildDslCarriesOnlyStructuredFields() {
        DockerYmlDsl dsl = PipelineContainerBuildRunner.buildDsl("maven:3.9-eclipse-temurin-8", "mvn -B package\nls -l");
        Assertions.assertEquals("ubuntu-latest", dsl.getRunsOn());
        Assertions.assertEquals("maven:3.9-eclipse-temurin-8", dsl.getFromTag());
        Assertions.assertNull(dsl.getHostConfig());
        Assertions.assertNull(dsl.getBinds());
        Assertions.assertNull(dsl.getCopy());
        Assertions.assertNull(dsl.getEnv());
        List<Map<String, Object>> steps = dsl.getSteps();
        Assertions.assertEquals(1, steps.size());
        Assertions.assertEquals("mvn -B package\nls -l", steps.get(0).get("run"));
    }

    @Test
    void runRejectsInjectedImageBeforeDockerLookup() {
        DockerInfoService dockerInfoService = Mockito.mock(DockerInfoService.class);
        MachineDockerServer machineDockerServer = Mockito.mock(MachineDockerServer.class);
        PipelineContainerBuildRunner runner = new PipelineContainerBuildRunner(dockerInfoService, machineDockerServer);
        String payload = "maven:3.9\nhostConfig:\n  privileged: true";
        Assertions.assertThrows(ValidateException.class,
            () -> runner.run("WS-A", payload, new File("."), "id", new File("."), new HashMap<>(), line -> {
            }, null));
        Mockito.verifyNoInteractions(dockerInfoService, machineDockerServer);
    }
}
