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
 * Jpom 助手会话
 *
 * @author jpom
 * @since 2.12.1.1
 */
@EqualsAndHashCode(callSuper = true)
@Data
@TableName(value = "AI_CHAT_SESSION", nameKey = "i18n.ai_chat_session.3f9a")
public class AiChatSessionModel extends BaseDbModel {

    /**
     * 所属用户ID
     */
    private String userId;

    /**
     * 会话标题（取首条用户消息截断）
     */
    private String title;

    /**
     * 会话使用的模型名称
     */
    private String model;

    /**
     * 最近一条消息时间（毫秒）
     */
    private Long lastMessageTime;

    /**
     * 会话使用的提供商 ID
     */
    private String providerId;

    /**
     * 会话的思考模式级别：off / low / medium / high
     */
    private String thinking;

    /**
     * 会话级系统提示词（为空时使用全局系统提示词）
     */
    private String systemPrompt;

    /**
     * 自动压缩后的上下文摘要
     */
    private String summary;

    /**
     * 摘要覆盖到的最后一条消息时间（毫秒）
     */
    private Long summaryUpTo;

    /**
     * 会话模式：readonly（默认，仅只读工具）/ operate（操作模式，可使用写工具）
     */
    private String mode;
}
