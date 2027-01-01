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

import cn.keepbx.jpom.model.BaseJsonModel;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Jpom 助手模型配置，存于系统参数表；API Key 仅保存密文，不下发前端
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class AiConfigModel extends BaseJsonModel {

    public static final String ID = "AI_CONFIG";

    /**
     * 总开关，默认关闭
     */
    private Boolean enabled = false;

    /**
     * OpenAI 兼容接口地址，例如 https://api.openai.com/v1
     */
    private String baseUrl;

    /**
     * 模型名称
     */
    private String model;

    /**
     * API Key 密文（仅持久化使用）
     */
    private String apiKeyCipher;

    /**
     * 每用户每分钟最多请求次数
     */
    private Integer rateLimitPerMinute = 20;

    /**
     * 接口协议：openai（OpenAI 兼容，默认）/ anthropic（Anthropic Messages）
     */
    private String protocol = "openai";

    /**
     * 系统提示词（对话上下文指令），为空时使用内置默认提示词
     */
    private String systemPrompt;

    /**
     * 对话上下文最多携带的历史消息条数
     */
    private Integer historyLimit = 20;

    /**
     * 最大输出 token 数
     */
    private Integer maxTokens = 1024;

    /**
     * 温度（输出采样温度，0–2）
     */
    private Double temperature = 0.7d;
}
