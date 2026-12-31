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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * {@link JpomManifest#parseRunPath(String)}：兼容 Boot 2/3 的 jar:file: 与 Boot 4 的 jar:nested: 嵌套 URL。
 */
public class JpomManifestRunPathTest {

    @Test
    public void boot4NestedJarUrl() {
        String url = "jar:nested:/opt/jpom/server/lib/server-2.11.17.2.jar/!BOOT-INF/classes/!/org/dromara/jpom/JpomServerApplication.class";
        Assertions.assertEquals("/opt/jpom/server/lib/server-2.11.17.2.jar", JpomManifest.parseRunPath(url));
    }

    @Test
    public void boot2And3JarFileUrl() {
        String url = "jar:file:/opt/jpom/server/lib/server-2.11.13.jar!/BOOT-INF/classes!/org/dromara/jpom/JpomServerApplication.class";
        Assertions.assertEquals("/opt/jpom/server/lib/server-2.11.13.jar", JpomManifest.parseRunPath(url));
    }

    @Test
    public void explodedClassesDirUrl() {
        String url = "file:/home/dev/jpom/target/classes/org/dromara/jpom/JpomServerApplication.class";
        Assertions.assertEquals("/home/dev/jpom/target/classes/org/dromara/jpom/JpomServerApplication.class", JpomManifest.parseRunPath(url));
    }
}
