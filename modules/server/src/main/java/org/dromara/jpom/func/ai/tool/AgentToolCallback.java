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
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.DefaultToolDefinition;
import org.springframework.ai.tool.definition.ToolDefinition;

/**
 * 把内置 {@link AgentTool} 适配为 Spring AI 的 {@link ToolCallback}；工具上下文（当前用户）在构造时绑定，
 * 不信任模型传入的用户信息。
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Slf4j
public class AgentToolCallback implements ToolCallback {

    private final AgentTool tool;
    private final ToolCallContext context;

    public AgentToolCallback(AgentTool tool, ToolCallContext context) {
        this.tool = tool;
        this.context = context;
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return DefaultToolDefinition.builder()
            .name(tool.name())
            .description(tool.description())
            .inputSchema(tool.inputSchema())
            .build();
    }

    @Override
    public String call(String toolInput) {
        JSONObject arguments;
        if (StrUtil.isBlank(toolInput)) {
            arguments = new JSONObject();
        } else {
            try {
                arguments = JSON.parseObject(toolInput);
            } catch (Exception e) {
                return ToolSupport.error("工具参数不是合法 JSON");
            }
            if (arguments == null) {
                arguments = new JSONObject();
            }
        }
        try {
            return tool.execute(context, arguments);
        } catch (Exception e) {
            log.warn("ai agent tool {} failed", tool.name(), e);
            return ToolSupport.error("工具执行失败");
        }
    }

    @Override
    public String call(String toolInput, ToolContext toolContext) {
        // 工具上下文在构造时已绑定当前登录用户，忽略模型侧传入的上下文
        return call(toolInput);
    }
}