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

import cn.hutool.core.io.FileUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/**
 * {@link CommandUtil#systemFastDel(File)} 行为与安全回归。
 * <p>
 * 删除必须由 Java NIO 完成，不能把路径拼进 Shell 命令：路径里的单引号/分号/空格
 * 只能是文件名，不能变成可执行命令。
 */
public class CommandUtilSystemFastDelTest {

    private static File newTempDir() {
        File dir = FileUtil.file(FileUtil.getTmpDir(), "jpom-fastdel-" + System.nanoTime());
        FileUtil.mkdir(dir);
        return dir;
    }

    @Test
    public void testDeleteNestedDirectory() {
        File dir = newTempDir();
        File child = FileUtil.file(dir, "a/b/c.txt");
        FileUtil.writeUtf8String("x", child);
        try {
            boolean exists = CommandUtil.systemFastDel(dir);
            Assertions.assertFalse(exists, "删除后不应还存在");
            Assertions.assertFalse(FileUtil.exist(dir));
        } finally {
            FileUtil.del(dir);
        }
    }

    @Test
    public void testQuoteInPathDoesNotExecuteShell() {
        File dir = newTempDir();
        File marker = FileUtil.file(FileUtil.getTmpDir(), "jpom-fastdel-pwned-" + System.nanoTime());
        String evilName = "x'; touch '" + marker.getAbsolutePath() + "'; echo '";
        File evilDir = FileUtil.file(dir, evilName);
        FileUtil.writeUtf8String("x", FileUtil.file(evilDir, "seed.txt"));
        try {
            boolean exists = CommandUtil.systemFastDel(evilDir);
            Assertions.assertFalse(exists, "含引号的目录应被正常删除");
            Assertions.assertFalse(marker.exists(), "路径中的单引号不得触发 Shell 命令");
        } finally {
            FileUtil.del(dir);
            FileUtil.del(marker);
        }
    }

    @Test
    public void testMissingPathReturnsFalse() {
        File missing = FileUtil.file(FileUtil.getTmpDir(), "jpom-fastdel-missing-" + System.nanoTime());
        Assertions.assertFalse(CommandUtil.systemFastDel(missing));
    }

    @Test
    public void testSymlinkIsDeletedWithoutFollowing() throws Exception {
        File dir = newTempDir();
        File target = FileUtil.file(dir, "target");
        FileUtil.writeUtf8String("keep", FileUtil.file(target, "keep.txt"));
        Path link = FileUtil.file(dir, "link").toPath();
        try {
            try {
                Files.createSymbolicLink(link, target.toPath());
            } catch (UnsupportedOperationException | IOException e) {
                Assumptions.abort("当前环境不支持创建符号链接：" + e);
            }
            CommandUtil.systemFastDel(link.toFile());
            Assertions.assertFalse(Files.exists(link, LinkOption.NOFOLLOW_LINKS), "符号链接本身应被删除");
            Assertions.assertTrue(FileUtil.exist(target), "符号链接目标不应被删除");
        } finally {
            FileUtil.del(dir);
        }
    }

    @Test
    public void testReadOnlyFileCanBeDeleted() {
        File dir = newTempDir();
        File file = FileUtil.file(dir, "readonly.txt");
        FileUtil.writeUtf8String("x", file);
        Assertions.assertTrue(file.setWritable(false));
        try {
            Assertions.assertFalse(CommandUtil.systemFastDel(dir));
            Assertions.assertFalse(FileUtil.exist(dir));
        } finally {
            file.setWritable(true);
            FileUtil.del(dir);
        }
    }
}