/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.whitelist;

import org.dromara.jpom.func.whitelist.service.WhitelistResolveService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 授权解析规则单测：优先级、并集、路径相等语义、冲突识别与建议文案。
 *
 * @author jpom
 * @since 2.11.17
 */
public class WhitelistRulesTest {

    private WhitelistEntry entry(String value, String scopeType, String workspaceId, String mode) {
        return new WhitelistEntry(value, WhitelistConst.USAGE_PROJECT_PATH, scopeType, "m1", workspaceId, mode, WhitelistConst.SOURCE_MANUAL);
    }

    @Test
    public void testUnionAcrossScopes() {
        List<WhitelistEntry> entries = Arrays.asList(
            entry("/data/a", WhitelistConst.SCOPE_SPACE, "A", WhitelistConst.MODE_ADD),
            entry("/data/b", WhitelistConst.SCOPE_MACHINE, "A", WhitelistConst.MODE_ADD),
            entry("/data/global", "GLOBAL", "GLOBAL", WhitelistConst.MODE_ADD)
        );
        List<WhitelistEntry> resolved = WhitelistRules.applyPriority(entries);
        Assertions.assertEquals(3, resolved.size(), "并集应保留全部条目");
    }

    @Test
    public void testMachineOverrideReplacesLowerScopes() {
        List<WhitelistEntry> entries = Arrays.asList(
            entry("/data/a", WhitelistConst.SCOPE_SPACE, "A", WhitelistConst.MODE_ADD),
            entry("/prod/only", WhitelistConst.SCOPE_MACHINE, "A", WhitelistConst.MODE_OVERRIDE)
        );
        List<WhitelistEntry> resolved = WhitelistRules.applyPriority(entries);
        Assertions.assertEquals(1, resolved.size(), "机器级覆盖应取代低优先级条目");
        Assertions.assertEquals("/prod/only", resolved.get(0).getValue());
    }

    @Test
    public void testContainsPathIsEqualityNotParent() {
        List<WhitelistEntry> entries = new ArrayList<>();
        entries.add(entry("/data", WhitelistConst.SCOPE_SPACE, "A", WhitelistConst.MODE_ADD));
        Assertions.assertTrue(WhitelistRules.containsPath(entries, "/data/"), "同一目录（末尾分隔符差异）应命中");
        Assertions.assertFalse(WhitelistRules.containsPath(entries, "/data/app"), "子目录不属于授权（与插件端 checkPath 一致）");
    }

    @Test
    public void testFindConflicts() {
        List<WhitelistEntry> exists = Arrays.asList(
            entry("/opt/apps", WhitelistConst.SCOPE_SPACE, "A", WhitelistConst.MODE_ADD)
        );
        Assertions.assertEquals(1, WhitelistRules.findConflicts(exists, "/opt/apps/b").size(), "父目录授权时子目录冲突");
        Assertions.assertEquals(1, WhitelistRules.findConflicts(exists, "/opt").size(), "新增父目录冲突");
        Assertions.assertEquals(0, WhitelistRules.findConflicts(exists, "/opt/bapps").size(), "并列目录不冲突");
    }

    @Test
    public void testSuggestionTemplates() {
        List<WhitelistEntry> exists = Arrays.asList(
            entry("/data", WhitelistConst.SCOPE_SPACE, "A", WhitelistConst.MODE_ADD)
        );
        String child = WhitelistRules.suggestion("/data/app", WhitelistConst.USAGE_PROJECT_PATH, exists, e -> "A 空间");
        Assertions.assertNotNull(child);
        Assertions.assertTrue(child.contains("/data"), "建议应指出冲突路径");
        Assertions.assertTrue(child.contains("是它的子目录"), "子目录应提示是既有条目的子目录");
        Assertions.assertFalse(child.contains("/data/wl"), "建议路径必须脱离被挡住的父目录");
        Assertions.assertTrue(child.contains("A 空间"), "建议应指出冲突方");

        List<WhitelistEntry> parent = Arrays.asList(
            entry("/data/app", WhitelistConst.SCOPE_SPACE, "B", WhitelistConst.MODE_ADD)
        );
        String parentSuggestion = WhitelistRules.suggestion("/data", WhitelistConst.USAGE_PROJECT_PATH, parent, e -> "B 空间");
        Assertions.assertTrue(parentSuggestion.contains("并列"), "新增父目录应建议改到并列目录");

        List<WhitelistEntry> suffix = Arrays.asList(
            new WhitelistEntry("txt@GBK", WhitelistConst.USAGE_FILE_EDIT_SUFFIX, WhitelistConst.SCOPE_SPACE, "", "C", WhitelistConst.MODE_ADD, WhitelistConst.SOURCE_MANUAL)
        );
        String suffixSuggestion = WhitelistRules.suggestion("txt@UTF-8", WhitelistConst.USAGE_FILE_EDIT_SUFFIX, suffix, e -> "C 空间");
        Assertions.assertTrue(suffixSuggestion.contains("编码"), "同后缀不同编码应提示统一编码");
    }

    @Test
    public void testContainmentConflictsIgnoreSameValue() {
        List<WhitelistEntry> exists = Arrays.asList(
            entry("/opt/apps", WhitelistConst.SCOPE_MACHINE, "A", WhitelistConst.MODE_ADD)
        );
        Assertions.assertEquals(0, WhitelistRules.findContainmentConflicts(exists, "/opt/apps").size(), "同值跨空间合法");
        Assertions.assertEquals(1, WhitelistRules.findContainmentConflicts(exists, "/opt/apps/b").size(), "子目录仍算冲突");
    }

    @Test
    public void testSuffixConflictsOnlyOnDifferentCharset() {
        WhitelistEntry gbk = new WhitelistEntry("txt@GBK", WhitelistConst.USAGE_FILE_EDIT_SUFFIX, WhitelistConst.SCOPE_SPACE, "", "A", WhitelistConst.MODE_ADD, WhitelistConst.SOURCE_MANUAL);
        WhitelistEntry utf8 = new WhitelistEntry("txt@UTF-8", WhitelistConst.USAGE_FILE_EDIT_SUFFIX, WhitelistConst.SCOPE_SPACE, "", "B", WhitelistConst.MODE_ADD, WhitelistConst.SOURCE_MANUAL);
        WhitelistEntry same = new WhitelistEntry("txt@GBK", WhitelistConst.USAGE_FILE_EDIT_SUFFIX, WhitelistConst.SCOPE_SPACE, "", "C", WhitelistConst.MODE_ADD, WhitelistConst.SOURCE_MANUAL);
        Assertions.assertEquals(1, WhitelistResolveService.suffixConflicts(Arrays.asList(utf8, same), gbk).size(),
            "只有编码不同才算冲突");
    }

    @Test
    public void testNewValuesSkipExisting() {
        List<String> existing = Arrays.asList("/data/wl-a", "/data/wl-b");
        List<String> candidates = Arrays.asList("/data/wl-a", "/data/wl-c", "/data/wl-c", "", null);
        List<String> added = WhitelistRules.newValues(candidates, existing);
        Assertions.assertEquals(1, added.size(), "只有真正新增的值才参与冲突检查");
        Assertions.assertEquals("/data/wl-c", added.get(0));
        Assertions.assertEquals(0, WhitelistRules.newValues(null, existing).size(), "空候选返回空");
    }

    @Test
    public void testServerUsageHasNoMachineUnionConflict() {
        // 分发/静态目录/远程下载是服务端按空间校验，不进插件端物理并集，因此不参与跨空间父子冲突
        Assertions.assertTrue(WhitelistConst.serverUsage(WhitelistConst.USAGE_OUTGIVING));
        Assertions.assertTrue(WhitelistConst.serverUsage(WhitelistConst.USAGE_STATIC_DIR));
        Assertions.assertTrue(WhitelistConst.serverUsage(WhitelistConst.USAGE_REMOTE_DOWNLOAD));
        Assertions.assertTrue(WhitelistConst.serverUsage(WhitelistConst.USAGE_RELEASE_PATH));
        Assertions.assertFalse(WhitelistConst.serverUsage(WhitelistConst.USAGE_PROJECT_PATH));
        Assertions.assertFalse(WhitelistConst.serverUsage(WhitelistConst.USAGE_PROJECT_LOG));
        Assertions.assertFalse(WhitelistConst.serverUsage(WhitelistConst.USAGE_FILE_EDIT_SUFFIX));
    }

    @Test
    public void testDistinctKeepsHighestScope() {
        List<WhitelistEntry> entries = Arrays.asList(
            entry("/data/a", WhitelistConst.SCOPE_SPACE, "A", WhitelistConst.MODE_ADD),
            entry("/data/a", WhitelistConst.SCOPE_MACHINE, "A", WhitelistConst.MODE_ADD)
        );
        List<WhitelistEntry> resolved = WhitelistRules.distinct(entries);
        Assertions.assertEquals(1, resolved.size());
        Assertions.assertEquals(WhitelistConst.SCOPE_MACHINE, resolved.get(0).getScopeType());
    }
}
