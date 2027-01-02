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
import org.dromara.jpom.model.log.MonitorNotifyLog;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.dblog.DbMonitorNotifyLogService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 内置工具：查询监控通知记录（只读）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomMonitorNotifyLogTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final DbMonitorNotifyLogService notifyLogService;

    public JpomMonitorNotifyLogTool(ToolSupport toolSupport, DbMonitorNotifyLogService notifyLogService) {
        this.toolSupport = toolSupport;
        this.notifyLogService = notifyLogService;
    }

    @Override
    public String name() {
        return "jpom_monitor_notify_logs";
    }

    @Override
    public String description() {
        return "查询 Jpom 监控通知记录（只读）。可按 workspaceId、monitorId、keyword 过滤";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{\"workspaceId\":{\"type\":\"string\"},\"monitorId\":{\"type\":\"string\"},\"keyword\":{\"type\":\"string\"},\"limit\":{\"type\":\"integer\"}}}";
    }

    @Override
    public String execute(ToolCallContext context, JSONObject arguments) {
        UserModel user = toolSupport.requireUser(context);
        if (user == null) {
            return ToolSupport.error("未找到当前登录用户，无法访问");
        }
        List<String> ids = this.workspaceIds(user, arguments == null ? null : arguments.getString("workspaceId"));
        if (ids == null) {
            return ToolSupport.error("无权限访问该工作空间");
        }
        if (ids.isEmpty()) {
            return ToolSupport.ok(empty());
        }
        Entity where = Entity.create();
        where.set("workspaceId", ids);
        if (arguments != null && StrUtil.isNotBlank(arguments.getString("monitorId"))) {
            where.set("monitorId", arguments.getString("monitorId"));
        }
        List<MonitorNotifyLog> list = notifyLogService.listByEntity(where);
        String keyword = arguments == null ? null : arguments.getString("keyword");
        int limit = ToolSupport.limit(arguments, 30, 100);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (MonitorNotifyLog log : list) {
                if (StrUtil.isNotBlank(keyword) && !StrUtil.containsIgnoreCase(log.getTitle(), keyword)) {
                    continue;
                }
                JSONObject row = new JSONObject();
                row.put("id", log.getId());
                row.put("workspaceId", log.getWorkspaceId());
                row.put("monitorId", log.getMonitorId());
                row.put("monitorType", log.getMonitorType());
                row.put("targetName", log.getTargetName());
                row.put("title", log.getTitle());
                row.put("content", StrUtil.sub(log.getContent(), 0, 1000));
                row.put("status", log.getStatus());
                row.put("notifyStyle", log.getNotifyStyle());
                row.put("notifyStatus", log.getNotifyStatus());
                row.put("notifyObject", log.getNotifyObject());
                row.put("notifyError", log.getNotifyError());
                row.put("createTime", log.getCreateTime());
                rows.add(row);
                if (rows.size() >= limit) {
                    break;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("notifyLogs", rows);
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
        data.put("notifyLogs", new ArrayList<>());
        return data;
    }
}
