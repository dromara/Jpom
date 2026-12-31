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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Java 侧反证：同一份大日志、同一份受限堆（-Xmx48m）下，流式实现必须能跑完；
 * 换回「先把区间行读成集合」的旧实现会 OOM（子进程非 0 退出）。
 */
public class FileSearchUtilMemoryTest {

    /** 约 200 MB：旧实现会把 50 万行全部留在堆里，48 MB 堆必 OOM。 */
    private static File writeBigLog() throws Exception {
        File file = File.createTempFile("jpom-log-memory", ".log");
        file.deleteOnExit();
        try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8))) {
            StringBuilder line = new StringBuilder(420);
            for (int index = 1; index <= 500000; index++) {
                line.setLength(0);
                line.append("line ").append(index).append(": ");
                for (int pad = 0; pad < 380; pad++) {
                    line.append('x');
                }
                if (index % 7 == 0) {
                    line.append(" ERROR-CODE-").append(index);
                }
                writer.write(line.toString());
                writer.newLine();
            }
        }
        return file;
    }

    @Test
    public void testSearchUnderSmallHeap() throws Exception {
        File file = writeBigLog();
        Assertions.assertTrue(file.length() > 150L * 1024 * 1024, "fixture must be large enough");
        String java = System.getProperty("java.home") + File.separator + "bin" + File.separator + "java";
        String classpath = System.getProperty("surefire.test.class.path");
        if (classpath == null || classpath.isEmpty()) {
            classpath = System.getProperty("java.class.path");
        }
        Process process = new ProcessBuilder(java, "-Xmx48m", "-cp", classpath,
                "org.dromara.jpom.util.FileSearchUtilMemoryProbe", file.getAbsolutePath())
                .redirectErrorStream(true)
                .start();
        StringBuilder output = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                output.append(line).append('\n');
            }
        }
        boolean finished = process.waitFor(180, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
        }
        Assertions.assertTrue(finished, "probe timed out");
        Assertions.assertEquals(0, process.exitValue(), "probe output:\n" + output);
        Assertions.assertTrue(output.toString().contains("OK shown="), "probe output:\n" + output);
        Assertions.assertTrue(file.delete());
    }
}
