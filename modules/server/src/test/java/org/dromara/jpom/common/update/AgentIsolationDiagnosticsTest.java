/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.common.update;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * {@link AgentIsolationDiagnostics} 行为级单测
 *
 * <p>守卫的是「升级 A 把 B 打掉」这类连带风险必须能被提前看见：两个插件端落在同一台主机的同一个
 * systemd 单元时，双方都要被告知对端是谁；而不同主机上的同名单元、同一主机的不同单元、
 * 以及老版本插件端（未上报）都不允许报警——误报会让这个提示立刻变成噪音。</p>
 */
class AgentIsolationDiagnosticsTest {

    private static final String TEMPLATE = "self={} peers={} unit={}";

    private static AgentIsolationDiagnostics.Fact fact(String id, String name, String hostId, String unit) {
        return new AgentIsolationDiagnostics.Fact(id, name, hostId, unit);
    }

    @Test
    void sameHostSameUnitShouldWarnBothSides() {
        List<AgentIsolationDiagnostics.Fact> facts = Arrays.asList(
            fact("m1", "local", "host-a", "jpom-agent.service"),
            fact("m2", "local-go", "host-a", "jpom-agent.service"));
        Map<String, AgentIsolationDiagnostics.SharedUnit> warnings = AgentIsolationDiagnostics.analyze(facts);
        Assertions.assertEquals(2, warnings.size());
        Assertions.assertEquals(Collections.singletonList("local-go"), warnings.get("m1").getPeers());
        Assertions.assertEquals(Collections.singletonList("local"), warnings.get("m2").getPeers());
        Assertions.assertEquals("jpom-agent.service", warnings.get("m1").getUnit());
        Assertions.assertEquals(AgentIsolationDiagnostics.CODE_SHARED_UNIT, warnings.get("m1").getCode());
    }

    @Test
    void sameUnitOnDifferentHostShouldNotWarn() {
        // 不同机器上的单元名天然相同（都叫 jpom-agent.service），靠 hostId 区分主机
        List<AgentIsolationDiagnostics.Fact> facts = Arrays.asList(
            fact("m1", "a", "host-a", "jpom-agent.service"),
            fact("m2", "b", "host-b", "jpom-agent.service"));
        Assertions.assertTrue(AgentIsolationDiagnostics.analyze(facts).isEmpty());
    }

    @Test
    void sameHostDifferentUnitsShouldNotWarn() {
        List<AgentIsolationDiagnostics.Fact> facts = Arrays.asList(
            fact("m1", "a", "host-a", "jpom-agent.service"),
            fact("m2", "b", "host-a", "jpom-agent-2.service"));
        Assertions.assertTrue(AgentIsolationDiagnostics.analyze(facts).isEmpty());
    }

    @Test
    void unreportedOrUnmanagedShouldNotWarn() {
        // 老版本插件端不上报（null）、裸进程未托管（空串）、读不到主机标识：都无法判定，一律不报警
        List<AgentIsolationDiagnostics.Fact> facts = Arrays.asList(
            fact("m1", "a", "host-a", null),
            fact("m2", "b", "host-a", ""),
            fact("m3", "c", null, "jpom-agent.service"),
            fact("m4", "d", "", "jpom-agent.service"));
        Assertions.assertTrue(AgentIsolationDiagnostics.analyze(facts).isEmpty());
    }

    @Test
    void singleNodeShouldNotWarn() {
        Assertions.assertTrue(AgentIsolationDiagnostics.analyze(
            Collections.singletonList(fact("m1", "a", "host-a", "jpom-agent.service"))).isEmpty());
        Assertions.assertTrue(AgentIsolationDiagnostics.analyze(null).isEmpty());
        Assertions.assertTrue(AgentIsolationDiagnostics.analyze(new ArrayList<>()).isEmpty());
    }

    @Test
    void threeNodesInOneUnitShouldListSortedPeers() {
        List<AgentIsolationDiagnostics.Fact> facts = Arrays.asList(
            fact("m1", "zc", "host-a", "jpom-agent.service"),
            fact("m2", "aa", "host-a", "jpom-agent.service"),
            fact("m3", "mm", "host-a", "jpom-agent.service"));
        Map<String, AgentIsolationDiagnostics.SharedUnit> warnings = AgentIsolationDiagnostics.analyze(facts);
        Assertions.assertEquals(3, warnings.size());
        // 排序固定：同一份集群状态每次刷新文案一致，不会来回抖动
        Assertions.assertEquals(Arrays.asList("aa", "mm"), warnings.get("m1").getPeers());
        Assertions.assertEquals(Arrays.asList("aa", "zc"), warnings.get("m3").getPeers());
        // 每组都按名称排序，不随节点出现顺序抖动
        Assertions.assertEquals(Arrays.asList("mm", "zc"), warnings.get("m2").getPeers());
    }

    @Test
    void blankNameShouldFallBackToId() {
        List<AgentIsolationDiagnostics.Fact> facts = Arrays.asList(
            fact("m1", "local", "host-a", "jpom-agent.service"),
            fact("m2", null, "host-a", "jpom-agent.service"));
        Map<String, AgentIsolationDiagnostics.SharedUnit> warnings = AgentIsolationDiagnostics.analyze(facts);
        Assertions.assertEquals(Collections.singletonList("m2"), warnings.get("m1").getPeers());
    }

    @Test
    void composeShouldFillAllPlaceholders() {
        AgentIsolationDiagnostics.SharedUnit warning = new AgentIsolationDiagnostics.SharedUnit(
            "m1", "local", "jpom-agent.service", Arrays.asList("local-go", "local-py"));
        Assertions.assertEquals("self=local peers=local-go,local-py unit=jpom-agent.service",
            AgentIsolationDiagnostics.compose(TEMPLATE, warning));
        Assertions.assertEquals("", AgentIsolationDiagnostics.compose(TEMPLATE, null));
    }

    @Test
    void realI18nTemplateShouldHaveThreePlaceholders() throws Exception {
        // 四个语言的模板必须都是 3 个占位（本节点名、对端名称、单元名），否则线上会打出多余/缺失的参数
        for (String lang : new String[]{"zh_CN", "en_US", "zh_TW", "zh_HK"}) {
            Properties properties = new Properties();
            try (InputStream input = AgentIsolationDiagnosticsTest.class.getClassLoader()
                .getResourceAsStream("i18n/messages_" + lang + ".properties")) {
                Assertions.assertNotNull(input, "缺少 i18n/messages_" + lang + ".properties");
                properties.load(new InputStreamReader(input, StandardCharsets.UTF_8));
            }
            String template = properties.getProperty(AgentIsolationDiagnostics.SHARED_UNIT_KEY);
            Assertions.assertNotNull(template, lang + " 缺少 key " + AgentIsolationDiagnostics.SHARED_UNIT_KEY);
            int placeholders = 0;
            for (int index = template.indexOf("{}"); index >= 0; index = template.indexOf("{}", index + 2)) {
                placeholders++;
            }
            Assertions.assertEquals(3, placeholders, lang + " 占位符数量应为 3：" + template);
            String rendered = AgentIsolationDiagnostics.compose(template,
                new AgentIsolationDiagnostics.SharedUnit("m1", "local", "jpom-agent.service",
                    Collections.singletonList("local-go")));
            // 文案必须给出可执行动作：安装器名 + 单元名 + 对端名
            Assertions.assertTrue(rendered.contains("install-service.sh"), lang + " 未给迁移动作：" + rendered);
            Assertions.assertTrue(rendered.contains("jpom-agent.service"), lang + " 未给单元名：" + rendered);
            Assertions.assertTrue(rendered.contains("local-go"), lang + " 未给对端名：" + rendered);
        }
    }
}
