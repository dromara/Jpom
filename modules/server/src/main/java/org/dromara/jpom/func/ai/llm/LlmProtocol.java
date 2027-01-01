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

import cn.hutool.core.util.StrUtil;

/**
 * 模型服务接口协议（协议差异收口在对应客户端实现内）
 *
 * @author jpom
 * @since 2.12.1.1
 */
public enum LlmProtocol {
    /**
     * OpenAI 兼容 Chat Completions：{@code POST {baseUrl}/chat/completions}
     */
    OPENAI_COMPAT("openai"),
    /**
     * Anthropic Messages：{@code POST {baseUrl}/messages}
     */
    ANTHROPIC("anthropic");

    private final String code;

    LlmProtocol(String code) {
        this.code = code;
    }

    public String getCode() {
        return code;
    }

    /**
     * 解析协议代码；空值按默认 OpenAI 兼容，未知值返回 null
     *
     * @param code 协议代码（openai / anthropic）
     * @return 协议，未知返回 null
     */
    public static LlmProtocol parse(String code) {
        if (StrUtil.isBlank(code)) {
            return OPENAI_COMPAT;
        }
        String trim = StrUtil.trim(code);
        for (LlmProtocol protocol : values()) {
            if (protocol.code.equalsIgnoreCase(trim) || protocol.name().equalsIgnoreCase(trim)) {
                return protocol;
            }
        }
        return null;
    }
}