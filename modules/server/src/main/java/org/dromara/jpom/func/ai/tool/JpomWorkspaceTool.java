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
import org.dromara.jpom.model.data.WorkspaceModel;
import org.dromara.jpom.model.user.UserModel;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 内置工具：列出当前用户可访问的工作空间（只读）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomWorkspaceTool implements AgentTool {

    private final ToolSupport toolSupport;

    public JpomWorkspaceTool(ToolSupport toolSupport) {
        this.toolSupport = toolSupport;
    }

    @Override
    public String name() {
        return "jpom_workspaces";
    }

    @Override
    public String description() {
        return "列出当前登录用户有权访问的 Jpom 工作空间（只读；权限跟随当前登录用户）";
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
        List<WorkspaceModel> list = toolSupport.accessibleWorkspaces(user);
        List<JSONObject> rows = new ArrayList<>();
        for (WorkspaceModel model : list) {
            JSONObject row = new JSONObject();
            row.put("id", model.getId());
            row.put("name", model.getName());
            row.put("description", model.getDescription());
            rows.add(row);
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("workspaces", rows);
        return ToolSupport.ok(data);
    }
}