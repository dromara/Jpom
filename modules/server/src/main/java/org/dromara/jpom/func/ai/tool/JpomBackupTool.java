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
import org.dromara.jpom.model.data.BackupInfoModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.dblog.BackupInfoService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 内置工具：查询数据备份记录（只读，仅超级管理员）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomBackupTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final BackupInfoService backupInfoService;

    public JpomBackupTool(ToolSupport toolSupport, BackupInfoService backupInfoService) {
        this.toolSupport = toolSupport;
        this.backupInfoService = backupInfoService;
    }

    @Override
    public String name() {
        return "jpom_backups";
    }

    @Override
    public String description() {
        return "查询 Jpom 数据备份记录（只读，仅超级管理员）。action=list 列出备份记录（可按 keyword 过滤）";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{\"action\":{\"type\":\"string\",\"description\":\"list\"},\"keyword\":{\"type\":\"string\"},\"limit\":{\"type\":\"integer\"}}}";
    }

    @Override
    public String execute(ToolCallContext context, JSONObject arguments) {
        UserModel user = toolSupport.requireUser(context);
        if (user == null) {
            return ToolSupport.error("未找到当前登录用户，无法访问");
        }
        if (!toolSupport.isSuperAdmin(user)) {
            return ToolSupport.error("无权限访问备份记录");
        }
        List<BackupInfoModel> list = backupInfoService.listByEntity(Entity.create());
        String keyword = arguments == null ? null : arguments.getString("keyword");
        int limit = ToolSupport.limit(arguments, 30, 100);
        List<JSONObject> rows = new ArrayList<>();
        if (list != null) {
            for (BackupInfoModel model : list) {
                if (StrUtil.isNotBlank(keyword) && !StrUtil.containsIgnoreCase(model.getName(), keyword)) {
                    continue;
                }
                JSONObject row = new JSONObject();
                row.put("id", model.getId());
                row.put("name", model.getName());
                row.put("backupType", model.getBackupType());
                row.put("fileSize", model.getFileSize());
                row.put("status", model.getStatus());
                row.put("version", model.getVersion());
                row.put("baleTimeStamp", model.getBaleTimeStamp());
                row.put("fileExist", model.getFileExist());
                rows.add(row);
                if (rows.size() >= limit) {
                    break;
                }
            }
        }
        JSONObject data = new JSONObject();
        data.put("total", rows.size());
        data.put("backups", rows);
        return ToolSupport.ok(data);
    }
}
