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

import java.util.ArrayList;
import java.util.List;

/**
 * Jpom 助手 API 提供商配置：一个提供商对应一个协议与地址，可挂多个模型
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Data
public class AiProviderModel {

    /**
     * 提供商 ID（本地生成，会话与默认项引用）
     */
    private String id;

    /**
     * 提供商名称（展示用）
     */
    private String name;

    /**
     * 接口协议：openai（OpenAI 兼容）/ anthropic（Anthropic Messages）
     */
    private String protocol = "openai";

    /**
     * 接口地址
     */
    private String baseUrl;

    /**
     * API Key 密文（仅持久化，不下发前端）
     */
    private String apiKeyCipher;

    /**
     * 是否启用
     */
    private Boolean enabled = true;

    /**
     * 该提供商下的模型列表
     */
    private List<AiModelConfig> models = new ArrayList<>();
}
