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

/**
 * Jpom 助手单个模型的配置（归属某个 API 提供商）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Data
public class AiModelConfig {

    /**
     * 模型 ID（发送给模型服务的 model 字段）
     */
    private String id;

    /**
     * 模型显示名（为空时显示 id）
     */
    private String name;

    /**
     * 该模型的上下文窗口大小（token），为空时使用全局 contextWindow
     */
    private Integer contextWindow;

    /**
     * 该模型的最大输出 token 数，为空时使用全局 maxTokens
     */
    private Integer maxTokens;

    /**
     * 是否支持思考模式
     */
    private Boolean thinkingSupported = false;

    /**
     * 该模型的温度覆盖（为空时使用全局 temperature）
     */
    private Double temperature;
}
