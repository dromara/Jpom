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

import cn.hutool.crypto.SecureUtil;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 口令存储形态与校验基线：BCrypt 新形态、历史 SHA-1 兼容、注入白名单、升级判定
 *
 * @author jpom
 * @since 2.11.16
 */
public class PasswordUtilTest {

    /**
     * 前端始终传 sha1(明文)，服务端收到的就是 40 位十六进制摘要
     */
    private static final String SECRET = SecureUtil.sha1("Poc123456");

    @Test
    public void encodeProducesBcrypt() {
        String stored = PasswordUtil.encode(SECRET);
        assertEquals(60, stored.length());
        assertTrue(stored.startsWith("$2a$"), stored);
        assertTrue(PasswordUtil.isBcrypt(stored));
        assertFalse(PasswordUtil.isLegacySha1(stored));
        assertTrue(PasswordUtil.isStoredForm(stored));
        // 列宽 100，存储值必须放得下（否则要改表结构）
        assertTrue(stored.length() <= 100);
    }

    @Test
    public void bcryptRoundTrip() {
        String stored = PasswordUtil.encode(SECRET);
        assertTrue(PasswordUtil.matches(SECRET, stored));
        assertFalse(PasswordUtil.matches(SecureUtil.sha1("Poc1234567"), stored));
        assertFalse(PasswordUtil.matches(null, stored));
        // 每次编码盐不同
        assertNotEquals(stored, PasswordUtil.encode(SECRET));
        // 损坏的 BCrypt 值不应抛出到登录入口
        assertFalse(PasswordUtil.matches(SECRET, "$2a$10$broken"));
    }

    @Test
    public void legacySha1StillVerifies() {
        String salt = "abcd1234-1700000000000";
        String legacyStored = SecureUtil.sha1(SECRET + salt);
        assertTrue(PasswordUtil.isLegacySha1(legacyStored));
        assertTrue(PasswordUtil.matchesLegacy(SECRET, legacyStored, salt));
        assertFalse(PasswordUtil.matchesLegacy(SecureUtil.sha1("other"), legacyStored, salt));
        // 盐缺失时不通过（无盐计算等于换了一种算法）
        assertFalse(PasswordUtil.matchesLegacy(SECRET, legacyStored, null));
        // 历史值不满足 BCrypt 校验
        assertFalse(PasswordUtil.matches(SECRET, legacyStored));
    }

    /**
     * 反证：升级后旧代码的校验公式必然失败，因此「透明升级」必须存在，
     * 否则升级过的账号会在旧逻辑下无法登录。
     */
    @Test
    public void legacyFormulaCannotVerifyBcryptStoredValue() {
        String stored = PasswordUtil.encode(SECRET);
        String salt = "abcd1234-1700000000000";
        assertNotEquals(stored, SecureUtil.sha1(SECRET + salt));
        assertFalse(PasswordUtil.isLegacySha1(stored));
        assertTrue(PasswordUtil.needsUpgrade(SecureUtil.sha1(SECRET + salt)));
        assertFalse(PasswordUtil.needsUpgrade(stored));
        assertFalse(PasswordUtil.needsUpgrade(null));
    }

    /**
     * AC-6：存量 SHA-1 校验通过 → 判定需要升级 → 升级后 BCrypt 可用、旧形态不再匹配
     */
    @Test
    public void legacyVerifyThenUpgrade() {
        String salt = "abcd1234-1700000000000";
        String legacyStored = SecureUtil.sha1(SECRET + salt);
        assertTrue(PasswordUtil.matchesLegacy(SECRET, legacyStored, salt));
        assertTrue(PasswordUtil.needsUpgrade(legacyStored));
        String upgraded = PasswordUtil.encode(SECRET);
        assertTrue(PasswordUtil.matches(SECRET, upgraded));
        assertFalse(PasswordUtil.needsUpgrade(upgraded));
        assertFalse(PasswordUtil.matches(SECRET, legacyStored));
    }

    /**
     * AC-7：错误口令不通过校验（调用方因此不会执行升级），库值形态保持「待升级」
     */
    @Test
    public void wrongSecretNotUpgraded() {
        String salt = "abcd1234-1700000000000";
        String legacyStored = SecureUtil.sha1(SECRET + salt);
        String wrong = SecureUtil.sha1("WrongPass");
        assertFalse(PasswordUtil.matchesLegacy(wrong, legacyStored, salt));
        assertFalse(PasswordUtil.matches(wrong, legacyStored));
        assertTrue(PasswordUtil.needsUpgrade(legacyStored));
    }

    @Test
    public void storedFormWhitelistBlocksConditionExpressions() {
        String[] rejected = {"is not null", "is null", "= null", "> 0", "in (1,2)", "like %a%", "", "   ",
            SECRET + " ", SecureUtil.md5("Poc123456"), SECRET + "0", "$2a$10$broken"};
        for (String value : rejected) {
            assertFalse(PasswordUtil.isStoredForm(value), value);
        }
        assertTrue(PasswordUtil.isStoredForm(SECRET));
        // 合法 BCrypt 形态（固定样例，避免测试里再跑一次慢哈希）
        assertTrue(PasswordUtil.isStoredForm("$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy"));
    }
}
