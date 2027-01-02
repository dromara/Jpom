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
import org.dromara.jpom.service.user.UserService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 内置工具：查询用户（只读，仅超级管理员，不返回密码/密钥等凭据）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomUserTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final UserService userService;

    public JpomUserTool(ToolSupport toolSupport, UserService userService) {
        this.toolSupport = toolSupport;
        this.userService = userService;
    }

    @Override
    public String name() {
        return "jpom_users";
    }

    @Override
    public String description() {
        return "查询 Jpom 用户列表（只读，仅超级管理员）。可按 keyword 过滤用户名/邮箱";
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
            return ToolSupport.error("无权限访问用户列表");
        }
        String keyword = arguments == null ? null : arguments.getString("keyword");
        int limit = ToolSupport.limit(arguments, 50, 200);
        List<UserModel> list = userService.list();
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (UserModel model : list) {
                if (StrUtil.isNotBlank(keyword)
                    && !StrUtil.containsIgnoreCase(model.getName(), keyword)
                    && !StrUtil.containsIgnoreCase(model.getEmail(), keyword)) {
                    continue;
                }
                JSONObject row = new JSONObject();
                row.put("id", model.getId());
                row.put("name", model.getName());
                row.put("email", model.getEmail());
                row.put("status", model.getStatus());
                row.put("systemUser", model.getSystemUser());
                row.put("permissionGroup", model.getPermissionGroup());
                row.put("parent", model.getParent());
                row.put("createTimeMillis", model.getCreateTimeMillis());
                rows.add(row);
                if (rows.size() >= limit) {
                    break;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("users", rows);
        return ToolSupport.ok(data);
    }
}
