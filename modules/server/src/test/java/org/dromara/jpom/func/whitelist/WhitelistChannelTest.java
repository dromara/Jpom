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

import org.dromara.jpom.func.whitelist.model.WhitelistGrantModel;
import org.dromara.jpom.model.data.SshModel;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

/**
 * 通道授权单测：用途判定、作用域优先级、历史字段到条目的等价转换、禁止命令匹配。
 *
 * @author jpom
 * @since 2.11.18
 */
public class WhitelistChannelTest {

    @Test
    public void testChannelUsageClassification() {
        List<String> channels = Arrays.asList(WhitelistConst.USAGE_SSH_FILE_DIR, WhitelistConst.USAGE_SSH_EDIT_SUFFIX,
            WhitelistConst.USAGE_SSH_CMD_DENY, WhitelistConst.USAGE_FTP_FILE_DIR, WhitelistConst.USAGE_FTP_EDIT_SUFFIX);
        for (String usage : channels) {
            Assertions.assertTrue(WhitelistConst.channelUsage(usage), usage + " 应为通道用途");
            Assertions.assertFalse(WhitelistConst.machineUsage(usage), usage + " 不应下发插件端");
            Assertions.assertFalse(WhitelistConst.serverUsage(usage), usage + " 不应走服务端校验口径");
        }
        Assertions.assertFalse(WhitelistConst.channelUsage(WhitelistConst.USAGE_PROJECT_PATH));
        Assertions.assertTrue(WhitelistConst.serverUsage(WhitelistConst.USAGE_OUTGIVING));
        Assertions.assertTrue(WhitelistConst.machineUsage(WhitelistConst.USAGE_PROJECT_PATH));
    }

    @Test
    public void testAssetScopePriority() {
        WhitelistEntry machine = new WhitelistEntry("/data/a", WhitelistConst.USAGE_SSH_FILE_DIR,
            WhitelistConst.SCOPE_MACHINE, "m1", "A", WhitelistConst.MODE_ADD, WhitelistConst.SOURCE_MANUAL);
        WhitelistEntry asset = new WhitelistEntry("/data/a", WhitelistConst.USAGE_SSH_FILE_DIR,
            WhitelistConst.SCOPE_ASSET, "ssh1", "A", WhitelistConst.MODE_ADD, WhitelistConst.SOURCE_MANUAL);
        WhitelistEntry group = new WhitelistEntry("/data/a", WhitelistConst.USAGE_SSH_FILE_DIR,
            WhitelistConst.SCOPE_GROUP, "g1", "A", WhitelistConst.MODE_ADD, WhitelistConst.SOURCE_MANUAL);
        // 通道授权的空间覆盖与全局默认值同为 ASSET 作用域，靠 workspaceId 区分
        WhitelistEntry space = new WhitelistEntry("/data/a", WhitelistConst.USAGE_SSH_FILE_DIR,
            WhitelistConst.SCOPE_ASSET, "ssh1", "A", WhitelistConst.MODE_ADD, WhitelistConst.SOURCE_MANUAL);
        WhitelistEntry global = new WhitelistEntry("/data/a", WhitelistConst.USAGE_SSH_FILE_DIR,
            WhitelistConst.SCOPE_ASSET, "ssh1", "GLOBAL", WhitelistConst.MODE_ADD, WhitelistConst.SOURCE_MANUAL);
        Assertions.assertTrue(machine.scopePriority() > asset.scopePriority(), "机器级优先于通道级");
        Assertions.assertTrue(asset.scopePriority() > group.scopePriority(), "通道级优先于分组");
        Assertions.assertTrue(global.scopePriority() == asset.scopePriority(), "同作用域比 workspace 先后");
        // 同值去重时保留优先级最高的一条：空间条目应压过全局默认值
        List<WhitelistEntry> resolved = WhitelistRules.distinct(Arrays.asList(global, space));
        Assertions.assertEquals(1, resolved.size());
        Assertions.assertEquals("A", resolved.get(0).getWorkspaceId(), "空间覆盖应压过 GLOBAL 默认值");
    }

    @Test
    public void testLegacyNormalizeEquivalence() {
        // 历史字段带结尾斜杠，条目统一不带；迁移后读取结果必须与迁移前一致
        List<String> legacy = Arrays.asList("/data/a/", "/data/b/");
        List<String> migrated = new ArrayList<>();
        for (String value : legacy) {
            migrated.add(WhitelistChannelMigration.normalize(WhitelistConst.ITEM_PATH, value));
        }
        Assertions.assertEquals(Arrays.asList("/data/a", "/data/b"), migrated);
        // 反证：如果迁移漏掉结尾斜杠处理，上面的断言会失败（把 normalize 改成直接返回 raw 即可复现）
        Assertions.assertNotEquals(legacy, migrated);
        // 根目录不是合法目录
        Assertions.assertEquals("", WhitelistChannelMigration.normalize(WhitelistConst.ITEM_PATH, "/"));
        // 命令片段只去空白，不做路径处理
        Assertions.assertEquals("rm -rf", WhitelistChannelMigration.normalize(WhitelistConst.ITEM_COMMAND, " rm -rf "));
    }

    @Test
    public void testEntriesBuildAssetScope() {
        List<WhitelistGrantModel> rows = WhitelistChannelMigration.entries("A", "ssh1",
            WhitelistConst.USAGE_SSH_FILE_DIR, WhitelistConst.ITEM_PATH, Arrays.asList("/data/a/", "", "/data/b"), WhitelistConst.SOURCE_LEGACY, "u1");
        Assertions.assertEquals(2, rows.size(), "空值不应落库");
        WhitelistGrantModel row = rows.get(0);
        Assertions.assertEquals(WhitelistConst.SCOPE_ASSET, row.getScopeType(), "通道授权必须是 ASSET 作用域");
        Assertions.assertEquals("ssh1", row.getScopeId());
        Assertions.assertEquals("A", row.getWorkspaceId());
        Assertions.assertEquals(WhitelistConst.ITEM_PATH, row.getItemType());
        Assertions.assertEquals("/data/a", row.getValue());
        Assertions.assertEquals(WhitelistConst.SOURCE_LEGACY, row.getSource());
        Assertions.assertEquals(1, row.getEnabled());
    }

    @Test
    public void testSplitCommands() {
        Assertions.assertEquals(Arrays.asList("rm -rf", "sudo"), WhitelistChannelMigration.splitCommands("rm -rf,sudo"));
        Assertions.assertEquals(0, WhitelistChannelMigration.splitCommands("").size());
        Assertions.assertEquals(0, WhitelistChannelMigration.splitCommands(null).size());
    }

    @Test
    public void testAllUsagesComplete() {
        // 机器抽屉的「当前生效条目」按 ALL_USAGES 逐个解析；漏一个用途就会静默少一行
        List<String> expected = Arrays.asList(WhitelistConst.USAGE_PROJECT_PATH, WhitelistConst.USAGE_PROJECT_LOG,
            WhitelistConst.USAGE_FILE_EDIT_SUFFIX, WhitelistConst.USAGE_OUTGIVING, WhitelistConst.USAGE_STATIC_DIR,
            WhitelistConst.USAGE_REMOTE_DOWNLOAD, WhitelistConst.USAGE_RELEASE_PATH, WhitelistConst.USAGE_SSH_FILE_DIR,
            WhitelistConst.USAGE_SSH_EDIT_SUFFIX, WhitelistConst.USAGE_SSH_CMD_DENY, WhitelistConst.USAGE_FTP_FILE_DIR,
            WhitelistConst.USAGE_FTP_EDIT_SUFFIX);
        Assertions.assertEquals(expected.size(), WhitelistConst.ALL_USAGES.size(), "ALL_USAGES 数量应为 12（新增用途要同步）");
        Assertions.assertEquals(expected, WhitelistConst.ALL_USAGES, "ALL_USAGES 顺序与内容必须完整");
        Assertions.assertEquals(expected.size(), new HashSet<>(expected).size(), "ALL_USAGES 不允许重复");
        // 机器/空间维度只看非通道用途：SSH/FTP 通道条目与机器无关，混进来就是「机器抽屉显示 SSHFTP 配置」的 bug
        // 机器维度只含「下发插件端」的 3 类：服务端校验型（分发/静态/下载/发布）与通道用途都与具体机器无关
        Assertions.assertEquals(3, WhitelistConst.MACHINE_DIMENSION_USAGES.size(), "机器维度用途应为 3 个（下发插件端）");
        for (String usage : WhitelistConst.MACHINE_DIMENSION_USAGES) {
            Assertions.assertTrue(WhitelistConst.machineUsage(usage), "机器维度只能是下发插件端用途：" + usage);
            Assertions.assertFalse(WhitelistConst.serverUsage(usage));
            Assertions.assertFalse(WhitelistConst.channelUsage(usage));
        }
        Assertions.assertFalse(WhitelistConst.MACHINE_DIMENSION_USAGES.contains(WhitelistConst.USAGE_STATIC_DIR));
        Assertions.assertFalse(WhitelistConst.MACHINE_DIMENSION_USAGES.contains(WhitelistConst.USAGE_OUTGIVING));
        Assertions.assertFalse(WhitelistConst.MACHINE_DIMENSION_USAGES.contains(WhitelistConst.USAGE_SSH_FILE_DIR));
    }

    @Test
    public void testCheckInputItemWithExplicitCommands() {
        List<String> denied = Arrays.asList("rm -rf", "shutdown");
        Assertions.assertFalse(SshModel.checkInputItem(denied, "rm -rf /data"));
        Assertions.assertFalse(SshModel.checkInputItem(denied, "SHUTDOWN now"));
        Assertions.assertTrue(SshModel.checkInputItem(denied, "ls -al"));
        Assertions.assertTrue(SshModel.checkInputItem(Collections.emptyList(), "rm -rf /data"));
        // 兼容旧签名：字段为空时视为不限制
        SshModel model = new SshModel();
        Assertions.assertTrue(SshModel.checkInputItem(model, "rm -rf /data"));
        model.setNotAllowedCommand("rm -rf");
        Assertions.assertFalse(SshModel.checkInputItem(model, "rm -rf /data"));
    }
}
