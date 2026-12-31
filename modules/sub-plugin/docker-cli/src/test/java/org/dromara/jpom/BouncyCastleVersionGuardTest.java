/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom;

import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.net.URL;
import java.util.Enumeration;

/**
 * Bouncy Castle 依赖版本守卫：docker-cli 只允许使用 jdk18on 打包版本（由根 pom 统一管理版本），
 * 防止再次引入 jdk15on 旧版 jar 导致 server 发布包出现两代并存。
 *
 * @author bwcx_jzy
 */
public class BouncyCastleVersionGuardTest {

    @Test
    public void classpathShouldNotContainJdk15on() throws Exception {
        Enumeration<URL> manifests = BouncyCastleVersionGuardTest.class.getClassLoader().getResources("META-INF/MANIFEST.MF");
        boolean hasJdk18on = false;
        while (manifests.hasMoreElements()) {
            String location = manifests.nextElement().toString();
            if (!location.contains("bcprov") && !location.contains("bcpkix") && !location.contains("bcutil")) {
                continue;
            }
            Assertions.assertFalse(location.contains("jdk15on"), "classpath 不应包含 Bouncy Castle jdk15on 旧版依赖：" + location);
            if (location.contains("jdk18on")) {
                hasJdk18on = true;
            }
        }
        Assertions.assertTrue(hasJdk18on, "classpath 应包含 Bouncy Castle jdk18on 依赖");
    }

    @Test
    public void providerShouldLoadFromJdk18on() {
        String location = BouncyCastleProvider.class.getProtectionDomain().getCodeSource().getLocation().toString();
        Assertions.assertTrue(location.contains("bcprov-jdk18on"), "BouncyCastleProvider 应来自 bcprov-jdk18on：" + location);
    }
}