/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.ai.service;

import cn.hutool.core.codec.Base64;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.CharsetUtil;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.JpomApplication;
import org.dromara.jpom.util.JwtKeyUtil;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/**
 * Jpom 助手 API Key 的对称加密（AES-256-GCM）。
 * <p>
 * 密钥为安装实例级随机密钥，首次使用时生成并持久化到 {@code <data>/.ai-key}（权限仅属主可读写），
 * 与 JWT 密钥同一约定；密文格式 {@code v1:<Base64(iv + ciphertext + tag)>}，
 * 密文不包含算法以外的任何明文信息，接口与日志均不回显。
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Slf4j
public final class AiSecretCipher {

    public static final String KEY_FILE_NAME = ".ai-key";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String VERSION_PREFIX = "v1:";
    private static final int KEY_BYTES = 32;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private static volatile byte[] key;

    private AiSecretCipher() {
    }

    /**
     * 加密（使用实例密钥）
     *
     * @param plaintext 明文
     * @return 密文
     */
    public static String encrypt(String plaintext) {
        if (StrUtil.isEmpty(plaintext)) {
            return StrUtil.EMPTY;
        }
        return encrypt(plaintext, loadKey());
    }

    /**
     * 解密（使用实例密钥）
     *
     * @param cipherText 密文
     * @return 明文
     */
    public static String decrypt(String cipherText) {
        if (StrUtil.isEmpty(cipherText)) {
            return StrUtil.EMPTY;
        }
        return decrypt(cipherText, loadKey());
    }

    static String encrypt(String plaintext, byte[] keyBytes) {
        try {
            byte[] iv = new byte[IV_BYTES];
            SECURE_RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[IV_BYTES + encrypted.length];
            System.arraycopy(iv, 0, out, 0, IV_BYTES);
            System.arraycopy(encrypted, 0, out, IV_BYTES, encrypted.length);
            return VERSION_PREFIX + Base64.encode(out);
        } catch (Exception e) {
            throw new IllegalStateException("encrypt ai api key failed", e);
        }
    }

    static String decrypt(String cipherText, byte[] keyBytes) {
        if (!StrUtil.startWith(cipherText, VERSION_PREFIX)) {
            throw new IllegalArgumentException("unsupported ai secret format");
        }
        try {
            byte[] all = Base64.decode(StrUtil.removePrefix(cipherText, VERSION_PREFIX));
            if (all == null || all.length <= IV_BYTES) {
                throw new IllegalArgumentException("invalid ai secret");
            }
            byte[] iv = new byte[IV_BYTES];
            System.arraycopy(all, 0, iv, 0, IV_BYTES);
            byte[] encrypted = new byte[all.length - IV_BYTES];
            System.arraycopy(all, IV_BYTES, encrypted, 0, encrypted.length);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("decrypt ai api key failed", e);
        }
    }

    private static byte[] loadKey() {
        byte[] cached = key;
        if (cached != null) {
            return cached;
        }
        synchronized (AiSecretCipher.class) {
            if (key != null) {
                return key;
            }
            File keyFile = FileUtil.file(JpomApplication.getInstance().getDataPath(), KEY_FILE_NAME);
            String stored = null;
            if (FileUtil.exist(keyFile)) {
                try {
                    stored = StrUtil.trim(FileUtil.readString(keyFile, CharsetUtil.CHARSET_UTF_8));
                } catch (Exception e) {
                    log.warn("read ai secret key file failed: {}", FileUtil.getAbsolutePath(keyFile), e);
                }
            }
            byte[] keyBytes = null;
            if (StrUtil.isNotBlank(stored)) {
                try {
                    keyBytes = Base64.decode(stored);
                } catch (Exception e) {
                    log.warn("parse ai secret key file failed: {}", FileUtil.getAbsolutePath(keyFile), e);
                }
            }
            if (keyBytes == null || keyBytes.length != KEY_BYTES) {
                keyBytes = new byte[KEY_BYTES];
                SECURE_RANDOM.nextBytes(keyBytes);
                FileUtil.mkParentDirs(keyFile);
                FileUtil.writeString(Base64.encode(keyBytes), keyFile, CharsetUtil.CHARSET_UTF_8);
                JwtKeyUtil.setOwnerReadWriteOnly(keyFile);
                log.warn("ai secret key file generated: {}", FileUtil.getAbsolutePath(keyFile));
            } else {
                JwtKeyUtil.setOwnerReadWriteOnly(keyFile);
            }
            key = keyBytes;
            return keyBytes;
        }
    }
}