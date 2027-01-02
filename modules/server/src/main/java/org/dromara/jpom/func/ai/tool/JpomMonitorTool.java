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
import org.dromara.jpom.model.data.MonitorModel;
import org.dromara.jpom.model.log.MonitorCheckLogModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.dblog.DbMonitorCheckLogService;
import org.dromara.jpom.service.monitor.MonitorService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 内置工具：查询监控项与检测记录（只读）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomMonitorTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final MonitorService monitorService;
    private final DbMonitorCheckLogService checkLogService;

    public JpomMonitorTool(ToolSupport toolSupport, MonitorService monitorService, DbMonitorCheckLogService checkLogService) {
        this.toolSupport = toolSupport;
        this.monitorService = monitorService;
        this.checkLogService = checkLogService;
    }

    @Override
    public String name() {
        return "jpom_monitors";
    }

    @Override
    public String description() {
        return "查询 Jpom 监控项与检测历史（只读）。action=list 列出监控项（可按 workspaceId、monitorType、keyword 过滤）；action=get 查询监控详情（monitorId）；action=logs 查询检测记录（monitorId 可选）";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{\"action\":{\"type\":\"string\",\"description\":\"list / get / logs\"},\"workspaceId\":{\"type\":\"string\"},\"monitorId\":{\"type\":\"string\"},\"monitorType\":{\"type\":\"string\"},\"keyword\":{\"type\":\"string\"},\"limit\":{\"type\":\"integer\"}}}";
    }

    @Override
    public String execute(ToolCallContext context, JSONObject arguments) {
        UserModel user = toolSupport.requireUser(context);
        if (user == null) {
            return ToolSupport.error("未找到当前登录用户，无法访问");
        }
        String action = arguments == null ? "list" : StrUtil.blankToDefault(arguments.getString("action"), "list");
        if ("get".equals(action)) {
            String monitorId = arguments.getString("monitorId");
            if (StrUtil.isBlank(monitorId)) {
                return ToolSupport.error("monitorId 不能为空");
            }
            MonitorModel model = monitorService.getByKey(monitorId);
            if (model == null || !toolSupport.canAccessWorkspace(user, model.getWorkspaceId())) {
                return ToolSupport.error("无权限访问该监控或监控不存在");
            }
            return ToolSupport.ok(row(model));
        }
        if ("logs".equals(action)) {
            return this.logs(user, arguments);
        }
        return this.list(user, arguments);
    }

    private String list(UserModel user, JSONObject arguments) {
        List<String> ids = this.workspaceIds(user, arguments.getString("workspaceId"));
        if (ids == null) {
            return ToolSupport.error("无权限访问该工作空间");
        }
        if (ids.isEmpty()) {
            return ToolSupport.ok(empty("monitors"));
        }
        Entity where = Entity.create();
        where.set("workspaceId", ids);
        List<MonitorModel> list = monitorService.listByEntity(where);
        String keyword = arguments.getString("keyword");
        String monitorType = arguments.getString("monitorType");
        int limit = ToolSupport.limit(arguments, 50, 200);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (MonitorModel model : list) {
                if (StrUtil.isNotBlank(keyword) && !StrUtil.containsIgnoreCase(model.getName(), keyword)) {
                    continue;
                }
                if (StrUtil.isNotBlank(monitorType) && !StrUtil.equals(monitorType, model.getMonitorType())) {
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
        data.put("monitors", rows);
        return ToolSupport.ok(data);
    }

    private String logs(UserModel user, JSONObject arguments) {
        List<String> ids = this.workspaceIds(user, arguments.getString("workspaceId"));
        if (ids == null) {
            return ToolSupport.error("无权限访问该工作空间");
        }
        if (ids.isEmpty()) {
            return ToolSupport.ok(empty("logs"));
        }
        Entity where = Entity.create();
        where.set("workspaceId", ids);
        String monitorId = arguments.getString("monitorId");
        if (StrUtil.isNotBlank(monitorId)) {
            where.set("monitorId", monitorId);
        }
        List<MonitorCheckLogModel> list = checkLogService.listByEntity(where);
        int limit = ToolSupport.limit(arguments, 30, 100);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (MonitorCheckLogModel log : list) {
                JSONObject row = new JSONObject();
                row.put("id", log.getId());
                row.put("monitorId", log.getMonitorId());
                row.put("monitorType", log.getMonitorType());
                row.put("targetKey", log.getTargetKey());
                row.put("targetName", log.getTargetName());
                row.put("status", log.getStatus());
                row.put("summary", log.getSummary());
                row.put("metrics", log.getMetrics());
                row.put("checkTime", log.getCheckTime());
                rows.add(row);
                if (rows.size() >= limit) {
                    break;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("logs", rows);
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

    private static JSONObject row(MonitorModel model) {
        JSONObject row = new JSONObject();
        row.put("id", model.getId());
        row.put("name", model.getName());
        row.put("workspaceId", model.getWorkspaceId());
        row.put("monitorType", model.getMonitorType());
        row.put("status", model.getStatus());
        row.put("alarm", model.getAlarm());
        row.put("cycle", model.getCycle());
        row.put("execCron", model.getExecCron());
        row.put("notifyUser", model.getNotifyUser());
        row.put("lastCheckTime", model.getLastCheckTime());
        row.put("lastCheckResult", model.getLastCheckResult());
        row.put("createTimeMillis", model.getCreateTimeMillis());
        return row;
    }
}
