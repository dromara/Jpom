/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.yaml;

import com.alibaba.fastjson2.JSON;
import org.dromara.jpom.pipeline.hook.PipelineHookDef;
import org.dromara.jpom.pipeline.model.PipelineOptions;
import org.dromara.jpom.pipeline.model.PipelineSource;
import org.dromara.jpom.pipeline.model.PipelineStageDef;
import org.dromara.jpom.pipeline.model.PipelineStageType;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 流水线 YAML 读写测试
 * <p>
 * 守三件事：①平铺键按类型与别名正确落到 {@code config}；②生成的文本能原样读回来（导出/导入是同一套表）；
 * ③写错误配置时给得出行列与路径，而不是静默忽略。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public class PipelineYamlCodecTest {

    @Test
    public void parseBuildStage() {
        String yaml = "version: 1\n"
            + "sources:\n"
            + "  - id: web\n"
            + "    repo: repo-1\n"
            + "    ref: branch:master\n"
            + "    cloneDepth: 2\n"
            + "stages:\n"
            + "  - id: build\n"
            + "    name: 构建\n"
            + "    type: build\n"
            + "    cwd: web\n"
            + "    run: mvn -DskipTests package\n"
            + "    outputs:\n"
            + "      - target/*.jar\n";
        PipelineYamlDocument document = PipelineYamlCodec.parse(yaml);
        Assertions.assertEquals(1, document.getSources().size());
        PipelineSource source = document.getSources().get(0);
        Assertions.assertEquals("web", source.getId());
        Assertions.assertEquals("repo-1", source.getRepoId());
        Assertions.assertEquals(Integer.valueOf(2), source.getCloneDepth());
        PipelineStageDef stage = document.getStages().get(0);
        Assertions.assertEquals(PipelineStageType.BUILD, stage.getType());
        Assertions.assertEquals("mvn -DskipTests package", stage.getConfig().get("run"));
        Assertions.assertEquals("web", stage.getConfig().get("cwd"));
        Assertions.assertEquals(Arrays.asList("target/*.jar"), stage.getConfig().get("outputs"));
    }

    @Test
    public void identifierKeepsRawText() {
        // 0012 若按数字解析会变成 10（八进制），标识字段必须保留原始文本
        String yaml = "stages:\n"
            + "  - id: '0012'\n"
            + "    name: build\n"
            + "    type: build\n"
            + "    run: echo hi\n"
            + "    nodeId: 0012\n";
        PipelineYamlDocument document = PipelineYamlCodec.parse(yaml);
        Assertions.assertEquals("0012", document.getStages().get(0).getId());
        Assertions.assertEquals("0012", document.getStages().get(0).getConfig().get("nodeId"));
    }

    @Test
    public void multilineRunKeepsText() {
        String yaml = "stages:\n"
            + "  - id: build\n"
            + "    name: build\n"
            + "    type: build\n"
            + "    run: |\n"
            + "      echo one\n"
            + "      echo two\n";
        PipelineYamlDocument document = PipelineYamlCodec.parse(yaml);
        Assertions.assertEquals("echo one\necho two\n", document.getStages().get(0).getConfig().get("run"));
    }

    @Test
    public void unknownKeyReportsPathAndLine() {
        String yaml = "stages:\n"
            + "  - id: build\n"
            + "    name: build\n"
            + "    type: build\n"
            + "    wrong: 1\n";
        PipelineYamlException error = Assertions.assertThrows(PipelineYamlException.class, () -> PipelineYamlCodec.parse(yaml));
        Assertions.assertEquals("i18n.pipeline_yaml_unknown_key.7d04", error.getKey());
        Assertions.assertTrue(error.getLine() > 0, "必须给出行号");
        Assertions.assertEquals("stages[0].wrong", error.getPath());
    }

    @Test
    public void valueTypeIsChecked() {
        String yaml = "stages:\n"
            + "  - id: build\n"
            + "    name: build\n"
            + "    type: build\n"
            + "    run: echo hi\n"
            + "    enabled: maybe\n";
        PipelineYamlException error = Assertions.assertThrows(PipelineYamlException.class, () -> PipelineYamlCodec.parse(yaml));
        Assertions.assertEquals("i18n.pipeline_yaml_value_type.7d06", error.getKey());
    }

    @Test
    public void emptyOrBrokenTextIsRejected() {
        Assertions.assertThrows(PipelineYamlException.class, () -> PipelineYamlCodec.parse("   "));
        Assertions.assertThrows(PipelineYamlException.class, () -> PipelineYamlCodec.parse("- a\n- b\n"));
        PipelineYamlException error = Assertions.assertThrows(PipelineYamlException.class,
            () -> PipelineYamlCodec.parse("stages:\n  - id: a\n    type: build\n   bad indent\n"));
        Assertions.assertEquals("i18n.pipeline_yaml_syntax_error.7d02", error.getKey());
    }

    @Test
    public void releaseTargetsAndConfigEscapeHatch() {
        String yaml = "stages:\n"
            + "  - id: build\n"
            + "    name: build\n"
            + "    type: build\n"
            + "    run: echo hi\n"
            + "  - id: release\n"
            + "    name: release\n"
            + "    type: release\n"
            + "    from: build\n"
            + "    parallel: true\n"
            + "    targets:\n"
            + "      - method: 2\n"
            + "        id: node1:project1\n"
            + "        afterOpt: 1\n"
            + "        releaseCommand: echo done\n"
            + "        clearOld: yes\n"
            + "    config:\n"
            + "      customFlag: keep\n";
        PipelineYamlDocument document = PipelineYamlCodec.parse(yaml);
        PipelineStageDef release = document.getStages().get(1);
        Assertions.assertEquals(Boolean.TRUE, release.getConfig().get("parallel"));
        Assertions.assertEquals("keep", release.getConfig().get("customFlag"));
        Object targets = release.getConfig().get("targets");
        Assertions.assertTrue(targets instanceof List);
        Map<?, ?> target = (Map<?, ?>) ((List<?>) targets).get(0);
        Assertions.assertEquals(2, ((Number) target.get("method")).intValue());
        Assertions.assertEquals("node1:project1", target.get("id"));
        Map<?, ?> extra = (Map<?, ?>) target.get("extra");
        Assertions.assertEquals(1, ((Number) extra.get("afterOpt")).intValue());
        Assertions.assertEquals(Boolean.TRUE, extra.get("clearOld"));
        Assertions.assertEquals("echo done", extra.get("releaseCommand"));
        // 发布阶段的 failFast 与阶段策略是同一个开关：没写就是默认 true，两处都要能读到
        Assertions.assertEquals(Boolean.TRUE, release.getConfig().get("failFast"));
    }

    @Test
    public void dumpThenParseIsStable() {
        PipelineYamlDocument original = sampleDocument();
        String first = PipelineYamlCodec.dump(original, "演示流水线");
        PipelineYamlDocument parsed = PipelineYamlCodec.parse(first);
        String second = PipelineYamlCodec.dump(parsed, "演示流水线");
        Assertions.assertEquals(first, second, "导出/导入必须自洽（同一张键表）");

        // 定义层面也要一致：JSON 是存储真源，YAML 往返后不能变形
        // 键顺序不参与判定（配置是 Map，顺序只是书写习惯），这里按字段排序后比较
        Assertions.assertEquals(canonical(original.definition().getStages()), canonical(parsed.definition().getStages()));
        Assertions.assertEquals(canonical(original.getSources()), canonical(parsed.getSources()));
        Assertions.assertEquals(canonical(original.getHooks()), canonical(parsed.getHooks()));
        Assertions.assertEquals(canonical(original.getOptions()), canonical(parsed.getOptions()));
    }

    private static Object canonical(Object value) {
        // 转成 JSON 树再比：Map/HashMap 的字段顺序不参与相等判定，列表顺序仍然参与
        return JSON.parse(JSON.toJSONString(value));
    }

    @Test
    public void dumpKeepsScriptAsLiteralBlock() {
        PipelineYamlDocument document = sampleDocument();
        String yaml = PipelineYamlCodec.dump(document, null);
        Assertions.assertTrue(yaml.contains("run: |-"), "多行命令输出为字面量块，便于阅读与 Review");
    }

    @Test
    public void aliasesAreAccepted() {
        String yaml = "sources:\n"
            + "  - id: web\n"
            + "    repoId: repo-1\n"
            + "stages:\n"
            + "  - id: build\n"
            + "    name: build\n"
            + "    type: BUILD\n"
            + "    run: echo hi\n"
            + "options:\n"
            + "  cron: '0 0 2 * * ?'\n";
        PipelineYamlDocument document = PipelineYamlCodec.parse(yaml);
        Assertions.assertEquals("repo-1", document.getSources().get(0).getRepoId());
        Assertions.assertEquals(PipelineStageType.BUILD, document.getStages().get(0).getType());
        Assertions.assertEquals("0 0 2 * * ?", document.getOptions().getAutoBuildCron());
    }

    private PipelineYamlDocument sampleDocument() {
        PipelineYamlDocument document = new PipelineYamlDocument();
        PipelineSource source = new PipelineSource();
        source.setId("web");
        source.setRepoId("repo-1");
        source.setRef("branch:master");
        source.setMount("web");
        source.setCloneDepth(1);
        document.setSources(new ArrayList<>(Arrays.asList(source)));

        PipelineStageDef build = new PipelineStageDef();
        build.setId("build");
        build.setName("构建");
        build.setType(PipelineStageType.BUILD);
        Map<String, Object> buildConfig = new LinkedHashMap<>();
        buildConfig.put("executor", "local");
        buildConfig.put("cwd", "web");
        buildConfig.put("run", "echo one\necho two");
        buildConfig.put("outputs", new ArrayList<>(Arrays.asList("target/*.jar")));
        buildConfig.put("env", "JAVA_HOME=/opt/jdk8");
        build.setConfig(buildConfig);

        PipelineStageDef release = new PipelineStageDef();
        release.setId("release");
        release.setName("发布");
        release.setType(PipelineStageType.RELEASE);
        Map<String, Object> releaseConfig = new LinkedHashMap<>();
        releaseConfig.put("from", "build");
        releaseConfig.put("parallel", Boolean.TRUE);
        releaseConfig.put("failFast", Boolean.FALSE);
        Map<String, Object> target = new LinkedHashMap<>();
        target.put("method", 1);
        target.put("id", "ssh-1");
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("releasePath", "/opt/app");
        extra.put("afterOpt", 2);
        target.put("extra", extra);
        releaseConfig.put("targets", new ArrayList<>(Arrays.asList(target)));
        release.setConfig(releaseConfig);
        release.setFailFast(Boolean.FALSE);

        PipelineStageDef notify = new PipelineStageDef();
        notify.setId("notify");
        notify.setName("通知");
        notify.setType(PipelineStageType.NOTIFY);
        Map<String, Object> notifyConfig = new LinkedHashMap<>();
        notifyConfig.put("scripts", new ArrayList<>(Arrays.asList("script-1")));
        notifyConfig.put("event", "run_finished");
        notify.setConfig(notifyConfig);

        document.setStages(new ArrayList<>(Arrays.asList(build, release, notify)));

        PipelineHookDef hook = new PipelineHookDef();
        hook.setType("webhook");
        hook.setEvents(new ArrayList<>(Arrays.asList("run_success")));
        hook.setUrl("https://example.com/hook");
        hook.setMethod("POST");
        hook.setBodyType("json");
        document.setHooks(new ArrayList<>(Arrays.asList(hook)));

        PipelineOptions options = new PipelineOptions();
        options.setAutoBuildCron("0 0 2 * * ?");
        options.setCacheBuild(Boolean.TRUE);
        options.setSaveBuildFile(Boolean.FALSE);
        options.setResultKeepDay(7);
        document.setOptions(options);
        return document;
    }
}
