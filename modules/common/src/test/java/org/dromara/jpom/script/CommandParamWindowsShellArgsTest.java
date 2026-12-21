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

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Windows 下脚本参数元字符校验回归（报告 #11 V1）。
 */
public class CommandParamWindowsShellArgsTest {

    @Test
    public void testSafeArgs() {
        Assert.assertTrue(CommandParam.isWindowsShellSafeArg("1"));
        Assert.assertTrue(CommandParam.isWindowsShellSafeArg("--name=value"));
        Assert.assertTrue(CommandParam.isWindowsShellSafeArg("C:\\Program Files\\Jpom"));
        Assert.assertTrue(CommandParam.isWindowsShellSafeArg("a b"));
        Assert.assertTrue(CommandParam.isWindowsShellSafeArg(null));
    }

    @Test
    public void testUnsafeMetaChars() {
        String chars = "&|<>^%!\"()\r\n\0\t\u007f";
        for (int i = 0; i < chars.length(); i++) {
            String arg = "x" + chars.charAt(i) + "y";
            Assert.assertFalse("应拒绝元字符：" + chars.charAt(i), CommandParam.isWindowsShellSafeArg(arg));
        }
    }

    @Test
    public void testCheckThrowsOnInjectionArgs() {
        try {
            CommandParam.checkWindowsShellArgs(Arrays.asList("1", "&", "whoami", ">", "E:\\poc.txt"));
            Assert.fail("含 cmd 元字符的参数必须被拒绝");
        } catch (IllegalArgumentException e) {
            Assert.assertNotNull(e.getMessage());
        }
    }

    @Test
    public void testCheckAllowsNormalArgs() {
        CommandParam.checkWindowsShellArgs(Arrays.asList("1", "restart", "--name=a b"));
        CommandParam.checkWindowsShellArgs(Collections.emptyList());
        CommandParam.checkWindowsShellArgs(null);
    }

    @Test
    public void testJsonArrayArgsAreParsedAndValidated() {
        String args = "[{\"value\":\"1\"},{\"value\":\"&\"},{\"value\":\"whoami\"}]";
        List<String> list = CommandParam.toCommandList(args);
        Assert.assertEquals(Arrays.asList("1", "&", "whoami"), list);
        try {
            CommandParam.checkWindowsShellArgs(list);
            Assert.fail("JSON 数组中的元字符参数必须被拒绝");
        } catch (IllegalArgumentException e) {
            Assert.assertNotNull(e.getMessage());
        }
    }

    @Test
    public void testParseDoesNotAlterArgsForOtherPlatforms() {
        String args = "[{\"value\":\"100%\"},{\"value\":\"a&b\"}]";
        Assert.assertEquals(Arrays.asList("100%", "a&b"), CommandParam.toCommandList(args));
    }
}
