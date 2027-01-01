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
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.node.NodeService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 内置工具：列出当前用户可访问工作空间下的节点（只读）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomNodeTool implements AgentTool {

    private static final int MAX_ROWS = 50;

    private final ToolSupport toolSupport;
    private final NodeService nodeService;

    public JpomNodeTool(ToolSupport toolSupport, NodeService nodeService) {
        this.toolSupport = toolSupport;
        this.nodeService = nodeService;
    }

    @Override
    public String name() {
        return "jpom_nodes";
    }

    @Override
    public String description() {
        return "列出当前登录用户可访问工作空间下的 Jpom 节点（只读）；可传入 workspaceId 限定工作空间，不传则返回全部可访问工作空间的节点";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{\"workspaceId\":{\"type\":\"string\",\"description\":\"可选的工作空间 ID\"}}}";
    }

    @Override
    public String execute(ToolCallContext context, JSONObject arguments) {
        UserModel user = toolSupport.requireUser(context);
        if (user == null) {
            return ToolSupport.error("未找到当前登录用户，无法访问");
        }
        String workspaceId = arguments == null ? null : StrUtil.trim(arguments.getString("workspaceId"));
        List<String> workspaceIds;
        if (StrUtil.isNotBlank(workspaceId)) {
            if (!toolSupport.canAccessWorkspace(user, workspaceId)) {
                return ToolSupport.error("无权限访问该工作空间：" + workspaceId);
            }
            workspaceIds = Collections.singletonList(workspaceId);
        } else {
            workspaceIds = toolSupport.accessibleWorkspaceIds(user);
        }
        List<JSONObject> rows = new ArrayList<>();
        outer:
        for (String id : workspaceIds) {
            Entity where = Entity.create();
            where.set("workspaceId", id);
            List<NodeModel> nodes = nodeService.listByEntity(where);
            if (nodes == null) {
                continue;
            }
            for (NodeModel node : nodes) {
                rows.add(buildRow(node));
                if (rows.size() >= MAX_ROWS) {
                    break outer;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("truncated", rows.size() >= MAX_ROWS);
        data.put("nodes", rows);
        return ToolSupport.ok(data);
    }

    private static JSONObject buildRow(NodeModel node) {
        JSONObject row = new JSONObject();
        row.put("id", node.getId());
        row.put("name", node.getName());
        row.put("workspaceId", node.getWorkspaceId());
        row.put("group", node.getGroup());
        row.put("protocol", node.getProtocol());
        row.put("url", node.getUrl());
        row.put("openStatus", node.getOpenStatus());
        row.put("projectCount", node.getJpomProjectCount());
        return row;
    }
}