/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.build.version;

import org.dromara.jpom.model.enums.BuildReleaseMethod;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * 版本快照支持矩阵：只有产物落在 Jpom 项目目录的发布方式才有版本落点
 * <p>
 * 背景（2026-11-27 群反馈「SSH 发布开了版本快照却看不到版本」）：构建编辑的「版本快照」开关对 SSH / FTP /
 * Docker / 本地命令 / 文件中心 也可点，构建历史的「快速回滚」也能点，点进去永远是空列表，空态还让用户
 * 「去打开版本快照开关」。本用例锁住支持集合，改回「全都支持」会立刻失败。
 * </p>
 *
 * @author jpom
 * @since 2026/11/27
 */
public class BuildVersionServiceReleaseScopeTest {

    @Test
    public void supportedReleaseMethods() {
        Assertions.assertTrue(BuildVersionService.supportsSnapshot(BuildReleaseMethod.Outgiving.getCode()));
        Assertions.assertTrue(BuildVersionService.supportsSnapshot(BuildReleaseMethod.Project.getCode()));
        Assertions.assertTrue(BuildVersionService.supportsSnapshot(BuildReleaseMethod.SshProject.getCode()));
    }

    @Test
    public void unsupportedReleaseMethods() {
        Assertions.assertFalse(BuildVersionService.supportsSnapshot(BuildReleaseMethod.No.getCode()), "不发布");
        Assertions.assertFalse(BuildVersionService.supportsSnapshot(BuildReleaseMethod.Ssh.getCode()), "SSH 直传没有版本落点");
        Assertions.assertFalse(BuildVersionService.supportsSnapshot(BuildReleaseMethod.LocalCommand.getCode()), "本地命令行");
        Assertions.assertFalse(BuildVersionService.supportsSnapshot(BuildReleaseMethod.DockerImage.getCode()), "Docker 镜像");
        Assertions.assertFalse(BuildVersionService.supportsSnapshot(BuildReleaseMethod.Ftp.getCode()), "FTP");
        Assertions.assertFalse(BuildVersionService.supportsSnapshot(BuildReleaseMethod.FileStorage.getCode()), "文件中心");
        Assertions.assertFalse(BuildVersionService.supportsSnapshot(null), "空值按不支持处理");
    }
}