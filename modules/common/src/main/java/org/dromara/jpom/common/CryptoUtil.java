/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.common;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.UUID;

/**
 * 安全随机与敏感值比对的统一入口。
 * <p>
 * 随机源统一为 {@link SecureRandom}：MFA 密钥、自动生成口令、触发器/节点 Token 这类一旦可预测
 * 就能被直接利用的值，不允许使用 {@code ThreadLocalRandom}（Hutool {@code RandomUtil}、
 * {@code IdUtil.fastSimpleUUID()} 的底层实现）。
 * <p>
 * 比对统一走 {@link #constantTimeEquals(String, String)}：摘要、Token 这类秘密值的比较不做提前返回，
 * 避免按字符逐位比较产生的时间差。
 *
 * @author jpom
 * @since 2.11.16
 */
public final class CryptoUtil {

    /**
     * 进程级共享的强随机源。{@link SecureRandom} 自身线程安全。
     */
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    /**
     * 小写字母 + 数字，用于自动生成口令、随机盐值等需要人工复制的值。
     */
    private static final char[] LOWER_ALPHANUMERIC = "abcdefghijklmnopqrstuvwxyz0123456789".toCharArray();

    /**
     * RFC 4648 Base32 字符表（{@code A-Z2-7}）。用于 TOTP 密钥，
     * 保证第三方认证器（Google Authenticator / 1Password 等）能直接导入。
     */
    private static final char[] BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".toCharArray();

    private static final char[] DIGITS = "0123456789".toCharArray();

    private CryptoUtil() {
    }

    /**
     * 共享强随机源
     *
     * @return SecureRandom
     */
    public static SecureRandom secureRandom() {
        return SECURE_RANDOM;
    }

    /**
     * 生成小写字母 + 数字的随机串
     *
     * @param length 长度
     * @return 随机串
     */
    public static String randomString(int length) {
        return random(LOWER_ALPHANUMERIC, length);
    }

    /**
     * 生成标准 Base32 随机串（{@code A-Z2-7}）
     *
     * @param length 长度
     * @return 随机串
     */
    public static String randomBase32(int length) {
        return random(BASE32_ALPHABET, length);
    }

    /**
     * 生成纯数字随机串
     *
     * @param length 长度
     * @return 随机串
     */
    public static String randomNumber(int length) {
        return random(DIGITS, length);
    }

    /**
     * 生成指定区间的随机整数（闭区间）
     *
     * @param minInclusive 最小值
     * @param maxInclusive 最大值
     * @return 随机整数
     */
    public static int randomInt(int minInclusive, int maxInclusive) {
        if (maxInclusive < minInclusive) {
            throw new IllegalArgumentException("maxInclusive must not be less than minInclusive");
        }
        long bound = (long) maxInclusive - minInclusive + 1L;
        return (int) (minInclusive + nextLong(bound));
    }

    /**
     * 生成不带横线的随机 UUID 字符串（32 位十六进制）
     * <p>
     * 与历史 {@code IdUtil.fastSimpleUUID()} 的输出形态一致，便于直接替换既有字段（触发器 Token 等）。
     *
     * @return 32 位十六进制随机 ID
     */
    public static String randomUuid() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    /**
     * 常量时间比较两个字符串（UTF-8 字节比较）
     * <p>
     * 语义与 {@code StrUtil.equals} 的差异：任一侧为 {@code null} 时一律返回 {@code false}。
     * 用于比较秘密值时应保持这一行为——两侧都为空不代表「校验通过」。
     *
     * @param expected 期望值
     * @param actual   实际值
     * @return true 相等
     */
    public static boolean constantTimeEquals(String expected, String actual) {
        if (expected == null || actual == null) {
            return false;
        }
        byte[] expectedBytes = expected.getBytes(StandardCharsets.UTF_8);
        byte[] actualBytes = actual.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedBytes, actualBytes);
    }

    private static String random(char[] alphabet, int length) {
        if (length <= 0) {
            return "";
        }
        char[] result = new char[length];
        for (int i = 0; i < length; i++) {
            result[i] = alphabet[SECURE_RANDOM.nextInt(alphabet.length)];
        }
        return new String(result);
    }

    /**
     * 拒绝采样避免取模偏差（Java 8 没有 {@code SecureRandom#nextLong(long)}）
     */
    private static long nextLong(long bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("bound must be positive");
        }
        long bits;
        long value;
        do {
            bits = SECURE_RANDOM.nextLong() & Long.MAX_VALUE;
            value = bits % bound;
        } while (bits - value + (bound - 1) < 0L);
        return value;
    }
}
