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
import org.dromara.jpom.model.data.SshProjectModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.sshproject.SshProjectService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 内置工具：查询 SSH 项目（只读）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomSshProjectTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final SshProjectService sshProjectService;

    public JpomSshProjectTool(ToolSupport toolSupport, SshProjectService sshProjectService) {
        this.toolSupport = toolSupport;
        this.sshProjectService = sshProjectService;
    }

    @Override
    public String name() {
        return "jpom_ssh_projects";
    }

    @Override
    public String description() {
        return "查询 Jpom SSH 项目（只读）。action=list 列出 SSH 项目；action=get 查询详情（sshProjectId）";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{\"action\":{\"type\":\"string\",\"description\":\"list / get\"},\"workspaceId\":{\"type\":\"string\"},\"sshProjectId\":{\"type\":\"string\"},\"keyword\":{\"type\":\"string\"},\"limit\":{\"type\":\"integer\"}}}";
    }

    @Override
    public String execute(ToolCallContext context, JSONObject arguments) {
        UserModel user = toolSupport.requireUser(context);
        if (user == null) {
            return ToolSupport.error("未找到当前登录用户，无法访问");
        }
        String action = arguments == null ? "list" : StrUtil.blankToDefault(arguments.getString("action"), "list");
        if ("get".equals(action)) {
            String id = arguments.getString("sshProjectId");
            if (StrUtil.isBlank(id)) {
                return ToolSupport.error("sshProjectId 不能为空");
            }
            SshProjectModel model = sshProjectService.getByKey(id);
            if (model == null || !toolSupport.canAccessWorkspace(user, model.getWorkspaceId())) {
                return ToolSupport.error("无权限访问该 SSH 项目或项目不存在");
            }
            return ToolSupport.ok(row(model, true));
        }
        List<String> ids = this.workspaceIds(user, arguments.getString("workspaceId"));
        if (ids == null) {
            return ToolSupport.error("无权限访问该工作空间");
        }
        if (ids.isEmpty()) {
            return ToolSupport.ok(empty());
        }
        Entity where = Entity.create();
        where.set("workspaceId", ids);
        List<SshProjectModel> list = sshProjectService.listByEntity(where);
        String keyword = arguments.getString("keyword");
        int limit = ToolSupport.limit(arguments, 50, 200);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (SshProjectModel model : list) {
                if (StrUtil.isNotBlank(keyword) && !StrUtil.containsIgnoreCase(model.getName(), keyword)) {
                    continue;
                }
                rows.add(row(model, false));
                if (rows.size() >= limit) {
                    break;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("sshProjects", rows);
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
        data.put("sshProjects", new ArrayList<>());
        return data;
    }

    private static JSONObject row(SshProjectModel model, boolean detail) {
        JSONObject row = new JSONObject();
        row.put("id", model.getId());
        row.put("name", model.getName());
        row.put("group", model.getGroup());
        row.put("workspaceId", model.getWorkspaceId());
        row.put("sshId", model.getSshId());
        row.put("sshName", model.getSshName());
        row.put("path", model.getPath());
        row.put("lastStatus", model.getLastStatus());
        row.put("lastPid", model.getLastPid());
        row.put("lastPort", model.getLastPort());
        row.put("lastStatusMsg", model.getLastStatusMsg());
        row.put("autoStart", model.getAutoStart());
        row.put("lastRefreshTime", model.getLastRefreshTime());
        if (detail) {
            row.put("dslContent", StrUtil.sub(model.getDslContent(), 0, 4000));
        }
        return row;
    }
}
