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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Windows 下脚本参数元字符校验回归（报告 #11 V1）。
 */
public class CommandParamWindowsShellArgsTest {

    @Test
    public void testSafeArgs() {
        Assertions.assertTrue(CommandParam.isWindowsShellSafeArg("1"));
        Assertions.assertTrue(CommandParam.isWindowsShellSafeArg("--name=value"));
        Assertions.assertTrue(CommandParam.isWindowsShellSafeArg("C:\\Program Files\\Jpom"));
        Assertions.assertTrue(CommandParam.isWindowsShellSafeArg("a b"));
        Assertions.assertTrue(CommandParam.isWindowsShellSafeArg(null));
    }

    @Test
    public void testUnsafeMetaChars() {
        String chars = "&|<>^%!\"()\r\n\0\t\u007f";
        for (int i = 0; i < chars.length(); i++) {
            String arg = "x" + chars.charAt(i) + "y";
            Assertions.assertFalse(CommandParam.isWindowsShellSafeArg(arg), "应拒绝元字符：" + chars.charAt(i));
        }
    }

    @Test
    public void testCheckThrowsOnInjectionArgs() {
        try {
            CommandParam.checkWindowsShellArgs(Arrays.asList("1", "&", "whoami", ">", "E:\\poc.txt"));
            Assertions.fail("含 cmd 元字符的参数必须被拒绝");
        } catch (IllegalArgumentException e) {
            Assertions.assertNotNull(e.getMessage());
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
        Assertions.assertEquals(Arrays.asList("1", "&", "whoami"), list);
        try {
            CommandParam.checkWindowsShellArgs(list);
            Assertions.fail("JSON 数组中的元字符参数必须被拒绝");
        } catch (IllegalArgumentException e) {
            Assertions.assertNotNull(e.getMessage());
        }
    }

    @Test
    public void testParseDoesNotAlterArgsForOtherPlatforms() {
        String args = "[{\"value\":\"100%\"},{\"value\":\"a&b\"}]";
        Assertions.assertEquals(Arrays.asList("100%", "a&b"), CommandParam.toCommandList(args));
    }
}
