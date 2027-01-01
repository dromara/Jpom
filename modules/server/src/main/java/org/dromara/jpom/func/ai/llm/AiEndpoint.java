/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.ai.llm;

/**
 * 模型服务端点配置（由 {@code AiConfigService} 按当前配置解析，API Key 已解密）
 *
 * @param protocol    接口协议
 * @param baseUrl     接口地址，例如 https://api.openai.com/v1
 * @param apiKey      API Key 明文（仅内存中传递，不落日志）
 * @param model       模型名称
 * @param maxTokens   最大输出 token 数（发送给模型服务的输出上限）
 * @param temperature 温度（输出采样温度）
 * @author jpom
 * @since 2.12.1.1
 */
public record AiEndpoint(LlmProtocol protocol, String baseUrl, String apiKey, String model, Integer maxTokens, Double temperature) {
}