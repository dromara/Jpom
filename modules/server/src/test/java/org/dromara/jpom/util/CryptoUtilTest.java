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

import org.dromara.jpom.common.CryptoUtil;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link CryptoUtil} 行为基线：字符表、长度、区间、常量时间比对语义
 *
 * @author jpom
 * @since 2.11.16
 */
public class CryptoUtilTest {

    @Test
    public void randomStringCharsetAndLength() {
        Set<String> samples = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String value = CryptoUtil.randomString(16);
            assertEquals(16, value.length());
            assertTrue(value.matches("[a-z0-9]{16}"), value);
            samples.add(value);
        }
        // 强随机下 200 个 16 位样本不应出现重复（重复说明随机源退化）
        assertEquals(200, samples.size());
    }

    @Test
    public void randomBase32IsStandardAlphabet() {
        boolean hasDigit = false;
        for (int i = 0; i < 200; i++) {
            String secret = CryptoUtil.randomBase32(32);
            assertEquals(32, secret.length());
            // 标准 Base32：A-Z 与 2-7，第三方认证器才能直接导入
            assertTrue(secret.matches("[A-Z2-7]{32}"), secret);
            if (secret.matches(".*[2-7].*")) {
                hasDigit = true;
            }
        }
        assertTrue(hasDigit, "标准 Base32 字符表应覆盖 2-7");
    }

    @Test
    public void randomNumberAndRandomInt() {
        assertEquals(4, CryptoUtil.randomNumber(4).length());
        assertTrue(CryptoUtil.randomNumber(6).matches("[0-9]{6}"));
        for (int i = 0; i < 1000; i++) {
            int value = CryptoUtil.randomInt(1000, 9999);
            assertTrue(value >= 1000 && value <= 9999, String.valueOf(value));
        }
        assertEquals(7, CryptoUtil.randomInt(7, 7));
    }

    @Test
    public void randomUuidIs32HexAndUnique() {
        Set<String> samples = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            String uuid = CryptoUtil.randomUuid();
            assertTrue(uuid.matches("[0-9a-f]{32}"), uuid);
            samples.add(uuid);
        }
        assertEquals(1000, samples.size());
    }

    @Test
    public void constantTimeEqualsSemantics() {
        assertTrue(CryptoUtil.constantTimeEquals("abc123", "abc123"));
        assertFalse(CryptoUtil.constantTimeEquals("abc123", "abc124"));
        assertFalse(CryptoUtil.constantTimeEquals("abc123", "abc1234"));
        // 秘密值比较时，两侧都为空不算通过（与 StrUtil.equals(null, null) 不同，这是有意的收紧）
        assertFalse(CryptoUtil.constantTimeEquals(null, null));
        assertFalse(CryptoUtil.constantTimeEquals(null, "abc"));
        assertFalse(CryptoUtil.constantTimeEquals("abc", null));
        assertTrue(CryptoUtil.constantTimeEquals("", ""));
        assertNotEquals(null, CryptoUtil.constantTimeEquals("a", "b"));
    }
}
