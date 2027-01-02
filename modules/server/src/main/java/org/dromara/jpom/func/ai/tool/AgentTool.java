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

/**
 * Jpom 助手内置工具契约（只读优先；实现必须以当前登录用户身份判权，fail-closed）
 *
 * @author jpom
 * @since 2.12.1.1
 */
public interface AgentTool {

    /**
     * 工具名（模型侧调用名）
     */
    String name();

    /**
     * 工具说明（给模型看）
     */
    String description();

    /**
     * 入参 JSON Schema 字符串
     */
    String inputSchema();

    /**
     * 是否只读工具；默认只读，写操作工具返回 false（仅在会话开启操作模式时可用）
     */
    default boolean readOnly() {
        return true;
    }

    /**
     * 执行工具：必须使用 {@code context} 中的用户身份判权，越权返回错误 JSON
     *
     * @param context   当前登录用户上下文
     * @param arguments 模型传入的 JSON 参数
     * @return JSON 字符串结果
     */
    String execute(ToolCallContext context, JSONObject arguments);
}
