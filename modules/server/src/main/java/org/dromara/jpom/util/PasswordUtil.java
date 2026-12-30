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
import cn.hutool.crypto.digest.BCrypt;
import org.dromara.jpom.common.CryptoUtil;

import java.util.regex.Pattern;

/**
 * 用户口令的编码与校验。
 * <p>
 * 存储形态只有两种，靠前缀区分，不需要额外的算法标识列：
 * <ul>
 *     <li>历史形态：{@code sha1(口令摘要 + 盐)}，40 位小写十六进制（存量数据）；</li>
 *     <li>当前形态：BCrypt（{@code $2a$} 前缀，60 字符），每个口令独立随机盐。</li>
 * </ul>
 * 存量形态在校验通过后会被透明升级为 BCrypt；升级由调用方落库，本类不做持久化。
 * <p>
 * 形态白名单同时承担注入防护职责：{@code JPOM-USER-TOKEN} 等入口会把该值当作查询条件，
 * 必须拒绝 {@code is not null} 一类的表达式字符串。
 *
 * @author jpom
 * @since 2.11.16
 */
public final class PasswordUtil {

    /**
     * BCrypt 计算强度。cost=10 在常见 VPS 上单次约 50~100ms，兼顾登录体验与离线爆破成本。
     */
    private static final int BCRYPT_COST = 10;

    /**
     * 历史形态：40 位小写十六进制 SHA-1
     */
    private static final Pattern LEGACY_SHA1_PATTERN = Pattern.compile("^[0-9a-f]{40}$");

    /**
     * 当前形态：BCrypt（{@code $2a$}/{@code $2b$}/{@code $2y$} + cost + 53 位 base64 变体字符）
     */
    private static final Pattern BCRYPT_PATTERN = Pattern.compile("^\\$2[aby]\\$[0-9]{2}\\$[./A-Za-z0-9]{53}$");

    private PasswordUtil() {
    }

    /**
     * 是否为历史 SHA-1 形态
     *
     * @param value 存储值
     * @return true 历史形态
     */
    public static boolean isLegacySha1(String value) {
        return value != null && LEGACY_SHA1_PATTERN.matcher(value).matches();
    }

    /**
     * 是否为 BCrypt 形态
     *
     * @param value 存储值
     * @return true BCrypt 形态
     */
    public static boolean isBcrypt(String value) {
        return value != null && BCRYPT_PATTERN.matcher(value).matches();
    }

    /**
     * 是否为受支持的存储形态（用于入口白名单校验）
     *
     * @param value 存储值
     * @return true 受支持
     */
    public static boolean isStoredForm(String value) {
        return isLegacySha1(value) || isBcrypt(value);
    }

    /**
     * 是否需要在本次校验成功后升级存储形态
     *
     * @param storedValue 库中的存储值
     * @return true 需要升级
     */
    public static boolean needsUpgrade(String storedValue) {
        return isLegacySha1(storedValue);
    }

    /**
     * 生成 BCrypt 存储值（口令原文由调用方传入，本方法不做二次摘要）
     *
     * @param secret 口令（调用方传入的口令摘要或原文）
     * @return BCrypt 存储值
     */
    public static String encode(String secret) {
        if (secret == null) {
            throw new IllegalArgumentException("secret must not be null");
        }
        return BCrypt.hashpw(secret, BCrypt.gensalt(BCRYPT_COST));
    }

    /**
     * 校验 BCrypt 存储值
     *
     * @param secret 口令
     * @param stored BCrypt 存储值
     * @return true 匹配
     */
    public static boolean matches(String secret, String stored) {
        if (secret == null || !isBcrypt(stored)) {
            return false;
        }
        try {
            // BCrypt 校验必须用其自身实现（含盐解析与恒定的块比较），不能先哈希再用字符串比较；
            // 这是「秘密值统一走 CryptoUtil」契约的唯一例外，理由在此说明。
            return BCrypt.checkpw(secret, stored);
        } catch (IllegalArgumentException e) {
            // 存储值形态合法但内容损坏（例如手工改库）时按校验失败处理，不抛出到登录入口
            return false;
        }
    }

    /**
     * 校验历史 SHA-1 存储值：{@code sha1(secret + salt)}
     *
     * @param secret 口令摘要
     * @param stored 历史存储值（40 位 hex）
     * @param salt   盐值
     * @return true 匹配
     */
    public static boolean matchesLegacy(String secret, String stored, String salt) {
        if (secret == null || salt == null || !isLegacySha1(stored)) {
            return false;
        }
        String digest = SecureUtil.sha1(secret + salt);
        return CryptoUtil.constantTimeEquals(digest, stored);
    }
}
