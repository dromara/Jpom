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

/**
 * 工具执行上下文：当前登录用户、工作空间与会话模式（来源为服务端登录态，不接受模型传入）
 *
 * @param userId      当前登录用户ID
 * @param workspaceId 当前工作空间
 * @param sessionId   当前会话ID（审计用）
 * @param mode        会话模式：readonly（默认）/ operate（操作模式）
 * @author jpom
 * @since 2.12.1.1
 */
public record ToolCallContext(String userId, String workspaceId, String sessionId, String mode) {

    public ToolCallContext(String userId, String workspaceId, String sessionId) {
        this(userId, workspaceId, sessionId, "readonly");
    }

    public boolean operateMode() {
        return "operate".equalsIgnoreCase(mode);
    }
}
