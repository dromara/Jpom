/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.script;

import org.junit.Assert;
import org.junit.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * DSL 引用脚本库的标记归一化与提示文案回归
 * <p>
 * 场景：用户在 DSL 的 scriptId 里照抄「插入引用标记」得到的 {@code G@("tag")}，或手写全角括号，
 * 导致插件端把括号当成标记的一部分。归一化后这些写法都要解析成同一个标记。
 */
public class ScriptTagNormalizeTest {

    @Test
    public void normalizeScriptTag() {
        Assert.assertEquals("wwwsite", DslScriptServer.normalizeScriptTag("G@wwwsite"));
        Assert.assertEquals("wwwsite", DslScriptServer.normalizeScriptTag("g@wwwsite"));
        Assert.assertEquals("wwwsite", DslScriptServer.normalizeScriptTag("G@wwwsite "));
        Assert.assertEquals("wwwsite", DslScriptServer.normalizeScriptTag("G@(\"wwwsite\")"));
        Assert.assertEquals("wwwsite", DslScriptServer.normalizeScriptTag("G@(wwwsite)"));
        Assert.assertEquals("wwwsite", DslScriptServer.normalizeScriptTag("G@（wwwsite）"));
        Assert.assertEquals("wwwsite", DslScriptServer.normalizeScriptTag("G@‘wwwsite’"));
        Assert.assertEquals("wwwsite", DslScriptServer.normalizeScriptTag("G@ wwwsite "));
        Assert.assertEquals("wwwsite", DslScriptServer.normalizeScriptTag(" G@wwwsite"));
        Assert.assertEquals("wwwsite", DslScriptServer.normalizeScriptTag("  g@wwwsite  "));
        Assert.assertEquals("", DslScriptServer.normalizeScriptTag("G@"));
        Assert.assertEquals("", DslScriptServer.normalizeScriptTag("G@()"));
        Assert.assertEquals("", DslScriptServer.normalizeScriptTag(null));
        Assert.assertEquals("", DslScriptServer.normalizeScriptTag(""));
    }

    @Test
    public void messagesPointToTheFix() throws Exception {
        Properties properties = new Properties();
        try (InputStream inputStream = DslScriptServer.class.getClassLoader().getResourceAsStream("i18n/messages_zh_CN.properties")) {
            Assert.assertNotNull("语言包不在 classpath 上", inputStream);
            properties.load(new InputStreamReader(inputStream, StandardCharsets.UTF_8));
        }
        String library = properties.getProperty("i18n.missing_script_library_message.be9a");
        Assert.assertNotNull(library);
        Assert.assertTrue("标记必须用「」包住，避免用户把括号读成文案: " + library, library.contains("「{}」"));
        Assert.assertTrue("必须提示分发核对入口: " + library, library.contains("缓存监控"));
        String scriptId = properties.getProperty("i18n.dsl_process_script_id_required.a71c");
        Assert.assertNotNull(scriptId);
        Assert.assertTrue("必须点名流程: " + scriptId, scriptId.contains("{}"));
        Assert.assertTrue("必须说明可选来源: " + scriptId, scriptId.contains("scriptId"));
        String restart = properties.getProperty("i18n.restart_status_check_failed.b82d");
        Assert.assertNotNull(restart);
        Assert.assertTrue("必须说明 status 协议: " + restart, restart.contains("running:<PID>"));
    }
}
