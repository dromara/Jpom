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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.File;

/**
 * {@link ProcessIsolation} 行为级单测
 *
 * <p>cgroup 形态不止一种：systemd 服务的 {@code .service}、裸进程的 {@code session-*.scope}、
 * 容器里的 {@code /}，还有 cgroup v1（按控制器多行）与 v2（单行统一层级）。解析错一个字，
 * 「同机同单元」就永远判不出来——连带升级的提示会悄悄失效。主机标识只上报摘要，不上报原值。</p>
 */
class ProcessIsolationTest {

    @Test
    void cgroupV1MultiHierarchyShouldResolveService() {
        String content = "12:cpu,cpuacct:/system.slice/jpom-agent.service\n"
            + "11:memory:/system.slice/jpom-agent.service\n"
            + "1:name=systemd:/system.slice/jpom-agent.service\n";
        Assertions.assertEquals("jpom-agent.service", ProcessIsolation.parseServiceUnit(content));
    }

    @Test
    void cgroupV2ShouldResolveService() {
        Assertions.assertEquals("jpom-agent-2.service",
            ProcessIsolation.parseServiceUnit("0::/system.slice/jpom-agent-2.service\n"));
    }

    @Test
    void userUnitShouldCountAsManaged() {
        Assertions.assertEquals("jpom-agent.service", ProcessIsolation.parseServiceUnit(
            "0::/user.slice/user-1000.slice/user@1000.service/app.slice/jpom-agent.service\n"));
    }

    @Test
    void scopeAndRootShouldBeUnmanaged() {
        Assertions.assertEquals("", ProcessIsolation.parseServiceUnit("0::/user.slice/user-1000.slice/session-3.scope\n"));
        Assertions.assertEquals("", ProcessIsolation.parseServiceUnit("0::/\n"));
        Assertions.assertEquals("", ProcessIsolation.parseServiceUnit(""));
        Assertions.assertEquals("", ProcessIsolation.parseServiceUnit(null));
        Assertions.assertEquals("", ProcessIsolation.parseServiceUnit("garbage-without-colon"));
    }

    @Test
    void scopeLineBeforeServiceLineShouldStillResolveService() {
        Assertions.assertEquals("jpom-agent.service", ProcessIsolation.parseServiceUnit(
            "0::/user.slice/session-1.scope\n1:name=systemd:/system.slice/jpom-agent.service\n"));
    }

    @Test
    void readSmallFileShouldHandlePseudoFileWithZeroLength() {
        // /proc 下的伪文件 st_size 恒为 0：凡是「先取长度再读」的写法都会读到空串，
        // 症状是「有 hostId 但没有 serviceUnit」，同单元风险直接失效且没有任何报错。
        File file = new File(ProcessIsolation.CGROUP_FILE);
        Assumptions.assumeTrue(file.canRead(), "无 /proc/self/cgroup（非 Linux），跳过");
        Assumptions.assumeTrue(file.length() == 0L, "当前系统伪文件长度不为 0，本守卫不适用");
        Assertions.assertFalse(ProcessIsolation.readSmallFile(ProcessIsolation.CGROUP_FILE).trim().isEmpty(),
            "必须用流式读取：按长度读取 /proc 伪文件会得到空串");
    }

    @Test
    void serviceUnitShouldComeFromCgroupFileContent() {
        ProcessIsolation.resetCache();
        String expected = ProcessIsolation.parseServiceUnit(ProcessIsolation.readSmallFile(ProcessIsolation.CGROUP_FILE));
        Assertions.assertEquals(expected, ProcessIsolation.serviceUnit());
    }

    @Test
    void hostIdShouldBeStableDigest() {
        String hostId = ProcessIsolation.hostIdOf("5f0c1d2e3a4b5c6d7e8f901234567890");
        Assertions.assertEquals(12, hostId.length());
        Assertions.assertEquals(hostId, ProcessIsolation.hostIdOf("  5f0c1d2e3a4b5c6d7e8f901234567890\n"));
        Assertions.assertNotEquals(hostId, ProcessIsolation.hostIdOf("other-machine"));
        Assertions.assertEquals("", ProcessIsolation.hostIdOf(""));
        Assertions.assertEquals("", ProcessIsolation.hostIdOf(null));
        // 只上报摘要：原值不得出现在上报值里
        Assertions.assertFalse(hostId.contains("5f0c1d2e"));
    }

    @Test
    void cacheShouldBeReloadable() {
        String unit = ProcessIsolation.serviceUnit();
        String hostId = ProcessIsolation.hostId();
        ProcessIsolation.resetCache();
        Assertions.assertEquals(unit, ProcessIsolation.serviceUnit());
        Assertions.assertEquals(hostId, ProcessIsolation.hostId());
        Assertions.assertNotNull(unit);
        Assertions.assertNotNull(hostId);
    }
}
