/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.model;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 阶段必填项校验测试
 * <p>
 * 锁住的契约：前端编辑页会阻止保存的配置，服务端也必须拒绝——否则接口能写入「打开编辑页一保存就被拒」的半成品数据，
 * 用户看到的就是「数据存不住」。每条规则都对应前端同名的行内提示。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public class PipelineStageValidatorTest {

    private PipelineStageDef stage(String id, PipelineStageType type) {
        PipelineStageDef stage = new PipelineStageDef();
        stage.setId(id);
        stage.setName("e2e-" + id);
        stage.setType(type);
        return stage;
    }

    private Map<String, Object> target(int method, String id) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("method", method);
        map.put("id", id);
        return map;
    }

    private void assertKey(String expected, Runnable action) {
        PipelineValidateException error = Assertions.assertThrows(PipelineValidateException.class, action::run);
        Assertions.assertEquals(expected, error.getKey());
    }

    @Test
    public void validBuildStagePasses() {
        PipelineStageDef stage = stage("build", PipelineStageType.BUILD);
        stage.getConfig().put("run", "mvn -B package");
        PipelineStageValidator.check(stage);
    }

    @Test
    public void stageNameRequired() {
        PipelineStageDef stage = stage("build", PipelineStageType.BUILD);
        stage.getConfig().put("run", "echo hi");
        stage.setName("  ");
        assertKey(PipelineStageValidator.KEY_NAME_REQUIRED, () -> PipelineStageValidator.check(stage));
    }

    @Test
    public void buildCommandRequired() {
        PipelineStageDef stage = stage("build", PipelineStageType.BUILD);
        assertKey(PipelineStageValidator.KEY_COMMAND_REQUIRED, () -> PipelineStageValidator.check(stage));
    }

    @Test
    public void commandStageCommandRequired() {
        PipelineStageDef stage = stage("cmd", PipelineStageType.COMMAND);
        stage.getConfig().put("run", "");
        assertKey(PipelineStageValidator.KEY_COMMAND_REQUIRED, () -> PipelineStageValidator.check(stage));
    }

    @Test
    public void nodeBuildRequiresNodeAndRepository() {
        PipelineStageDef stage = stage("build", PipelineStageType.BUILD);
        stage.getConfig().put("run", "mvn package");
        stage.getConfig().put("executor", "node");
        stage.getConfig().put("nodeId", "n1");
        assertKey(PipelineStageValidator.KEY_NODE_REQUIRED, () -> PipelineStageValidator.check(stage));
        // 补齐仓库后通过
        stage.getConfig().put("repoId", "r1");
        PipelineStageValidator.check(stage);
    }

    @Test
    public void containerBuildRequiresImage() {
        PipelineStageDef stage = stage("build", PipelineStageType.BUILD);
        stage.getConfig().put("run", "mvn package");
        stage.getConfig().put("executor", "container");
        assertKey(PipelineStageValidator.KEY_IMAGE_REQUIRED, () -> PipelineStageValidator.check(stage));
        stage.getConfig().put("image", "maven:3.9-eclipse-temurin-8");
        PipelineStageValidator.check(stage);
    }

    @Test
    public void releaseStageRequiresTargets() {
        PipelineStageDef stage = stage("release", PipelineStageType.RELEASE);
        assertKey(PipelineStageValidator.KEY_TARGET_REQUIRED, () -> PipelineStageValidator.check(stage));
        stage.getConfig().put("targets", new ArrayList<>());
        assertKey(PipelineStageValidator.KEY_TARGET_REQUIRED, () -> PipelineStageValidator.check(stage));
    }

    @Test
    public void releaseTargetMustReferenceAsset() {
        PipelineStageDef stage = stage("release", PipelineStageType.RELEASE);
        List<Map<String, Object>> targets = new ArrayList<>();
        // 项目发布必须给「节点:项目」，缺一段就发不出去
        targets.add(target(2, "node-only"));
        stage.getConfig().put("targets", targets);
        assertKey(PipelineStageValidator.KEY_TARGET_INVALID, () -> PipelineStageValidator.check(stage));
        targets.clear();
        // 节点分发没有目标 id
        targets.add(target(1, ""));
        assertKey(PipelineStageValidator.KEY_TARGET_INVALID, () -> PipelineStageValidator.check(stage));
        targets.clear();
        // 未支持的发布方式码
        targets.add(target(99, "x"));
        assertKey(PipelineStageValidator.KEY_TARGET_INVALID, () -> PipelineStageValidator.check(stage));
    }

    @Test
    public void releaseTargetsWithoutAssetAreValid() {
        PipelineStageDef stage = stage("release", PipelineStageType.RELEASE);
        stage.getConfig().put("targets", Arrays.asList(
            target(4, ""),
            target(5, ""),
            target(8, ""),
            target(1, "dispatch-1"),
            target(2, "node1:project1"),
            target(3, "ssh1,ssh2"),
            target(6, "ftp1"),
            target(7, "sshproject1")
        ));
        PipelineStageValidator.check(stage);
    }

    @Test
    public void commandStagePassesWithoutOutputs() {
        // 命令阶段不产出产物：只要求命令，不要求 outputs
        PipelineStageDef stage = stage("cmd", PipelineStageType.COMMAND);
        stage.getConfig().put("run", "mvn -B test");
        PipelineStageValidator.check(stage);
    }

    @Test
    public void approvalStageRejected() {
        PipelineStageDef stage = stage("approval", PipelineStageType.APPROVAL);
        PipelineValidateException error = Assertions.assertThrows(PipelineValidateException.class,
            () -> PipelineStageValidator.check(stage));
        Assertions.assertEquals("i18n.pipeline_stage_approval_unsupported.7c03", error.getKey());
        Assertions.assertTrue(error.getDetail().contains("approval"), "错误信息必须能定位到阶段：" + error.getDetail());
    }

    @Test
    public void notifyStageRequiresScript() {
        PipelineStageDef stage = stage("notify", PipelineStageType.NOTIFY);
        assertKey(PipelineStageValidator.KEY_NOTIFY_REQUIRED, () -> PipelineStageValidator.check(stage));
        stage.getConfig().put("scripts", Arrays.asList("s1"));
        PipelineStageValidator.check(stage);
    }

    @Test
    public void detailCarriesStageIdentity() {
        PipelineStageDef stage = stage("e2e-notify", PipelineStageType.NOTIFY);
        PipelineValidateException error = Assertions.assertThrows(PipelineValidateException.class,
            () -> PipelineStageValidator.check(stage));
        Assertions.assertTrue(error.getDetail().contains("e2e-notify"), "错误信息必须能定位到阶段：" + error.getDetail());
    }

    @Test
    public void containerBuildRejectsImageInjection() {
        PipelineStageDef stage = stage("build", PipelineStageType.BUILD);
        stage.getConfig().put("run", "mvn package");
        stage.getConfig().put("executor", "container");
        stage.getConfig().put("image", "maven:3.9\nhostConfig:\n  privileged: true");
        assertKey(PipelineStageValidator.KEY_IMAGE_INVALID, () -> PipelineStageValidator.check(stage));
        stage.getConfig().put("image", "maven:3.9\n  binds:\n    - /etc:/host");
        assertKey(PipelineStageValidator.KEY_IMAGE_INVALID, () -> PipelineStageValidator.check(stage));
        stage.getConfig().put("image", "maven:3.9 image");
        assertKey(PipelineStageValidator.KEY_IMAGE_INVALID, () -> PipelineStageValidator.check(stage));
    }

    @Test
    public void containerBuildRejectsInjectionWithMixedCaseExecutor() {
        PipelineStageDef stage = stage("build", PipelineStageType.BUILD);
        stage.getConfig().put("run", "mvn package");
        stage.getConfig().put("executor", "Container");
        stage.getConfig().put("image", "maven:3.9\nhostConfig:\n  privileged: true");
        assertKey(PipelineStageValidator.KEY_IMAGE_INVALID, () -> PipelineStageValidator.check(stage));
    }

    @Test
    public void containerBuildAcceptsValidImageReferences() {
        PipelineStageDef stage = stage("build", PipelineStageType.BUILD);
        stage.getConfig().put("run", "mvn package");
        stage.getConfig().put("executor", "container");
        for (String image : Arrays.asList("maven:3.9-eclipse-temurin-8", "registry.example.com:5000/library/maven:3.9", "my.Tag_v1")) {
            stage.getConfig().put("image", image);
            PipelineStageValidator.check(stage);
        }
    }
}
