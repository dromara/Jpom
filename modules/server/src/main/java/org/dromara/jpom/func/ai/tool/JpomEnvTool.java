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

import cn.hutool.core.util.StrUtil;
import cn.hutool.db.Entity;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.model.data.WorkspaceEnvVarModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.system.WorkspaceEnvVarService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 内置工具：查询工作空间环境变量（只读，不返回值以防泄露凭据）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomEnvTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final WorkspaceEnvVarService envVarService;

    public JpomEnvTool(ToolSupport toolSupport, WorkspaceEnvVarService envVarService) {
        this.toolSupport = toolSupport;
        this.envVarService = envVarService;
    }

    @Override
    public String name() {
        return "jpom_workspace_env";
    }

    @Override
    public String description() {
        return "查询 Jpom 工作空间环境变量（只读，不返回变量值）。可按 workspaceId、keyword 过滤";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{\"workspaceId\":{\"type\":\"string\"},\"keyword\":{\"type\":\"string\"},\"limit\":{\"type\":\"integer\"}}}";
    }

    @Override
    public String execute(ToolCallContext context, JSONObject arguments) {
        UserModel user = toolSupport.requireUser(context);
        if (user == null) {
            return ToolSupport.error("未找到当前登录用户，无法访问");
        }
        List<String> ids = this.workspaceIds(user, arguments == null ? null : arguments.getString("workspaceId"));
        if (ids == null) {
            return ToolSupport.error("无权限访问该工作空间");
        }
        if (ids.isEmpty()) {
            return ToolSupport.ok(empty());
        }
        Entity where = Entity.create();
        where.set("workspaceId", ids);
        List<WorkspaceEnvVarModel> list = envVarService.listByEntity(where);
        String keyword = arguments == null ? null : arguments.getString("keyword");
        int limit = ToolSupport.limit(arguments, 50, 200);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (WorkspaceEnvVarModel model : list) {
                if (StrUtil.isNotBlank(keyword) && !StrUtil.containsIgnoreCase(model.getName(), keyword)) {
                    continue;
                }
                JSONObject row = new JSONObject();
                row.put("id", model.getId());
                row.put("name", model.getName());
                row.put("workspaceId", model.getWorkspaceId());
                row.put("description", model.getDescription());
                row.put("nodeIds", model.getNodeIds());
                row.put("privacy", model.getPrivacy());
                rows.add(row);
                if (rows.size() >= limit) {
                    break;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("envVars", rows);
        return ToolSupport.ok(data);
    }

    private List<String> workspaceIds(UserModel user, String workspaceId) {
        if (StrUtil.isNotBlank(workspaceId)) {
            if (!toolSupport.canAccessWorkspace(user, workspaceId)) {
                return null;
            }
            return Collections.singletonList(workspaceId);
        }
        return toolSupport.accessibleWorkspaceIds(user);
    }

    private static JSONObject empty() {
        JSONObject data = new JSONObject();
        data.put("total", 0);
        data.put("envVars", new ArrayList<>());
        return data;
    }
}
