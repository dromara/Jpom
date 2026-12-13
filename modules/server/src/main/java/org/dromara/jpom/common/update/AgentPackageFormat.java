/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.common.update;

import cn.hutool.core.io.FileUtil;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * 插件端升级包载体格式（按文件头魔法字节判定，不依赖扩展名）
 *
 * <p>同一个「升级包」职责现在有两种载体：旧格式是 zip/jar 容器（容器内 {@code go-agent/agent.json}
 * 提供元信息，Java 插件端发布包也用它），新格式是 Go 插件端发布包 {@code agent-go-<ver>-release-<os>-<arch>.tar.gz}
 * （元信息写在可执行文件尾部 trailer 里）。载体格式必须由内容判定：用户上传的文件名、下载中心地址
 * 都可能被改写，按扩展名分派会把改名的 jar 当 tar.gz 解、或把 tar.gz 当 zip 打开。</p>
 *
 * <p>这是「包读取器」的装配键：新增一种载体只需要新增一个 {@link AgentPackageReader} 实现并在
 * {@link AgentPackageResolver} 注册一行，业务流程只认 {@link AgentPackageInfo}，不再按扩展名分叉。</p>
 *
 * @author jpom
 * @since 2.11.16.3
 */
public enum AgentPackageFormat {

    /**
     * zip/jar 容器（Java 插件端发布包、Go 插件端旧格式升级容器）
     */
    ZIP,
    /**
     * tar.gz（gzip 压缩的 tar 归档，Go 插件端发布包兼升级包）
     */
    TAR_GZ,
    /**
     * 无法识别的字节内容（按 zip 读取器处理，保持历史「包损坏」提示口径）
     */
    UNKNOWN;

    /**
     * gzip 文件头两个字节
     */
    private static final int GZIP_MAGIC_FIRST = 0x1f;
    private static final int GZIP_MAGIC_SECOND = 0x8b;
    /**
     * zip 文件头前两个字节（本地文件头 / 空归档 / 分卷结束标记都以 "PK" 开头）
     */
    private static final byte ZIP_MAGIC_FIRST = 'P';
    private static final byte ZIP_MAGIC_SECOND = 'K';

    /**
     * 按文件头判定载体格式
     *
     * @param file 升级包文件
     * @return 载体格式，读不到或无法识别时返回 {@link #UNKNOWN}
     */
    public static AgentPackageFormat detect(File file) {
        if (file == null || !FileUtil.isFile(file)) {
            return UNKNOWN;
        }
        byte[] head = new byte[4];
        int read;
        try (InputStream inputStream = new FileInputStream(file)) {
            read = inputStream.read(head);
        } catch (IOException e) {
            return UNKNOWN;
        }
        if (read >= 2 && (head[0] & 0xFF) == GZIP_MAGIC_FIRST && (head[1] & 0xFF) == GZIP_MAGIC_SECOND) {
            return TAR_GZ;
        }
        if (read >= 2 && head[0] == ZIP_MAGIC_FIRST && head[1] == ZIP_MAGIC_SECOND) {
            return ZIP;
        }
        return UNKNOWN;
    }
}
