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

import java.io.File;
import java.nio.charset.StandardCharsets;

/**
 * 子进程内存探针：在受限堆（如 -Xmx48m）下对超大日志执行「从文件头搜索」。
 *
 * <p>旧的「先把区间行读成集合」实现会因为驻留全部行而 OOM（非 0 退出），
 * 流式实现只保留命中窗口，能在同样堆下完成 —— 这是 Java 侧的反证依据。</p>
 */
public final class FileSearchUtilMemoryProbe {

    private FileSearchUtilMemoryProbe() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("usage: FileSearchUtilMemoryProbe <log-file>");
            System.exit(2);
        }
        File file = new File(args[0]);
        final int[] shown = {0};
        FileSearchUtil.searchList(file, StandardCharsets.UTF_8, "ERROR-CODE-7", 1, 1, 0, 0, true, tuple -> shown[0]++);
        System.out.println("OK shown=" + shown[0]);
    }
}
