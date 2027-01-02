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
import org.dromara.jpom.common.ServerConst;
import org.dromara.jpom.model.data.RepositoryModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.dblog.RepositoryService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 内置工具：查询构建仓库（只读，不返回密码与私钥）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomRepositoryTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final RepositoryService repositoryService;

    public JpomRepositoryTool(ToolSupport toolSupport, RepositoryService repositoryService) {
        this.toolSupport = toolSupport;
        this.repositoryService = repositoryService;
    }

    @Override
    public String name() {
        return "jpom_repositories";
    }

    @Override
    public String description() {
        return "查询 Jpom 构建仓库（只读）。action=list 列出仓库（可按 workspaceId、keyword 过滤）；action=get 查询详情（repositoryId）";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{\"action\":{\"type\":\"string\",\"description\":\"list / get\"},\"workspaceId\":{\"type\":\"string\"},\"repositoryId\":{\"type\":\"string\"},\"keyword\":{\"type\":\"string\"},\"limit\":{\"type\":\"integer\"}}}";
    }

    @Override
    public String execute(ToolCallContext context, JSONObject arguments) {
        UserModel user = toolSupport.requireUser(context);
        if (user == null) {
            return ToolSupport.error("未找到当前登录用户，无法访问");
        }
        String action = arguments == null ? "list" : StrUtil.blankToDefault(arguments.getString("action"), "list");
        if ("get".equals(action)) {
            String id = arguments.getString("repositoryId");
            if (StrUtil.isBlank(id)) {
                return ToolSupport.error("repositoryId 不能为空");
            }
            RepositoryModel model = repositoryService.getByKey(id);
            if (model == null || !toolSupport.canAccessData(user, model.getWorkspaceId())) {
                return ToolSupport.error("无权限访问该仓库或仓库不存在");
            }
            return ToolSupport.ok(row(model));
        }
        List<String> ids = this.workspaceIds(user, arguments.getString("workspaceId"));
        if (ids == null) {
            return ToolSupport.error("无权限访问该工作空间");
        }
        if (ids.isEmpty()) {
            return ToolSupport.ok(empty());
        }
        ids.add(ServerConst.WORKSPACE_GLOBAL);
        Entity where = Entity.create();
        where.set("workspaceId", ids);
        List<RepositoryModel> list = repositoryService.listByEntity(where);
        String keyword = arguments.getString("keyword");
        int limit = ToolSupport.limit(arguments, 50, 200);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (RepositoryModel model : list) {
                if (StrUtil.isNotBlank(keyword) && !StrUtil.containsIgnoreCase(model.getName(), keyword)) {
                    continue;
                }
                rows.add(row(model));
                if (rows.size() >= limit) {
                    break;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("repositories", rows);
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
        data.put("repositories", new ArrayList<>());
        return data;
    }

    private static JSONObject row(RepositoryModel model) {
        JSONObject row = new JSONObject();
        row.put("id", model.getId());
        row.put("name", model.getName());
        row.put("workspaceId", model.getWorkspaceId());
        row.put("gitUrl", model.getGitUrl());
        row.put("repoType", model.getRepoType());
        row.put("protocol", model.getProtocol());
        row.put("userName", model.getUserName());
        row.put("timeout", model.getTimeout());
        return row;
    }
}
