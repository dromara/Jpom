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
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.node.ProjectInfoCacheModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.node.ProjectInfoCacheService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 内置工具：列出当前用户可访问的项目（只读）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomProjectTool implements AgentTool {

    private static final int MAX_ROWS = 100;

    private final ToolSupport toolSupport;
    private final NodeService nodeService;
    private final ProjectInfoCacheService projectInfoCacheService;

    public JpomProjectTool(ToolSupport toolSupport, NodeService nodeService, ProjectInfoCacheService projectInfoCacheService) {
        this.toolSupport = toolSupport;
        this.nodeService = nodeService;
        this.projectInfoCacheService = projectInfoCacheService;
    }

    @Override
    public String name() {
        return "jpom_projects";
    }

    @Override
    public String description() {
        return "列出当前登录用户可访问的 Jpom 项目（只读）；可按 workspaceId、nodeId、keyword 过滤";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{\"workspaceId\":{\"type\":\"string\",\"description\":\"可选的工作空间 ID\"},\"nodeId\":{\"type\":\"string\",\"description\":\"可选的节点 ID\"},\"keyword\":{\"type\":\"string\",\"description\":\"可选的项目名称关键字\"}}}";
    }

    @Override
    public String execute(ToolCallContext context, JSONObject arguments) {
        UserModel user = toolSupport.requireUser(context);
        if (user == null) {
            return ToolSupport.error("未找到当前登录用户，无法访问");
        }
        String workspaceId = arguments == null ? null : StrUtil.trim(arguments.getString("workspaceId"));
        String nodeId = arguments == null ? null : StrUtil.trim(arguments.getString("nodeId"));
        String keyword = arguments == null ? null : StrUtil.trim(arguments.getString("keyword"));
        if (StrUtil.isNotBlank(workspaceId) && !toolSupport.canAccessWorkspace(user, workspaceId)) {
            return ToolSupport.error("无权限访问该工作空间：" + workspaceId);
        }
        if (StrUtil.isNotBlank(nodeId)) {
            NodeModel node = nodeService.getByKey(nodeId);
            if (node == null) {
                return ToolSupport.error("节点不存在：" + nodeId);
            }
            if (!toolSupport.canAccessWorkspace(user, node.getWorkspaceId())) {
                return ToolSupport.error("无权限访问该节点：" + nodeId);
            }
            if (StrUtil.isNotBlank(workspaceId) && !StrUtil.equals(workspaceId, node.getWorkspaceId())) {
                return ToolSupport.error("节点不属于指定工作空间：" + nodeId);
            }
            workspaceId = node.getWorkspaceId();
        }
        Entity where = Entity.create();
        if (StrUtil.isNotBlank(workspaceId)) {
            where.set("workspaceId", workspaceId);
        } else {
            List<String> ids = toolSupport.accessibleWorkspaceIds(user);
            if (ids.isEmpty()) {
                return ToolSupport.ok(emptyData());
            }
            where.set("workspaceId", ids);
        }
        if (StrUtil.isNotBlank(nodeId)) {
            where.set("nodeId", nodeId);
        }
        List<ProjectInfoCacheModel> list = projectInfoCacheService.listByEntity(where);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (ProjectInfoCacheModel model : list) {
                if (StrUtil.isNotBlank(keyword) && !StrUtil.containsIgnoreCase(model.getName(), keyword)) {
                    continue;
                }
                rows.add(buildRow(model));
                if (rows.size() >= MAX_ROWS) {
                    break;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("truncated", rows.size() >= MAX_ROWS);
        data.put("projects", rows);
        return ToolSupport.ok(data);
    }

    private static JSONObject emptyData() {
        JSONObject data = new JSONObject();
        data.put("total", 0);
        data.put("truncated", false);
        data.put("projects", new ArrayList<>());
        return data;
    }

    private static JSONObject buildRow(ProjectInfoCacheModel model) {
        JSONObject row = new JSONObject();
        row.put("id", model.getId());
        row.put("name", model.getName());
        row.put("nodeId", model.getNodeId());
        row.put("nodeName", model.getNodeName());
        row.put("workspaceId", model.getWorkspaceId());
        row.put("group", model.getGroup());
        row.put("runMode", model.getRunMode());
        return row;
    }
}