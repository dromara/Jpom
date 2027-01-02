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
 * Jpom 助手模型调用日志：记录谁在什么时候调用了哪个模型、消耗多少 token、耗时与结果
 *
 * @author jpom
 * @since 2.12.1.1
 */
@EqualsAndHashCode(callSuper = true)
@Data
@TableName(value = "AI_CHAT_CALL_LOG", nameKey = "i18n.ai_call_log.4c7a")
public class AiChatCallLog extends BaseDbModel {

    private String userId;
    private String username;
    private String workspaceId;
    private String sessionId;
    private String messageId;
    private String providerId;
    private String providerName;
    private String model;
    private String thinking;
    /**
     * 会话模式：readonly / operate
     */
    private String mode;
    /**
     * 结果：success / stopped / failed
     */
    private String status;
    private String errorMsg;
    private Long durationMs;
    private Integer inputTokens;
    private Integer outputTokens;
    private Integer toolCount;
    private String ip;
    private String userAgent;
}
