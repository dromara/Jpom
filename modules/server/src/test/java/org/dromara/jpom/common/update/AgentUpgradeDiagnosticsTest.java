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
import java.util.Properties;

/**
 * {@link AgentUpgradeDiagnostics} 行为级单测
 *
 * <p>升级后重连超时的提示必须同时带上：节点名、等待秒数、最后错误、按引擎区分的启停命令、
 * 以及按引擎区分的日志文件；只给相对路径 {@code bin/AgentGo.sh} 时用户既不知道它相对哪个目录，
 * 也不知道去哪里看启动失败的原因。</p>
 */
class AgentUpgradeDiagnosticsTest {

    private static final String TEMPLATE = "node={} waited={} error={} cmd={} log={}";

    @Test
    void composeShouldFillAllPlaceholders() {
        String message = AgentUpgradeDiagnostics.compose(TEMPLATE, AgentEngine.GO, "local-go", 131L, "connect timed out");
        Assertions.assertEquals("node=local-go waited=131 error=connect timed out cmd=bin/AgentGo.sh log=logs/stdout.log", message);
    }

    @Test
    void javaEngineShouldUseAgentShell() {
        Assertions.assertEquals("bin/Agent.sh", AgentUpgradeDiagnostics.agentStartCommand(AgentEngine.JAVA));
        String message = AgentUpgradeDiagnostics.compose(TEMPLATE, AgentEngine.JAVA, "local", 0L, "refused");
        Assertions.assertTrue(message.contains("cmd=bin/Agent.sh"), message);
        Assertions.assertTrue(message.contains("waited=0"), message);
    }

    @Test
    void logPathShouldDifferByEngine() {
        // Go 端只有 stdout.log；Java 端脚本把控制台日志写进 agent.log，另有一份 stdout.log
        Assertions.assertEquals("logs/stdout.log", AgentUpgradeDiagnostics.agentLogPath(AgentEngine.GO));
        String javaLog = AgentUpgradeDiagnostics.agentLogPath(AgentEngine.JAVA);
        Assertions.assertTrue(javaLog.contains("logs/agent.log"), javaLog);
        Assertions.assertTrue(javaLog.contains("logs/stdout.log"), javaLog);
        String message = AgentUpgradeDiagnostics.compose(TEMPLATE, AgentEngine.JAVA, "local", 1L, "refused");
        Assertions.assertTrue(message.contains("log=" + javaLog), message);
    }

    @Test
    void blankErrorShouldFallBackToConnectionLostMessage() {
        String message = AgentUpgradeDiagnostics.compose(TEMPLATE, AgentEngine.GO, "local-go", 10L, "   ");
        Assertions.assertFalse(message.contains("error=}"), message);
        Assertions.assertFalse(message.contains("error= "), message);
        Assertions.assertTrue(
            message.length() > "node=local-go waited=10 error= cmd=bin/AgentGo.sh log=logs/stdout.log".length(), message);
    }

    @Test
    void realI18nTemplateShouldHaveFivePlaceholders() throws Exception {
        // 真实模板的占位符数量必须与 compose() 的 5 个实参一一对应，否则线上会打出多余/缺失的参数
        for (String lang : new String[]{"zh_CN", "en_US", "zh_TW", "zh_HK"}) {
            Properties properties = new Properties();
            try (InputStream input = AgentUpgradeDiagnosticsTest.class.getClassLoader()
                .getResourceAsStream("i18n/messages_" + lang + ".properties")) {
                Assertions.assertNotNull(input, "缺少 i18n/messages_" + lang + ".properties");
                properties.load(new InputStreamReader(input, StandardCharsets.UTF_8));
            }
            String template = properties.getProperty(AgentUpgradeDiagnostics.RECONNECT_FAILED_KEY);
            Assertions.assertNotNull(template, lang + " 缺少 key " + AgentUpgradeDiagnostics.RECONNECT_FAILED_KEY);
            int placeholders = 0;
            for (int index = template.indexOf("{}"); index >= 0; index = template.indexOf("{}", index + 2)) {
                placeholders++;
            }
            Assertions.assertEquals(5, placeholders, lang + " 占位符数量应为 5：" + template);
            // 渲染结果必须同时给到：安装目录里的启停脚本（不再只是一个裸的相对路径）与插件端日志文件
            String rendered = AgentUpgradeDiagnostics.compose(template, AgentEngine.GO, "node-xxx", 30L, null);
            Assertions.assertTrue(rendered.contains("bin/AgentGo.sh"), lang + " 未给启停脚本：" + rendered);
            Assertions.assertTrue(rendered.contains("logs/stdout.log"), lang + " 未给日志定位：" + rendered);
        }
    }

    @Test
    void nodeNameShouldBeNullSafe() {
        String message = AgentUpgradeDiagnostics.compose(TEMPLATE, AgentEngine.GO, null, -5L, "x");
        Assertions.assertTrue(message.startsWith("node= waited=0"), message);
    }
}
