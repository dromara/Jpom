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
import org.dromara.jpom.model.docker.DockerInfoModel;
import org.dromara.jpom.model.docker.DockerSwarmInfoMode;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.docker.DockerInfoService;
import org.dromara.jpom.service.docker.DockerSwarmInfoService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 内置工具：查询 Docker 节点与集群（只读，不返回凭据）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomDockerTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final DockerInfoService dockerInfoService;
    private final DockerSwarmInfoService dockerSwarmInfoService;

    public JpomDockerTool(ToolSupport toolSupport, DockerInfoService dockerInfoService, DockerSwarmInfoService dockerSwarmInfoService) {
        this.toolSupport = toolSupport;
        this.dockerInfoService = dockerInfoService;
        this.dockerSwarmInfoService = dockerSwarmInfoService;
    }

    @Override
    public String name() {
        return "jpom_docker";
    }

    @Override
    public String description() {
        return "查询 Jpom Docker 配置与集群信息（只读）。action=list 列出 Docker 节点；action=swarm 列出 Docker 集群";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{\"action\":{\"type\":\"string\",\"description\":\"list / swarm\"},\"workspaceId\":{\"type\":\"string\"},\"keyword\":{\"type\":\"string\"},\"limit\":{\"type\":\"integer\"}}}";
    }

    @Override
    public String execute(ToolCallContext context, JSONObject arguments) {
        UserModel user = toolSupport.requireUser(context);
        if (user == null) {
            return ToolSupport.error("未找到当前登录用户，无法访问");
        }
        String action = arguments == null ? "list" : StrUtil.blankToDefault(arguments.getString("action"), "list");
        if ("swarm".equals(action)) {
            return this.swarm(user, arguments);
        }
        return this.list(user, arguments);
    }

    private String list(UserModel user, JSONObject arguments) {
        List<String> ids = this.workspaceIds(user, arguments.getString("workspaceId"));
        if (ids == null) {
            return ToolSupport.error("无权限访问该工作空间");
        }
        if (ids.isEmpty()) {
            return ToolSupport.ok(empty("dockerList"));
        }
        Entity where = Entity.create();
        where.set("workspaceId", ids);
        List<DockerInfoModel> list = dockerInfoService.listByEntity(where);
        String keyword = arguments.getString("keyword");
        int limit = ToolSupport.limit(arguments, 50, 200);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (DockerInfoModel model : list) {
                if (StrUtil.isNotBlank(keyword) && !StrUtil.containsIgnoreCase(model.getName(), keyword)) {
                    continue;
                }
                JSONObject row = new JSONObject();
                row.put("id", model.getId());
                row.put("name", model.getName());
                row.put("workspaceId", model.getWorkspaceId());
                row.put("host", model.getHost());
                row.put("swarmId", model.getSwarmId());
                row.put("tags", model.getTags());
                row.put("lastHeartbeatTime", model.getLastHeartbeatTime());
                row.put("heartbeatTimeout", model.getHeartbeatTimeout());
                rows.add(row);
                if (rows.size() >= limit) {
                    break;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("dockerList", rows);
        return ToolSupport.ok(data);
    }

    private String swarm(UserModel user, JSONObject arguments) {
        List<String> ids = this.workspaceIds(user, arguments.getString("workspaceId"));
        if (ids == null) {
            return ToolSupport.error("无权限访问该工作空间");
        }
        if (ids.isEmpty()) {
            return ToolSupport.ok(empty("swarmList"));
        }
        Entity where = Entity.create();
        where.set("workspaceId", ids);
        List<DockerSwarmInfoMode> list = dockerSwarmInfoService.listByEntity(where);
        int limit = ToolSupport.limit(arguments, 50, 200);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (DockerSwarmInfoMode model : list) {
                JSONObject row = new JSONObject();
                row.put("id", model.getId());
                row.put("name", model.getName());
                row.put("workspaceId", model.getWorkspaceId());
                row.put("swarmId", model.getSwarmId());
                row.put("tag", model.getTag());
                rows.add(row);
                if (rows.size() >= limit) {
                    break;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("swarmList", rows);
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
