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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;

/**
 * Jpom 助手 API Key 加解密回归：随机 IV、密文不出现明文、错误密钥/篡改必须失败
 *
 * @author jpom
 */
public class AiSecretCipherTest {

    private static byte[] randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return key;
    }

    @Test
    public void testRoundTrip() {
        byte[] key = randomKey();
        String plain = "sk-test-1234567890-abcdef";
        String cipherText = AiSecretCipher.encrypt(plain, key);
        Assertions.assertTrue(cipherText.startsWith("v1:"));
        Assertions.assertFalse(cipherText.contains(plain));
        Assertions.assertNotEquals(cipherText, AiSecretCipher.encrypt(plain, key));
        Assertions.assertEquals(plain, AiSecretCipher.decrypt(cipherText, key));
    }

    @Test
    public void testWrongKeyFails() {
        byte[] key = randomKey();
        String cipherText = AiSecretCipher.encrypt("sk-secret", key);
        Assertions.assertThrows(IllegalStateException.class, () -> AiSecretCipher.decrypt(cipherText, randomKey()));
    }

    @Test
    public void testTamperedCipherFails() {
        byte[] key = randomKey();
        String cipherText = AiSecretCipher.encrypt("sk-secret-value", key);
        String tampered = cipherText.substring(0, cipherText.length() - 2) + (cipherText.endsWith("A") ? "BB" : "AA");
        Assertions.assertThrows(IllegalStateException.class, () -> AiSecretCipher.decrypt(tampered, key));
    }

    @Test
    public void testUnsupportedFormatFails() {
        byte[] key = randomKey();
        Assertions.assertThrows(IllegalArgumentException.class, () -> AiSecretCipher.decrypt("plain-key", key));
    }
}