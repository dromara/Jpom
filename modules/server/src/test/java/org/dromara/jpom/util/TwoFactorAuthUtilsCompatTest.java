/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 两步验证密钥兼容性：新密钥为标准 Base32；历史 26 字母密钥仍可校验
 *
 * @author jpom
 * @since 2.11.16
 */
public class TwoFactorAuthUtilsCompatTest {

    /**
     * 2.11.16 及更早版本生成的密钥形态：32 位小写字母（Hutool BASE_CHAR），非标准 Base32 表
     */
    private static final String LEGACY_SECRET = "abcdefghijklmnopqrstuvwxyzabcdef";

    @Test
    public void newSecretIsStandardBase32() {
        boolean hasBase32Digit = false;
        for (int i = 0; i < 50; i++) {
            String secret = TwoFactorAuthUtils.generateTFAKey();
            assertTrue(secret.matches("[A-Z2-7]{32}"), secret);
            if (secret.matches(".*[2-7].*")) {
                // 只含 A-Z 的老实现也满足上面的正则，必须额外确认覆盖了 2-7
                hasBase32Digit = true;
            }
            // 新密钥自身的 TOTP 校验必须成立
            String code = TwoFactorAuthUtils.generateTFACode(secret);
            assertTrue(TwoFactorAuthUtils.validateTFACode(secret, code));
        }
        assertTrue(hasBase32Digit, "密钥应覆盖标准 Base32 的 2-7 字符");
    }

    @Test
    public void legacySecretStillValidates() {
        // 存量绑定不能被升级打断：旧密钥生成的动态码必须继续通过校验
        String code = TwoFactorAuthUtils.generateTFACode(LEGACY_SECRET);
        assertTrue(TwoFactorAuthUtils.validateTFACode(LEGACY_SECRET, code));
    }

    @Test
    public void wrongCodeIsRejected() {
        String code = TwoFactorAuthUtils.generateTFACode(LEGACY_SECRET);
        char last = code.charAt(code.length() - 1);
        String wrong = code.substring(0, code.length() - 1) + (last == '9' ? '0' : (char) (last + 1));
        assertFalse(TwoFactorAuthUtils.validateTFACode(LEGACY_SECRET, wrong));
    }

    @Test
    public void otpAuthUrlKeepsSecret() {
        String secret = TwoFactorAuthUtils.generateTFAKey();
        String url = TwoFactorAuthUtils.generateOtpAuthUrl("user", secret);
        assertTrue(url.contains(secret));
        assertTrue(url.startsWith("otpauth://totp/"));
    }
}
