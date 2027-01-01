/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.ai.tool;

import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.common.JpomManifest;
import org.dromara.jpom.model.user.UserModel;
import org.springframework.stereotype.Component;

/**
 * 内置工具：Jpom 服务端版本与运行环境（只读）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomSystemInfoTool implements AgentTool {

    private final ToolSupport toolSupport;

    public JpomSystemInfoTool(ToolSupport toolSupport) {
        this.toolSupport = toolSupport;
    }

    @Override
    public String name() {
        return "jpom_system_info";
    }

    @Override
    public String description() {
        return "获取当前 Jpom 服务端的版本号与运行环境信息（只读）";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{}}";
    }

    @Override
    public String execute(ToolCallContext context, JSONObject arguments) {
        UserModel user = toolSupport.requireUser(context);
        if (user == null) {
            return ToolSupport.error("未找到当前登录用户，无法访问");
        }
        JpomManifest manifest = JpomManifest.getInstance();
        JSONObject data = new JSONObject();
        data.put("version", manifest.getVersion());
        data.put("os", manifest.getOsName());
        data.put("javaVersion", System.getProperty("java.version"));
        data.put("startupTime", manifest.getTimeStamp());
        return ToolSupport.ok(data);
    }
}