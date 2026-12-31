/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service;

import cn.hutool.core.io.FileUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * 版本快照目录操作测试：确保 logs/temp/临时目录不进入版本、不被清理，指纹稳定可校验。
 *
 * @author Jpom
 * @since 2.11.15
 */
public class ProjectFileVersionUtilTest {

    @TempDir
    File temporaryFolder;

    private File newFolder(String name) {
        File folder = new File(temporaryFolder, name);
        folder.mkdirs();
        return folder;
    }

    private File newFile(String name) {
        File file = new File(temporaryFolder, name);
        try {
            File parent = file.getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            if (!file.exists()) {
                file.createNewFile();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return file;
    }


    /**
     * 构造一个带 logs、temp、临时目录的项目目录
     */
    private File newProjectDir() throws Exception {
        File lib = newFolder("lib");
        FileUtil.writeUtf8String("v1", FileUtil.file(lib, "app.jar"));
        FileUtil.writeUtf8String("cfg", FileUtil.file(lib, "config/app.yml"));
        FileUtil.writeUtf8String("log", FileUtil.file(lib, "logs/run.log"));
        FileUtil.writeUtf8String("temp", FileUtil.file(lib, "temp/upload.part"));
        FileUtil.writeUtf8String("tmp", FileUtil.file(lib, "app.jar.tmp123"));
        return lib;
    }

    @Test
    public void testManifestIgnoresLogsTempAndTmpDir() throws Exception {
        File lib = newProjectDir();
        String manifest = ProjectFileVersionUtil.manifest(lib);
        Assertions.assertNotNull(manifest);
        Assertions.assertEquals(2, ProjectFileVersionUtil.countFiles(lib));
        // 内容不变时指纹必须稳定
        Assertions.assertEquals(manifest, ProjectFileVersionUtil.manifest(lib));
        // logs 变化不影响指纹
        FileUtil.writeUtf8String("more log", FileUtil.file(lib, "logs/run.log"));
        FileUtil.writeUtf8String("temp2", FileUtil.file(lib, "temp/other.part"));
        Assertions.assertEquals(manifest, ProjectFileVersionUtil.manifest(lib));
        // 业务文件变化必须影响指纹
        FileUtil.writeUtf8String("v2", FileUtil.file(lib, "app.jar"));
        Assertions.assertNotEquals(manifest, ProjectFileVersionUtil.manifest(lib));
    }

    @Test
    public void testCopyDirContentSkipsIgnoreDirs() throws Exception {
        File lib = newProjectDir();
        File dest = newFolder("version-1");
        ProjectFileVersionUtil.copyDirContent(lib, dest);
        Assertions.assertTrue(FileUtil.exist(FileUtil.file(dest, "app.jar")));
        Assertions.assertTrue(FileUtil.exist(FileUtil.file(dest, "config/app.yml")));
        Assertions.assertFalse(FileUtil.exist(FileUtil.file(dest, "logs")));
        Assertions.assertFalse(FileUtil.exist(FileUtil.file(dest, "temp")));
        Assertions.assertFalse(FileUtil.exist(FileUtil.file(dest, "app.jar.tmp123")));
        // 复制出来的内容指纹必须与源目录一致（否则切换后校验必定失败）
        Assertions.assertEquals(ProjectFileVersionUtil.manifest(lib), ProjectFileVersionUtil.manifest(dest));
    }

    @Test
    public void testClearDirKeepsIgnoreDirsAndRemovesContent() throws Exception {
        File lib = newProjectDir();
        ProjectFileVersionUtil.clearDir(lib);
        Assertions.assertFalse(FileUtil.exist(FileUtil.file(lib, "app.jar")));
        Assertions.assertFalse(FileUtil.exist(FileUtil.file(lib, "config")));
        Assertions.assertTrue(FileUtil.exist(FileUtil.file(lib, "logs/run.log")));
        Assertions.assertTrue(FileUtil.exist(FileUtil.file(lib, "temp/upload.part")));
    }

    @Test
    public void testIsIgnore() {
        Assertions.assertTrue(ProjectFileVersionUtil.isIgnore(new File("logs")));
        Assertions.assertTrue(ProjectFileVersionUtil.isIgnore(new File("Temp")));
        Assertions.assertTrue(ProjectFileVersionUtil.isIgnore(new File("app.jar.tmp1234")));
        Assertions.assertFalse(ProjectFileVersionUtil.isIgnore(new File("app.jar")));
    }
}
