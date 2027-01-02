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
import org.dromara.jpom.model.log.SshTerminalSessionModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.dblog.SshTerminalSessionService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 内置工具：查询 SSH 终端会话记录（只读；普通用户仅本人会话）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomTerminalSessionTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final SshTerminalSessionService sessionService;

    public JpomTerminalSessionTool(ToolSupport toolSupport, SshTerminalSessionService sessionService) {
        this.toolSupport = toolSupport;
        this.sessionService = sessionService;
    }

    @Override
    public String name() {
        return "jpom_terminal_sessions";
    }

    @Override
    public String description() {
        return "查询 Jpom SSH 终端会话记录（只读）。可按 workspaceId、sshId、keyword 过滤；普通用户仅能查看自己的会话";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{\"workspaceId\":{\"type\":\"string\"},\"sshId\":{\"type\":\"string\"},\"keyword\":{\"type\":\"string\"},\"limit\":{\"type\":\"integer\"}}}";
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
        if (!toolSupport.isSuperAdmin(user)) {
            where.set("userId", user.getId());
        }
        if (arguments != null && StrUtil.isNotBlank(arguments.getString("sshId"))) {
            where.set("sshId", arguments.getString("sshId"));
        }
        List<SshTerminalSessionModel> list = sessionService.listByEntity(where);
        String keyword = arguments == null ? null : arguments.getString("keyword");
        int limit = ToolSupport.limit(arguments, 30, 100);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (SshTerminalSessionModel model : list) {
                if (StrUtil.isNotBlank(keyword) && !StrUtil.containsIgnoreCase(model.getSshName(), keyword)) {
                    continue;
                }
                JSONObject row = new JSONObject();
                row.put("id", model.getId());
                row.put("userId", model.getUserId());
                row.put("workspaceId", model.getWorkspaceId());
                row.put("sshId", model.getSshId());
                row.put("sshName", model.getSshName());
                row.put("startTime", model.getStartTime());
                row.put("endTime", model.getEndTime());
                row.put("duration", model.getDuration());
                row.put("status", model.getStatus());
                row.put("commandCount", model.getCommandCount());
                row.put("bytes", model.getBytes());
                row.put("ip", model.getIp());
                rows.add(row);
                if (rows.size() >= limit) {
                    break;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("sessions", rows);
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
        data.put("sessions", new ArrayList<>());
        return data;
    }
}
