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

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Jpom 助手内置能力说明（内置「官方 skill」：能力清单 + 安全规范），随系统提示词一起发送给模型
 *
 * @author jpom
 * @since 2.12.1.1
 */
public final class AiBuiltinSkill {

    private static final String RESOURCE = "/ai/jpom-ops-skill.md";
    private static final String FALLBACK = "你可以调用 Jpom 内置只读工具（权限跟随当前登录用户）。工具返回无权限时如实告知用户，不要编造数据或尝试绕过。";
    private static volatile String cached;

    private AiBuiltinSkill() {
    }

    public static String text() {
        String value = cached;
        if (value != null) {
            return value;
        }
        synchronized (AiBuiltinSkill.class) {
            if (cached == null) {
                cached = load();
            }
            return cached;
        }
    }

    private static String load() {
        try (InputStream inputStream = AiBuiltinSkill.class.getResourceAsStream(RESOURCE)) {
            if (inputStream == null) {
                return FALLBACK;
            }
            return new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return FALLBACK;
        }
    }
}