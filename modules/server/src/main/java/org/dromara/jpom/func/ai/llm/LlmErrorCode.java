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
 * 模型调用错误分类（用于错误映射与审计，不含上游返回的原始内容）
 *
 * @author jpom
 * @since 2.12.1.1
 */
public enum LlmErrorCode {
    /**
     * 未配置模型或总开关未开启
     */
    NOT_CONFIGURED,
    /**
     * 鉴权失败（401/403）
     */
    AUTH_FAILED,
    /**
     * 上游限流或配额不足（429）
     */
    RATE_LIMITED,
    /**
     * 地址或模型不存在（404）
     */
    NOT_FOUND,
    /**
     * 上游返回其他错误
     */
    UPSTREAM_ERROR,
    /**
     * 响应解析失败
     */
    PROTOCOL_ERROR,
    /**
     * 网络连接失败
     */
    NETWORK_ERROR,
    /**
     * 响应超时
     */
    TIMEOUT
}