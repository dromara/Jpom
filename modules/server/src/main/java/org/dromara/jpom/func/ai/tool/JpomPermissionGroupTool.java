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
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.model.user.UserPermissionGroupBean;
import org.dromara.jpom.service.user.UserPermissionGroupServer;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 内置工具：查询权限组（只读，仅超级管理员）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomPermissionGroupTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final UserPermissionGroupServer permissionGroupServer;

    public JpomPermissionGroupTool(ToolSupport toolSupport, UserPermissionGroupServer permissionGroupServer) {
        this.toolSupport = toolSupport;
        this.permissionGroupServer = permissionGroupServer;
    }

    @Override
    public String name() {
        return "jpom_permission_groups";
    }

    @Override
    public String description() {
        return "查询 Jpom 权限组列表（只读，仅超级管理员）。可按 keyword 过滤名称";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{\"keyword\":{\"type\":\"string\"},\"limit\":{\"type\":\"integer\"}}}";
    }

    @Override
    public String execute(ToolCallContext context, JSONObject arguments) {
        UserModel current = toolSupport.requireUser(context);
        if (current == null) {
            return ToolSupport.error("未找到当前登录用户，无法访问");
        }
        if (!toolSupport.isSuperAdmin(current)) {
            return ToolSupport.error("无权限访问权限组列表");
        }
        String keyword = arguments == null ? null : arguments.getString("keyword");
        int limit = ToolSupport.limit(arguments, 50, 200);
        List<UserPermissionGroupBean> list = permissionGroupServer.list();
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (UserPermissionGroupBean model : list) {
                if (StrUtil.isNotBlank(keyword) && !StrUtil.containsIgnoreCase(model.getName(), keyword)) {
                    continue;
                }
                JSONObject row = new JSONObject();
                row.put("id", model.getId());
                row.put("name", model.getName());
                row.put("description", model.getDescription());
                row.put("prohibitExecute", model.getProhibitExecute());
                row.put("allowExecute", model.getAllowExecute());
                rows.add(row);
                if (rows.size() >= limit) {
                    break;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("permissionGroups", rows);
        return ToolSupport.ok(data);
    }
}
