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
import org.dromara.jpom.model.data.BuildInfoModel;
import org.dromara.jpom.model.log.BuildHistoryLog;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.dblog.BuildInfoService;
import org.dromara.jpom.service.dblog.DbBuildHistoryLogService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 内置工具：查询在线构建与构建历史（只读）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomBuildTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final BuildInfoService buildInfoService;
    private final DbBuildHistoryLogService buildHistoryLogService;

    public JpomBuildTool(ToolSupport toolSupport, BuildInfoService buildInfoService, DbBuildHistoryLogService buildHistoryLogService) {
        this.toolSupport = toolSupport;
        this.buildInfoService = buildInfoService;
        this.buildHistoryLogService = buildHistoryLogService;
    }

    @Override
    public String name() {
        return "jpom_builds";
    }

    @Override
    public String description() {
        return "查询 Jpom 在线构建与构建历史（只读）。action=list 列出构建（可按 workspaceId、keyword 过滤）；action=get 查询构建详情（buildId）；action=history 查询构建历史记录（可按 buildDataId 过滤）";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{\"action\":{\"type\":\"string\",\"description\":\"list / get / history\"},\"workspaceId\":{\"type\":\"string\"},\"buildId\":{\"type\":\"string\"},\"buildDataId\":{\"type\":\"string\"},\"keyword\":{\"type\":\"string\"},\"limit\":{\"type\":\"integer\"}}}";
    }

    @Override
    public String execute(ToolCallContext context, JSONObject arguments) {
        UserModel user = toolSupport.requireUser(context);
        if (user == null) {
            return ToolSupport.error("未找到当前登录用户，无法访问");
        }
        String action = arguments == null ? "list" : StrUtil.blankToDefault(arguments.getString("action"), "list");
        if ("get".equals(action)) {
            return this.get(user, arguments);
        }
        if ("history".equals(action)) {
            return this.history(user, arguments);
        }
        return this.list(user, arguments);
    }

    private String get(UserModel user, JSONObject arguments) {
        String buildId = arguments.getString("buildId");
        if (StrUtil.isBlank(buildId)) {
            return ToolSupport.error("buildId 不能为空");
        }
        BuildInfoModel model = buildInfoService.getByKey(buildId);
        if (model == null || !toolSupport.canAccessWorkspace(user, model.getWorkspaceId())) {
            return ToolSupport.error("无权限访问该构建或构建不存在");
        }
        return ToolSupport.ok(row(model));
    }

    private String list(UserModel user, JSONObject arguments) {
        List<String> ids = this.workspaceIds(user, arguments.getString("workspaceId"));
        if (ids == null) {
            return ToolSupport.error("无权限访问该工作空间");
        }
        if (ids.isEmpty()) {
            return ToolSupport.ok(empty("builds"));
        }
        Entity where = Entity.create();
        where.set("workspaceId", ids);
        List<BuildInfoModel> list = buildInfoService.listByEntity(where);
        String keyword = arguments.getString("keyword");
        int limit = ToolSupport.limit(arguments, 50, 200);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (BuildInfoModel model : list) {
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
        data.put("builds", rows);
        return ToolSupport.ok(data);
    }

    private String history(UserModel user, JSONObject arguments) {
        List<String> ids = this.workspaceIds(user, arguments.getString("workspaceId"));
        if (ids == null) {
            return ToolSupport.error("无权限访问该工作空间");
        }
        if (ids.isEmpty()) {
            return ToolSupport.ok(empty("history"));
        }
        Entity where = Entity.create();
        where.set("workspaceId", ids);
        String buildDataId = arguments.getString("buildDataId");
        if (StrUtil.isNotBlank(buildDataId)) {
            where.set("buildDataId", buildDataId);
        }
        List<BuildHistoryLog> list = buildHistoryLogService.listByEntity(where);
        int limit = ToolSupport.limit(arguments, 30, 100);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (BuildHistoryLog log : list) {
                JSONObject row = new JSONObject();
                row.put("id", log.getId());
                row.put("buildDataId", log.getBuildDataId());
                row.put("buildName", log.getBuildName());
                row.put("buildNumberId", log.getBuildNumberId());
                row.put("status", log.getStatus());
                row.put("statusMsg", log.getStatusMsg());
                row.put("startTime", log.getStartTime());
                row.put("endTime", log.getEndTime());
                row.put("triggerBuildType", log.getTriggerBuildType());
                row.put("buildNodeName", log.getBuildNodeName());
                rows.add(row);
                if (rows.size() >= limit) {
                    break;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("history", rows);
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

    private static JSONObject row(BuildInfoModel model) {
        JSONObject row = new JSONObject();
        row.put("id", model.getId());
        row.put("name", model.getName());
        row.put("workspaceId", model.getWorkspaceId());
        row.put("buildId", model.getBuildId());
        row.put("branchName", model.getBranchName());
        row.put("status", model.getStatus());
        row.put("statusMsg", model.getStatusMsg());
        row.put("buildNodeId", model.getBuildNodeId());
        row.put("buildNodeName", model.getBuildNodeName());
        row.put("repositoryId", model.getRepositoryId());
        row.put("buildMode", model.getBuildMode());
        row.put("createTimeMillis", model.getCreateTimeMillis());
        return row;
    }
}
