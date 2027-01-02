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
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.build.ExecutionRegistry;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.pipeline.PipelineRunner;
import org.dromara.jpom.pipeline.model.PipelineInfoModel;
import org.dromara.jpom.pipeline.service.PipelineInfoService;
import org.springframework.stereotype.Component;

/**
 * 写操作工具：运行/取消流水线（仅在会话操作模式下可用，需当前用户具备 EXECUTE 权限）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class JpomPipelineWriteTool implements AgentTool {

    private final ToolSupport toolSupport;
    private final PipelineInfoService pipelineInfoService;
    private final PipelineRunner pipelineRunner;

    public JpomPipelineWriteTool(ToolSupport toolSupport, PipelineInfoService pipelineInfoService, PipelineRunner pipelineRunner) {
        this.toolSupport = toolSupport;
        this.pipelineInfoService = pipelineInfoService;
        this.pipelineRunner = pipelineRunner;
    }

    @Override
    public String name() {
        return "jpom_pipeline_actions";
    }

    @Override
    public String description() {
        return "对 Jpom 流水线执行写操作（仅会话操作模式可用）：action=run 运行流水线（pipelineId，可选 remark）；action=cancel 取消运行（pipelineId）";
    }

    @Override
    public String inputSchema() {
        return "{\"type\":\"object\",\"properties\":{\"action\":{\"type\":\"string\",\"description\":\"run / cancel\"},\"pipelineId\":{\"type\":\"string\"},\"remark\":{\"type\":\"string\"}}}";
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
        String pipelineId = arguments == null ? null : StrUtil.trim(arguments.getString("pipelineId"));
        if (StrUtil.isBlank(pipelineId)) {
            return ToolSupport.error("pipelineId 不能为空");
        }
        PipelineInfoModel item = pipelineInfoService.getByKey(pipelineId);
        if (item == null || !toolSupport.canAccessWorkspace(user, item.getWorkspaceId())) {
            return ToolSupport.error("无权限访问该流水线或流水线不存在");
        }
        if (!toolSupport.canExecute(user, item.getWorkspaceId())) {
            return ToolSupport.error("无权限执行流水线操作");
        }
        String action = arguments == null ? "run" : StrUtil.blankToDefault(arguments.getString("action"), "run");
        if ("cancel".equals(action)) {
            ExecutionRegistry.CancelOutcome outcome = pipelineRunner.cancel(pipelineId);
            JSONObject data = new JSONObject();
            data.put("pipelineId", pipelineId);
            data.put("outcome", outcome == null ? "" : outcome.name());
            return ToolSupport.ok(data);
        }
        try {
            String runId = pipelineRunner.start(pipelineId, user, StrUtil.blankToDefault(arguments.getString("remark"), StrUtil.EMPTY));
            JSONObject data = new JSONObject();
            data.put("pipelineId", pipelineId);
            data.put("runId", runId);
            return ToolSupport.ok(data);
        } catch (Exception e) {
            return ToolSupport.error(StrUtil.blankToDefault(e.getMessage(), "运行流水线失败"));
        }
    }
}
