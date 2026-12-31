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

import com.alibaba.fastjson2.JSONObject;
import cn.hutool.core.lang.Tuple;
import org.dromara.jpom.model.data.DslYmlDto;
import org.dromara.jpom.socket.ConsoleCommandOp;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * DSL 内联脚本解析：流程里写 script 时不依赖 scriptId 也能解析出可执行正文。
 * <p>
 * 只走解析分支（不落盘、不起进程），执行侧由浏览器 E2E 与 Go 插件端单测覆盖。
 *
 * @author jpom
 */
public class DslInlineScriptResolveTest {

    private static DslScriptServer server() {
        // 解析分支不需要 Spring 服务：内联/缺失两条路径都不触碰仓储
        return new DslScriptServer(null, null, null, null, null);
    }

    @Test
    public void inlineScriptIsResolvedWithoutScriptId() {
        DslYmlDto dsl = DslYmlDto.build("run:\n  status:\n    script: echo running:0\n");
        Tuple tuple = server().resolveProcessScript(null, dsl, ConsoleCommandOp.status);
        JSONObject result = tuple.get(0);
        Assertions.assertTrue(result.getBooleanValue("status"), "内联脚本必须解析成功: " + result);
        Assertions.assertEquals("inline", result.getString("type"));
        Assertions.assertEquals("echo running:0", tuple.get(1));
    }

    @Test
    public void inlineScriptWinsOverScriptId() {
        DslYmlDto dsl = DslYmlDto.build("run:\n  start:\n    script: echo inline\n    scriptId: missing.sh\n");
        Tuple tuple = server().resolveProcessScript(null, dsl, ConsoleCommandOp.start);
        JSONObject result = tuple.get(0);
        Assertions.assertTrue(result.getBooleanValue("status"), "同时配置时必须用内联脚本: " + result);
        Assertions.assertEquals("inline", result.getString("type"));
        Assertions.assertEquals("echo inline", tuple.get(1));
    }

    @Test
    public void multiLineScriptIsKeptVerbatim() {
        DslYmlDto dsl = DslYmlDto.build("run:\n  status:\n    script: |\n      systemctl is-active demo\n      echo running:0\n");
        Tuple tuple = server().resolveProcessScript(null, dsl, ConsoleCommandOp.status);
        String script = tuple.get(1);
        Assertions.assertTrue(script.contains("systemctl is-active demo"), "多行块内容必须原样保留: " + script);
        Assertions.assertTrue(script.contains("echo running:0"), "多行块内容必须原样保留: " + script);
        // 末尾换行必须保留：Go 插件端曾用 TrimSpace 落盘，两端内容不一致（本断言守住 Java 侧原文语义）
        Assertions.assertTrue(script.endsWith("\n"), "多行块末尾换行必须保留: " + script);
    }

    @Test
    public void blankSourceNamesScriptAndProcess() {
        DslYmlDto dsl = DslYmlDto.build("run:\n  status:\n    scriptArgs: status\n");
        Tuple tuple = server().resolveProcessScript(null, dsl, ConsoleCommandOp.status);
        JSONObject result = tuple.get(0);
        Assertions.assertFalse(result.getBooleanValue("status"));
        String msg = result.getString("msg");
        Assertions.assertNotNull(msg);
        // 文案必须让用户知道 script 也是一种来源；单测环境未装载 i18n 资源时取到的是 key 本身，
        // 此时只校验 key，装载了资源（运行期/dev）再校验流程名，避免把环境差异当成产品缺陷
        Assertions.assertTrue(msg.toLowerCase().contains("script"), "报错必须提到 script: " + msg);
        if (!"i18n.dsl_process_script_id_required.a71c".equals(msg)) {
            Assertions.assertTrue(msg.contains("status"), "报错必须点名流程: " + msg);
        }
    }

    @Test
    public void hasScriptSourceCoversBothSources() {
        DslYmlDto dsl = DslYmlDto.build("run:\n  status:\n    script: echo ok\n");
        DslYmlDto.BaseProcess inline = dsl.tryDslProcess(ConsoleCommandOp.status.name());
        Assertions.assertTrue(inline.hasScriptSource());
        DslYmlDto byId = DslYmlDto.build("run:\n  status:\n    scriptId: status.sh\n");
        Assertions.assertTrue(byId.tryDslProcess(ConsoleCommandOp.status.name()).hasScriptSource());
        DslYmlDto none = DslYmlDto.build("run:\n  status:\n    scriptArgs: status\n");
        Assertions.assertFalse(none.tryDslProcess(ConsoleCommandOp.status.name()).hasScriptSource());
    }
}
