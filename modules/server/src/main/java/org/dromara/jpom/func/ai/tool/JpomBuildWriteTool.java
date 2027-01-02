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
import cn.keepbx.jpom.IJsonMessage;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.build.BuildExecuteService;
import org.dromara.jpom.build.ExecutionRegistry;
import org.dromara.jpom.model.BaseEnum;
import org.dromara.jpom.model.data.BuildInfoModel;
import org.dromara.jpom.model.enums.BuildStatus;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.dblog.BuildInfoService;
import org.springframework.stereotype.Component;

/**
 * 写操作工具：触发/取消在线构建（仅在会话操作模式下可用，需当前用户具备 EXECUTE 权限）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomBuildWriteTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final BuildInfoService buildInfoService;
    private final BuildExecuteService buildExecuteService;

    public JpomBuildWriteTool(ToolSupport toolSupport, BuildInfoService buildInfoService, BuildExecuteService buildExecuteService) {
        this.toolSupport = toolSupport;
        this.buildInfoService = buildInfoService;
        this.buildExecuteService = buildExecuteService;
    }

    @Override
    public String name() {
        return "jpom_build_actions";
    }

    @Override
    public String description() {
        return "对 Jpom 在线构建执行写操作（仅会话操作模式可用）：action=start 触发一次构建（buildId，可选 remark）；action=cancel 取消正在进行的构建（buildId）";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{\"action\":{\"type\":\"string\",\"description\":\"start / cancel\"},\"buildId\":{\"type\":\"string\"},\"remark\":{\"type\":\"string\"}}}";
    }

    @Override
    public boolean readOnly() {
        return false;
    }

    @Override
    public String execute(ToolCallContext context, JSONObject arguments) {
        UserModel user = toolSupport.requireUser(context);
        if (user == null) {
            return ToolSupport.error("未找到当前登录用户，无法访问");
        }
        String buildId = arguments == null ? null : StrUtil.trim(arguments.getString("buildId"));
        if (StrUtil.isBlank(buildId)) {
            return ToolSupport.error("buildId 不能为空");
        }
        BuildInfoModel item = buildInfoService.getByKey(buildId);
        if (item == null || !toolSupport.canAccessWorkspace(user, item.getWorkspaceId())) {
            return ToolSupport.error("无权限访问该构建或构建不存在");
        }
        if (!toolSupport.canExecute(user, item.getWorkspaceId())) {
            return ToolSupport.error("无权限执行构建操作");
        }
        String action = arguments == null ? "start" : StrUtil.blankToDefault(arguments.getString("action"), "start");
        if ("cancel".equals(action)) {
            return this.cancel(item);
        }
        return this.start(user, item, arguments.getString("remark"));
    }

    private String start(UserModel user, BuildInfoModel item, String remark) {
        try {
            IJsonMessage<Integer> result = buildExecuteService.start(item.getId(), user, null, 0,
                StrUtil.blankToDefault(remark, StrUtil.EMPTY), new Object[0]);
            JSONObject data = new JSONObject();
            data.put("buildId", item.getId());
            data.put("buildNumberId", result.getData());
            data.put("message", result.getMsg());
            return ToolSupport.ok(data);
        } catch (Exception e) {
            return ToolSupport.error(StrUtil.blankToDefault(e.getMessage(), "触发构建失败"));
        }
    }

    private String cancel(BuildInfoModel item) {
        BuildStatus nowStatus = BaseEnum.getEnum(BuildStatus.class, item.getStatus());
        if (nowStatus == null || !nowStatus.isProgress()) {
            return ToolSupport.ok(message("构建当前不在进行中"));
        }
        BuildExecuteService.markCancelRequested(item.getId());
        if (!ExecutionRegistry.get(item.getId()).isPresent()) {
            buildInfoService.updateStatus(item.getId(), BuildStatus.AbnormalShutdown, "构建取消时未找到执行体");
            JSONObject data = new JSONObject();
            data.put("buildId", item.getId());
            data.put("cancelled", false);
            data.put("message", "未找到正在执行的构建，已按异常关闭记录");
            return ToolSupport.ok(data);
        }
        buildInfoService.updateStatus(item.getId(), BuildStatus.CancelRequested, "Jpom 助手操作模式取消构建");
        ExecutionRegistry.CancelOutcome outcome = ExecutionRegistry.requestCancel(item.getId(), "Jpom 助手操作模式取消构建");
        JSONObject data = new JSONObject();
        data.put("buildId", item.getId());
        data.put("cancelled", true);
        data.put("outcome", outcome == null ? "" : outcome.name());
        data.put("message", "已提交取消请求");
        return ToolSupport.ok(data);
    }

    private static JSONObject message(String message) {
        JSONObject data = new JSONObject();
        data.put("message", message);
        return data;
    }
}
