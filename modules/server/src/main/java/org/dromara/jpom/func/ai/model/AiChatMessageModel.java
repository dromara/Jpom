/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.ai.model;

import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.jpom.db.TableName;
import org.dromara.jpom.model.BaseDbModel;

/**
 * Jpom 助手对话消息
 *
 * @author jpom
 * @since 2.12.1.1
 */
@EqualsAndHashCode(callSuper = true)
@Data
@TableName(value = "AI_CHAT_MESSAGE", nameKey = "i18n.ai_chat_message.7b2c")
public class AiChatMessageModel extends BaseDbModel {

    /**
     * 所属会话ID
     */
    private String sessionId;

    /**
     * 所属用户ID
     */
    private String userId;

    /**
     * 消息角色：user / assistant
     */
    private String role;

    /**
     * 消息内容
     */
    private String content;

    /**
     * 消息状态：streaming / success / stopped / failed
     */
    private String status;

    /**
     * 失败原因（不含密钥与消息正文）
     */
    private String errorMsg;

    /**
     * 模型名称
     */
    private String model;

    /**
     * 生成耗时（毫秒）
     */
    private Long durationMs;

    /**
     * 思考过程内容（模型返回的 reasoning/thinking）
     */
    private String reasoningContent;

    /**
     * 工具调用记录（JSON 数组：id/name/arguments/status/result/durationMs）
     */
    private String toolCalls;

    /**
     * 输入 token 估算
     */
    private Integer inputTokens;

    /**
     * 输出 token 估算
     */
    private Integer outputTokens;
}
