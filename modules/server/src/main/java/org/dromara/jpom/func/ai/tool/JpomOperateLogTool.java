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
import org.dromara.jpom.model.log.UserOperateLogV1;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.dblog.DbUserOperateLogService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 内置工具：查询操作日志（只读，仅超级管理员）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomOperateLogTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final DbUserOperateLogService operateLogService;

    public JpomOperateLogTool(ToolSupport toolSupport, DbUserOperateLogService operateLogService) {
        this.toolSupport = toolSupport;
        this.operateLogService = operateLogService;
    }

    @Override
    public String name() {
        return "jpom_operate_logs";
    }

    @Override
    public String description() {
        return "查询 Jpom 操作日志（只读，仅超级管理员）。可按 workspaceId、userId、classFeature、methodFeature、keyword 过滤";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{\"workspaceId\":{\"type\":\"string\"},\"userId\":{\"type\":\"string\"},\"classFeature\":{\"type\":\"string\"},\"methodFeature\":{\"type\":\"string\"},\"keyword\":{\"type\":\"string\"},\"limit\":{\"type\":\"integer\"}}}";
    }

    @Override
    public String execute(ToolCallContext context, JSONObject arguments) {
        UserModel current = toolSupport.requireUser(context);
        if (current == null) {
            return ToolSupport.error("未找到当前登录用户，无法访问");
        }
        if (!toolSupport.isSuperAdmin(current)) {
            return ToolSupport.error("无权限访问操作日志");
        }
        Entity where = Entity.create();
        if (arguments != null) {
            String workspaceId = arguments.getString("workspaceId");
            if (StrUtil.isNotBlank(workspaceId)) {
                where.set("workspaceId", workspaceId);
            }
            String userId = arguments.getString("userId");
            if (StrUtil.isNotBlank(userId)) {
                where.set("userId", userId);
            }
            String classFeature = arguments.getString("classFeature");
            if (StrUtil.isNotBlank(classFeature)) {
                where.set("classFeature", classFeature);
            }
            String methodFeature = arguments.getString("methodFeature");
            if (StrUtil.isNotBlank(methodFeature)) {
                where.set("methodFeature", methodFeature);
            }
        }
        List<UserOperateLogV1> list = operateLogService.listByEntity(where);
        String keyword = arguments == null ? null : arguments.getString("keyword");
        int limit = ToolSupport.limit(arguments, 30, 100);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (UserOperateLogV1 log : list) {
                if (StrUtil.isNotBlank(keyword) && !StrUtil.containsIgnoreCase(log.getDataName(), keyword)
                    && !StrUtil.containsIgnoreCase(log.getUsername(), keyword)) {
                    continue;
                }
                JSONObject row = new JSONObject();
                row.put("id", log.getId());
                row.put("userId", log.getUserId());
                row.put("username", log.getUsername());
                row.put("ip", log.getIp());
                row.put("ipRegion", log.getIpRegion());
                row.put("optTime", log.getOptTime());
                row.put("optStatus", log.getOptStatus());
                row.put("resultMsg", log.getResultMsg());
                row.put("dataId", log.getDataId());
                row.put("dataName", log.getDataName());
                row.put("classFeature", log.getClassFeature());
                row.put("methodFeature", log.getMethodFeature());
                row.put("workspaceName", log.getWorkspaceName());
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
}
