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
import org.dromara.jpom.model.log.SshTerminalExecuteLog;
import org.dromara.jpom.model.sshproject.SshProjectExecLogModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.dblog.SshTerminalExecuteLogService;
import org.dromara.jpom.service.sshproject.SshProjectExecLogService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 内置工具：查询 SSH 终端执行日志与 SSH 项目执行日志（只读）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomSshExecLogTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final SshTerminalExecuteLogService terminalExecuteLogService;
    private final SshProjectExecLogService sshProjectExecLogService;

    public JpomSshExecLogTool(ToolSupport toolSupport, SshTerminalExecuteLogService terminalExecuteLogService,
                              SshProjectExecLogService sshProjectExecLogService) {
        this.toolSupport = toolSupport;
        this.terminalExecuteLogService = terminalExecuteLogService;
        this.sshProjectExecLogService = sshProjectExecLogService;
    }

    @Override
    public String name() {
        return "jpom_ssh_exec_logs";
    }

    @Override
    public String description() {
        return "查询 Jpom SSH 执行日志（只读）。action=terminal 查询 SSH 终端命令执行日志；action=project 查询 SSH 项目执行日志（可按 sshProjectId、sshId、keyword 过滤）";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{\"action\":{\"type\":\"string\",\"description\":\"terminal / project\"},\"workspaceId\":{\"type\":\"string\"},\"sshProjectId\":{\"type\":\"string\"},\"sshId\":{\"type\":\"string\"},\"keyword\":{\"type\":\"string\"},\"limit\":{\"type\":\"integer\"}}}";
    }

    @Override
    public String execute(ToolCallContext context, JSONObject arguments) {
        UserModel user = toolSupport.requireUser(context);
        if (user == null) {
            return ToolSupport.error("未找到当前登录用户，无法访问");
        }
        String action = arguments == null ? "terminal" : StrUtil.blankToDefault(arguments.getString("action"), "terminal");
        if ("project".equals(action)) {
            return this.projectLogs(user, arguments);
        }
        return this.terminalLogs(user, arguments);
    }

    private String terminalLogs(UserModel user, JSONObject arguments) {
        List<String> ids = this.workspaceIds(user, arguments == null ? null : arguments.getString("workspaceId"));
        if (ids == null) {
            return ToolSupport.error("无权限访问该工作空间");
        }
        if (ids.isEmpty()) {
            return ToolSupport.ok(empty("terminalLogs"));
        }
        Entity where = Entity.create();
        where.set("workspaceId", ids);
        if (!toolSupport.isSuperAdmin(user)) {
            where.set("userId", user.getId());
        }
        if (arguments != null && StrUtil.isNotBlank(arguments.getString("sshId"))) {
            where.set("sshId", arguments.getString("sshId"));
        }
        List<SshTerminalExecuteLog> list = terminalExecuteLogService.listByEntity(where);
        String keyword = arguments == null ? null : arguments.getString("keyword");
        int limit = ToolSupport.limit(arguments, 30, 100);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (SshTerminalExecuteLog log : list) {
                if (StrUtil.isNotBlank(keyword) && !StrUtil.containsIgnoreCase(log.getCommands(), keyword)) {
                    continue;
                }
                JSONObject row = new JSONObject();
                row.put("id", log.getId());
                row.put("workspaceId", log.getWorkspaceId());
                row.put("userId", log.getUserId());
                row.put("sshId", log.getSshId());
                row.put("sshName", log.getSshName());
                row.put("commands", StrUtil.sub(log.getCommands(), 0, 1000));
                row.put("refuse", log.getRefuse());
                row.put("sessionId", log.getSessionId());
                row.put("seq", log.getSeq());
                row.put("createTimeMillis", log.getCreateTimeMillis());
                rows.add(row);
                if (rows.size() >= limit) {
                    break;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("terminalLogs", rows);
        return ToolSupport.ok(data);
    }

    private String projectLogs(UserModel user, JSONObject arguments) {
        List<String> ids = this.workspaceIds(user, arguments == null ? null : arguments.getString("workspaceId"));
        if (ids == null) {
            return ToolSupport.error("无权限访问该工作空间");
        }
        if (ids.isEmpty()) {
            return ToolSupport.ok(empty("projectLogs"));
        }
        Entity where = Entity.create();
        where.set("workspaceId", ids);
        if (arguments != null && StrUtil.isNotBlank(arguments.getString("sshProjectId"))) {
            where.set("projectId", arguments.getString("sshProjectId"));
        }
        List<SshProjectExecLogModel> list = sshProjectExecLogService.listByEntity(where);
        String keyword = arguments == null ? null : arguments.getString("keyword");
        int limit = ToolSupport.limit(arguments, 30, 100);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (SshProjectExecLogModel log : list) {
                if (StrUtil.isNotBlank(keyword) && !StrUtil.containsIgnoreCase(log.getProjectName(), keyword)) {
                    continue;
                }
                JSONObject row = new JSONObject();
                row.put("id", log.getId());
                row.put("workspaceId", log.getWorkspaceId());
                row.put("projectId", log.getProjectId());
                row.put("projectName", log.getProjectName());
                row.put("hook", log.getHook());
                row.put("exitCode", log.getExitCode());
                row.put("cost", log.getCost());
                row.put("success", log.getSuccess());
                row.put("message", StrUtil.sub(log.getMessage(), 0, 1000));
                row.put("createTimeMillis", log.getCreateTimeMillis());
                rows.add(row);
                if (rows.size() >= limit) {
                    break;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("projectLogs", rows);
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

    private static JSONObject empty(String field) {
        JSONObject data = new JSONObject();
        data.put("total", 0);
        data.put(field, new ArrayList<>());
        return data;
    }
}
