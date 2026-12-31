/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.script;

import org.junit.Assert;
import org.junit.Test;

/**
 * 脚本默认参数等价比较：空值有多种历史写法（null / 空串 / []），内容未变时必须判为等价，
 * 避免「已有定时/触发器的数据只改名称」被误判为修改可执行内容（复核 R1）。
 */
public class CommandParamDefArgsEquivalenceTest {

    @Test
    public void emptyRepresentationsAreEquivalent() {
        Assert.assertTrue(CommandParam.sameDefArgs(null, ""));
        Assert.assertTrue(CommandParam.sameDefArgs("", "[]"));
        Assert.assertTrue(CommandParam.sameDefArgs("[]", "[]"));
        Assert.assertTrue(CommandParam.sameDefArgs(null, "[]"));
    }

    @Test
    public void differentDefArgsAreDetected() {
        String one = "[{\"value\":\"a\",\"desc\":\"d\"}]";
        String two = "[{\"value\":\"b\",\"desc\":\"d\"}]";
        Assert.assertFalse(CommandParam.sameDefArgs(one, two));
        Assert.assertFalse(CommandParam.sameDefArgs(one, "[]"));
        Assert.assertTrue(CommandParam.sameDefArgs(one, one));
    }
}
