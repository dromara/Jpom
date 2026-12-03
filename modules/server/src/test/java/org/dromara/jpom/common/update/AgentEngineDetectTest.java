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

import org.junit.Assert;
import org.junit.Test;

/**
 * SSH 资产监控脚本探测到的插件端引擎归一化回归。
 * <p>
 * 行为要求：
 * 1. 只探测到 Go 插件端时必须识别为 {@code go}，不能按历史行为当成 Java（本次要修的就是这里）；
 * 2. 同一台机器同时跑 Java 与 Go 两种插件端时两条都要保留，Java 排在前；
 * 3. 没有进程号或值为空时必须返回空串（表示未安装），不能默认成 Java。
 */
public class AgentEngineDetectTest {

    @Test
    public void testGoOnly() {
        Assert.assertEquals("go", AgentEngine.normalizeDetected("go", 3323061));
    }

    @Test
    public void testJavaOnly() {
        Assert.assertEquals("java", AgentEngine.normalizeDetected("java", 2782606));
    }

    @Test
    public void testBothEnginesKeepJavaFirst() {
        Assert.assertEquals("java,go", AgentEngine.normalizeDetected("go,java", 1));
        Assert.assertEquals("java,go", AgentEngine.normalizeDetected("java,go", 1));
    }

    @Test
    public void testCaseAndBlankNormalized() {
        Assert.assertEquals("go", AgentEngine.normalizeDetected(" GO ", 1));
        Assert.assertEquals("java,go", AgentEngine.normalizeDetected("Java , GO", 1));
    }

    @Test
    public void testNoPidMeansNotDetected() {
        Assert.assertEquals("", AgentEngine.normalizeDetected("java,go", 0));
        Assert.assertEquals("", AgentEngine.normalizeDetected("java,go", null));
        Assert.assertEquals("", AgentEngine.normalizeDetected("", 12));
        Assert.assertEquals("", AgentEngine.normalizeDetected(null, 12));
    }

    @Test
    public void testUnknownValueIgnored() {
        Assert.assertEquals("", AgentEngine.normalizeDetected("python", 12));
    }
}
