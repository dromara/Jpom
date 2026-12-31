/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.log;

import cn.hutool.core.io.FileUtil;
import org.dromara.jpom.model.data.DslYmlDto;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * DSL 运行日志文件配置解析与路径解析测试
 *
 * @author Jpom
 * @since 2.11.15
 */
public class DslProjectLogFileProviderTest {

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
     * config.log 必须能被 yml 解析为列表（兼容旧配置：没有 config/log 时为 null）
     */
    @Test
    public void testParseDslLogConfig() {
        String yml = "description: dsl\n" +
            "run:\n" +
            "  start:\n" +
            "    scriptId: start.sh\n" +
            "config:\n" +
            "  autoBackToFile: true\n" +
            "  log:\n" +
            "    - name: app\n" +
            "      path: logs/app.log\n" +
            "    - path: /var/log/app.log\n" +
            "      charset: GBK\n";
        DslYmlDto dslYmlDto = DslYmlDto.build(yml);
        Assertions.assertNotNull(dslYmlDto.getConfig());
        Assertions.assertTrue(dslYmlDto.getConfig().getAutoBackToFile());
        List<DslYmlDto.LogFile> logFiles = dslYmlDto.getConfig().getLog();
        Assertions.assertEquals(2, logFiles.size());
        Assertions.assertEquals("app", logFiles.get(0).getName());
        Assertions.assertEquals("logs/app.log", logFiles.get(0).getPath());
        Assertions.assertEquals("GBK", logFiles.get(1).getCharset());
        // 旧配置没有 config.log
        DslYmlDto old = DslYmlDto.build("run:\n  start:\n    scriptId: start.sh\n");
        Assertions.assertNull(old.getConfig() == null ? null : old.getConfig().getLog());
    }

    /**
     * 日志标识必须与 Go 端一致（md5(name + "\n" + path)），保证两端切换节点后前端仍能命中
     */
    @Test
    public void testLogKey() {
        DslYmlDto.LogFile logFile = new DslYmlDto.LogFile();
        logFile.setName("app");
        logFile.setPath("logs/app.log");
        Assertions.assertEquals("573e1c83583b4149816d301d8fc98944", DslProjectLogFileProvider.logKey(logFile));
    }

    @Test
    public void testResolveRelativePath() throws Exception {
        File lib = newFolder("lib");
        File appLog = FileUtil.file(lib, "logs/app.log");
        FileUtil.touch(appLog);
        File file = DslProjectLogFileProvider.resolveFile(lib, "logs/app.log", new HashMap<>());
        Assertions.assertNotNull(file);
        Assertions.assertEquals(appLog.getAbsolutePath(), FileUtil.getAbsolutePath(file));
    }

    @Test
    public void testResolveVariablePath() {
        Map<String, String> variables = new HashMap<>();
        variables.put("PROJECT_PATH", "/data/demo");
        File file = DslProjectLogFileProvider.resolveFile(new File("/tmp"), "${PROJECT_PATH}/logs/app.log", variables);
        Assertions.assertNotNull(file);
        Assertions.assertEquals(new File("/data/demo/logs/app.log").getAbsolutePath(), FileUtil.getAbsolutePath(file));
    }

    @Test
    public void testResolveAbsolutePath() {
        File absolute = new File(tempDirAbsolute(), "app.log");
        File file = DslProjectLogFileProvider.resolveFile(new File("/tmp"), absolute.getAbsolutePath(), new HashMap<>());
        Assertions.assertNotNull(file);
        Assertions.assertEquals(absolute.getAbsolutePath(), FileUtil.getAbsolutePath(file));
    }

    private String tempDirAbsolute() {
        return FileUtil.file(FileUtil.getTmpDir(), "jpom-dsl-log-test").getAbsolutePath();
    }

    @Test
    public void testResolveEscapeAndBlank() throws Exception {
        File lib = newFolder("lib2");
        // 相对路径不允许跳出项目目录
        Assertions.assertNull(DslProjectLogFileProvider.resolveFile(lib, "../app.log", new HashMap<>()));
        Assertions.assertNull(DslProjectLogFileProvider.resolveFile(lib, "logs/../../app.log", new HashMap<>()));
        // 空路径、空项目路径
        Assertions.assertNull(DslProjectLogFileProvider.resolveFile(lib, "  ", new HashMap<>()));
        Assertions.assertNull(DslProjectLogFileProvider.resolveFile(null, "logs/app.log", new HashMap<>()));
    }
}
