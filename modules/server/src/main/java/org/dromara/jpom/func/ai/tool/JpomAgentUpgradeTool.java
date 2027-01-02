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

import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.common.update.AgentUpgradeOverview;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.system.AgentUpgradeOverviewService;
import org.springframework.stereotype.Component;

/**
 * 内置工具：查询 Agent 插件端版本与升级概览（只读，仅超级管理员）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomAgentUpgradeTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final AgentUpgradeOverviewService upgradeOverviewService;

    public JpomAgentUpgradeTool(ToolSupport toolSupport, AgentUpgradeOverviewService upgradeOverviewService) {
        this.toolSupport = toolSupport;
        this.upgradeOverviewService = upgradeOverviewService;
    }

    @Override
    public String name() {
        return "jpom_agent_upgrade";
    }

    @Override
    public String description() {
        return "查询 Jpom Agent 插件端版本与在线升级概览（只读，仅超级管理员）";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{}}";
    }

    @Override
    public String execute(ToolCallContext context, JSONObject arguments) {
        UserModel current = toolSupport.requireUser(context);
        if (current == null) {
            return ToolSupport.error("未找到当前登录用户，无法访问");
        }
        if (!toolSupport.isSuperAdmin(current)) {
            return ToolSupport.error("无权限访问 Agent 升级概览");
        }
        AgentUpgradeOverview overview = upgradeOverviewService.overview();
        JSONObject data = new JSONObject();
        data.put("javaCount", overview.getJavaCount());
        data.put("goCount", overview.getGoCount());
        data.put("unknownCount", overview.getUnknownCount());
        data.put("latestVersion", overview.getLatestVersion());
        data.put("packages", overview.getPackages());
        return ToolSupport.ok(data);
    }
}
