/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.common.update;

import com.alibaba.fastjson2.JSONObject;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 构建节点能力解析回归（/info manifest.capabilities）与「载体 ↔ 引擎」兼容矩阵回归。
 * <p>
 * 行为要求：
 * 1. 老插件端（无 capabilities 字段）解析为空集合，绝不能被当成“支持构建”；
 * 2. 引擎不是 Go 时即便声明了 build 也不能用（构建执行器只在 Go 插件端实现）；
 * 3. 大小写、空白要归一化；
 * 4. Go 节点同时接受 tar.gz 发布包与旧格式容器，但绝不接受 Java 插件端包（引擎不匹配）。
 * <p>
 * 说明：本用例改用 JUnit 5（jupiter）注解——工程只带 jupiter engine，JUnit 4 注解的用例
 * 不会被 surefire 执行，等于没有防线。
 */
public class AgentPackageResolverCapabilityTest {

    private static JSONObject info(String engine, String... capabilities) {
        JSONObject manifest = new JSONObject();
        if (engine != null) {
            manifest.put("engine", engine);
        }
        if (capabilities.length > 0) {
            manifest.put("capabilities", capabilities);
        }
        JSONObject data = new JSONObject();
        data.put("manifest", manifest);
        return data;
    }

    /**
     * 构造指定载体格式的 Go 包信息（文件内容部分的回归在 AgentPackageResolverTest 里）
     */
    private static AgentPackageInfo goPackage(AgentPackageFormat format) {
        AgentPackageInfo info = new AgentPackageInfo();
        info.setEngine(AgentEngine.GO);
        info.setFormat(format);
        info.setVersion("2.11.16.3");
        info.setMinVersion("2.11.0");
        info.setPlatform("linux/amd64");
        return info;
    }

    @Test
    public void testLegacyAgentHasNoCapability() {
        JSONObject legacy = new JSONObject();
        legacy.put("manifest", new JSONObject());
        assertTrue(AgentPackageResolver.resolveCapabilities(legacy).isEmpty());
        assertFalse(AgentPackageResolver.hasCapability(legacy, AgentPackageResolver.CAPABILITY_BUILD));
    }

    @Test
    public void testResolveCapabilitiesNormalized() {
        Set<String> capabilities = AgentPackageResolver.resolveCapabilities(info("go", "build", " Build "));
        assertEquals(1, capabilities.size());
        assertTrue(capabilities.contains("build"));
        assertTrue(AgentPackageResolver.hasCapability(info("go", "build"), "BUILD"));
    }

    @Test
    public void testEngineParsedTogether() {
        assertEquals(AgentEngine.GO, AgentPackageResolver.resolveEngine(info("go", "build")));
        assertEquals(AgentEngine.JAVA, AgentPackageResolver.resolveEngine(info("java")));
        // 老 Go 插件端没有 engine，靠 jarFile 后缀兜底
        JSONObject legacyGo = new JSONObject();
        JSONObject manifest = new JSONObject();
        manifest.put("jarFile", "agent-linux-amd64");
        legacyGo.put("manifest", manifest);
        assertEquals(AgentEngine.GO, AgentPackageResolver.resolveEngine(legacyGo));
        assertTrue(AgentPackageResolver.resolveCapabilities(legacyGo).isEmpty());
    }

    @Test
    public void testGoPackageCarriers() {
        // tar.gz 发布包：isGoPackage；旧容器：isGoContainer；两者都是「Go 插件端包」
        AgentPackageInfo tarGz = goPackage(AgentPackageFormat.TAR_GZ);
        assertTrue(tarGz.isGoPackage());
        assertFalse(tarGz.isGoContainer());
        assertTrue(tarGz.isGoAgentPackage());

        AgentPackageInfo container = goPackage(AgentPackageFormat.ZIP);
        assertTrue(container.isGoContainer());
        assertFalse(container.isGoPackage());
        assertTrue(container.isGoAgentPackage());

        // Java 包：既不是 Go 包，也不能给 Go 节点用
        AgentPackageInfo javaPackage = new AgentPackageInfo();
        javaPackage.setEngine(AgentEngine.JAVA);
        javaPackage.setVersion("2.11.16.3");
        javaPackage.setPlatform("linux/amd64");
        assertFalse(javaPackage.isGoPackage());
        assertFalse(javaPackage.isGoContainer());
        assertFalse(javaPackage.isGoAgentPackage());
        assertEquals(PackageCheckResult.ENGINE_MISMATCH,
            AgentPackageResolver.verify(javaPackage, AgentEngine.GO, "linux/amd64", "2.11.16.2", false));
    }

    @Test
    public void testGoNodeAcceptsBothCarriers() {
        // 新载体（tar.gz）与旧载体（容器）在平台/版本规则上口径一致
        assertEquals(PackageCheckResult.OK,
            AgentPackageResolver.verify(goPackage(AgentPackageFormat.TAR_GZ), AgentEngine.GO, "linux/amd64", "2.11.16.2", false));
        assertEquals(PackageCheckResult.OK,
            AgentPackageResolver.verify(goPackage(AgentPackageFormat.ZIP), AgentEngine.GO, "linux/amd64", "2.11.16.2", false));
        // 平台不匹配与降级对两种载体都拒绝
        assertEquals(PackageCheckResult.PLATFORM_MISMATCH,
            AgentPackageResolver.verify(goPackage(AgentPackageFormat.TAR_GZ), AgentEngine.GO, "linux/arm64", "2.11.16.2", false));
        assertEquals(PackageCheckResult.DOWNGRADE,
            AgentPackageResolver.verify(goPackage(AgentPackageFormat.TAR_GZ), AgentEngine.GO, "linux/amd64", "2.11.16.4", false));
        assertEquals(PackageCheckResult.OK,
            AgentPackageResolver.verify(goPackage(AgentPackageFormat.TAR_GZ), AgentEngine.GO, "linux/amd64", "2.11.16.4", true));
    }
}
