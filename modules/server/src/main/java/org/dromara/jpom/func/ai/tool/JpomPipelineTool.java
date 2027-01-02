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
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.pipeline.model.PipelineInfoModel;
import org.dromara.jpom.pipeline.model.PipelineRunModel;
import org.dromara.jpom.pipeline.service.PipelineInfoService;
import org.dromara.jpom.pipeline.service.PipelineRunService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 内置工具：查询流水线与运行记录（只读）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomPipelineTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final PipelineInfoService pipelineInfoService;
    private final PipelineRunService pipelineRunService;

    public JpomPipelineTool(ToolSupport toolSupport, PipelineInfoService pipelineInfoService, PipelineRunService pipelineRunService) {
        this.toolSupport = toolSupport;
        this.pipelineInfoService = pipelineInfoService;
        this.pipelineRunService = pipelineRunService;
    }

    @Override
    public String name() {
        return "jpom_pipelines";
    }

    @Override
    public String description() {
        return "查询 Jpom 流水线与运行记录（只读）。action=list 列出流水线；action=get 查询流水线详情（pipelineId）；action=runs 查询某流水线的运行记录（pipelineId，可按 status 过滤）";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{\"action\":{\"type\":\"string\",\"description\":\"list / get / runs\"},\"workspaceId\":{\"type\":\"string\"},\"pipelineId\":{\"type\":\"string\"},\"status\":{\"type\":\"integer\"},\"keyword\":{\"type\":\"string\"},\"limit\":{\"type\":\"integer\"}}}";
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
        if ("runs".equals(action)) {
            return this.runs(user, arguments);
        }
        return this.list(user, arguments);
    }

    private String get(UserModel user, JSONObject arguments) {
        String pipelineId = arguments.getString("pipelineId");
        if (StrUtil.isBlank(pipelineId)) {
            return ToolSupport.error("pipelineId 不能为空");
        }
        PipelineInfoModel model = pipelineInfoService.getByKey(pipelineId);
        if (model == null || !toolSupport.canAccessWorkspace(user, model.getWorkspaceId())) {
            return ToolSupport.error("无权限访问该流水线或流水线不存在");
        }
        return ToolSupport.ok(row(model));
    }

    private String list(UserModel user, JSONObject arguments) {
        List<String> ids = this.workspaceIds(user, arguments.getString("workspaceId"));
        if (ids == null) {
            return ToolSupport.error("无权限访问该工作空间");
        }
        if (ids.isEmpty()) {
            return ToolSupport.ok(empty("pipelines"));
        }
        Entity where = Entity.create();
        where.set("workspaceId", ids);
        List<PipelineInfoModel> list = pipelineInfoService.listByEntity(where);
        String keyword = arguments.getString("keyword");
        int limit = ToolSupport.limit(arguments, 50, 200);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (PipelineInfoModel model : list) {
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
        data.put("pipelines", rows);
        return ToolSupport.ok(data);
    }

    private String runs(UserModel user, JSONObject arguments) {
        String pipelineId = arguments.getString("pipelineId");
        if (StrUtil.isBlank(pipelineId)) {
            return ToolSupport.error("pipelineId 不能为空");
        }
        PipelineInfoModel pipeline = pipelineInfoService.getByKey(pipelineId);
        if (pipeline == null || !toolSupport.canAccessWorkspace(user, pipeline.getWorkspaceId())) {
            return ToolSupport.error("无权限访问该流水线或流水线不存在");
        }
        List<PipelineRunModel> list = pipelineRunService.listByPipeline(pipelineId);
        Integer status = arguments.getInteger("status");
        int limit = ToolSupport.limit(arguments, 20, 100);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (PipelineRunModel run : list) {
                if (status != null && !status.equals(run.getStatus())) {
                    continue;
                }
                JSONObject row = new JSONObject();
                row.put("id", run.getId());
                row.put("pipelineId", run.getPipelineId());
                row.put("runNumber", run.getRunNumber());
                row.put("status", run.getStatus());
                row.put("statusMsg", run.getStatusMsg());
                row.put("startTime", run.getStartTime());
                row.put("endTime", run.getEndTime());
                row.put("hasLog", run.getHasLog());
                row.put("hasArtifact", run.getHasArtifact());
                rows.add(row);
                if (rows.size() >= limit) {
                    break;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("runs", rows);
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

    private static JSONObject row(PipelineInfoModel model) {
        JSONObject row = new JSONObject();
        row.put("id", model.getId());
        row.put("name", model.getName());
        row.put("workspaceId", model.getWorkspaceId());
        row.put("groupName", model.getGroupName());
        row.put("status", model.getStatus());
        row.put("statusMsg", model.getStatusMsg());
        row.put("lastRunId", model.getLastRunId());
        row.put("runNumber", model.getRunNumber());
        row.put("schemaVersion", model.getSchemaVersion());
        row.put("createTimeMillis", model.getCreateTimeMillis());
        return row;
    }
}
