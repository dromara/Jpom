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
import org.dromara.jpom.model.data.CommandModel;
import org.dromara.jpom.model.data.SshModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.node.ssh.SshCommandService;
import org.dromara.jpom.service.node.ssh.SshService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 内置工具：查询 SSH 资产与 SSH 命令（只读，不返回密码与私钥）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomSshTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final SshService sshService;
    private final SshCommandService sshCommandService;

    public JpomSshTool(ToolSupport toolSupport, SshService sshService, SshCommandService sshCommandService) {
        this.toolSupport = toolSupport;
        this.sshService = sshService;
        this.sshCommandService = sshCommandService;
    }

    @Override
    public String name() {
        return "jpom_ssh";
    }

    @Override
    public String description() {
        return "查询 Jpom SSH 资产与 SSH 命令（只读）。action=list 列出 SSH 资产；action=commands 列出 SSH 命令；action=getCommand 查询命令详情（commandId）";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{\"action\":{\"type\":\"string\",\"description\":\"list / commands / getCommand\"},\"workspaceId\":{\"type\":\"string\"},\"commandId\":{\"type\":\"string\"},\"keyword\":{\"type\":\"string\"},\"limit\":{\"type\":\"integer\"}}}";
    }

    @Override
    public String execute(ToolCallContext context, JSONObject arguments) {
        UserModel user = toolSupport.requireUser(context);
        if (user == null) {
            return ToolSupport.error("未找到当前登录用户，无法访问");
        }
        String action = arguments == null ? "list" : StrUtil.blankToDefault(arguments.getString("action"), "list");
        if ("commands".equals(action)) {
            return this.commands(user, arguments);
        }
        if ("getCommand".equals(action)) {
            String commandId = arguments.getString("commandId");
            if (StrUtil.isBlank(commandId)) {
                return ToolSupport.error("commandId 不能为空");
            }
            CommandModel model = sshCommandService.getByKey(commandId);
            if (model == null || !toolSupport.canAccessData(user, model.getWorkspaceId())) {
                return ToolSupport.error("无权限访问该 SSH 命令或命令不存在");
            }
            return ToolSupport.ok(commandRow(model, true));
        }
        return this.list(user, arguments);
    }

    private String list(UserModel user, JSONObject arguments) {
        List<String> ids = this.workspaceIds(user, arguments.getString("workspaceId"));
        if (ids == null) {
            return ToolSupport.error("无权限访问该工作空间");
        }
        if (ids.isEmpty()) {
            return ToolSupport.ok(empty("sshList"));
        }
        Entity where = Entity.create();
        where.set("workspaceId", ids);
        List<SshModel> list = sshService.listByEntity(where);
        String keyword = arguments.getString("keyword");
        int limit = ToolSupport.limit(arguments, 50, 200);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (SshModel model : list) {
                if (StrUtil.isNotBlank(keyword) && !StrUtil.containsIgnoreCase(model.getName(), keyword)) {
                    continue;
                }
                JSONObject row = new JSONObject();
                row.put("id", model.getId());
                row.put("name", model.getName());
                row.put("workspaceId", model.getWorkspaceId());
                row.put("host", model.getHost());
                row.put("port", model.getPort());
                row.put("user", model.getUser());
                row.put("connectType", model.getConnectType());
                row.put("timeout", model.getTimeout());
                rows.add(row);
                if (rows.size() >= limit) {
                    break;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("sshList", rows);
        return ToolSupport.ok(data);
    }

    private String commands(UserModel user, JSONObject arguments) {
        List<String> ids = this.workspaceIds(user, arguments.getString("workspaceId"));
        if (ids == null) {
            return ToolSupport.error("无权限访问该工作空间");
        }
        if (ids.isEmpty()) {
            return ToolSupport.ok(empty("commands"));
        }
        Entity where = Entity.create();
        where.set("workspaceId", ids);
        List<CommandModel> list = sshCommandService.listByEntity(where);
        String keyword = arguments.getString("keyword");
        int limit = ToolSupport.limit(arguments, 50, 200);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (CommandModel model : list) {
                if (StrUtil.isNotBlank(keyword) && !StrUtil.containsIgnoreCase(model.getName(), keyword)) {
                    continue;
                }
                rows.add(commandRow(model, false));
                if (rows.size() >= limit) {
                    break;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("commands", rows);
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

    private static JSONObject commandRow(CommandModel model, boolean detail) {
        JSONObject row = new JSONObject();
        row.put("id", model.getId());
        row.put("name", model.getName());
        row.put("workspaceId", model.getWorkspaceId());
        row.put("desc", model.getDesc());
        row.put("command", StrUtil.sub(model.getCommand(), 0, detail ? 4000 : 500));
        row.put("defParams", model.getDefParams());
        row.put("sshIds", model.getSshIds());
        row.put("autoExecCron", model.getAutoExecCron());
        return row;
    }
}
