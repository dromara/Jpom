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
import org.dromara.jpom.model.user.UserModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 内置工具：列出当前可用的 Jpom 助手工具（只读，帮助模型发现能力）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomToolsCatalogTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final ObjectProvider<ToolRegistry> toolRegistryProvider;

    public JpomToolsCatalogTool(ToolSupport toolSupport, ObjectProvider<ToolRegistry> toolRegistryProvider) {
        this.toolSupport = toolSupport;
        this.toolRegistryProvider = toolRegistryProvider;
    }

    @Override
    public String name() {
        return "jpom_tools";
    }

    @Override
    public String description() {
        return "列出当前 Jpom 助手可用的全部工具及说明（只读）";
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
        List<JSONObject> rows = new ArrayList<>();
        ToolRegistry toolRegistry = toolRegistryProvider.getIfAvailable();
        if (toolRegistry == null) {
            return ToolSupport.error("工具注册表不可用");
        }
        for (AgentTool tool : toolRegistry.list()) {
            if (!context.operateMode() && !tool.readOnly()) {
                continue;
            }
            JSONObject row = new JSONObject();
            row.put("name", tool.name());
            row.put("description", tool.description());
            row.put("readOnly", tool.readOnly());
            rows.add(row);
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("tools", rows);
        return ToolSupport.ok(data);
    }
}
