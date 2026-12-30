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
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Go 插件端可执行文件的发布元信息 trailer（Trailer v1）读取器
 *
 * <p>Go 插件端发布包（{@code agent-go-<ver>-release-<os>-<arch>.tar.gz}）同时作为在线升级包，元信息
 * 不再放在旁挂的 {@code agent.json} 里，而是追加在可执行文件尾部：ELF/PE/Mach-O 加载器会忽略文件
 * 尾部数据，追加后二进制仍可正常执行，元信息又与二进制不可分离（少了可被单独改写的旁挂文件）。</p>
 *
 * <p>布局（本类与打包脚本、Go 插件端逐字节一致）：</p>
 * <pre>
 * [body]        Go 可执行文件本体
 * [json]        UTF-8：{"version","buildTime","minVersion","platform"}
 * [8 字节]      uint64 大端 = json 长度
 * [32 字节]     sha256(body)
 * [16 字节]     magic = JPOMAGENTMETA001（ASCII，正好 16 字节）
 * </pre>
 *
 * <p>读取顺序：取文件大小 → 末 16 字节比对 magic → 前移 32 字节取 bodySha → 再前移 8 字节取 jsonLen
 * → 断言 {@code size >= 56 + jsonLen} → 定位 json 起点 → 解析 json → 流式 sha256(body) 比对。
 * 任一步失败一律返回 {@code null}，等价于「没有 trailer」，由调用方决定提示文案；本类不抛
 * 「格式错误」，避免把「老二进制没有 trailer」和「包损坏」混成同一件事。</p>
 *
 * @author jpom
 * @since 2.11.16.3
 */
public final class AgentExecutableTrailer {

    /**
     * trailer 尾部魔数（ASCII，16 字节）
     */
    public static final String MAGIC = "JPOMAGENTMETA001";
    /**
     * 魔数长度
     */
    public static final int MAGIC_LENGTH = 16;
    /**
     * body sha256 长度
     */
    public static final int SHA256_LENGTH = 32;
    /**
     * json 长度字段长度（uint64 大端）
     */
    public static final int LENGTH_FIELD_SIZE = 8;
    /**
     * 固定尾部长度：jsonLen(8) + bodySha(32) + magic(16)
     */
    public static final int TRAILER_LENGTH = LENGTH_FIELD_SIZE + SHA256_LENGTH + MAGIC_LENGTH;
    /**
     * json 长度上限（与打包脚本一致，防止损坏的长度字段让读取方分配巨大内存）
     */
    public static final int MAX_JSON_LENGTH = 64 * 1024;
    /**
     * 流式摘要的块大小
     */
    private static final int BUFFER_SIZE = 1024 * 1024;

    private AgentExecutableTrailer() {
    }

    /**
     * 读取可执行文件尾部的 trailer
     *
     * @param binary 可执行文件
     * @return trailer 元信息；没有 trailer 或任一步校验失败返回 null
     * @throws IOException 文件读取失败
     */
    public static Meta read(File binary) throws IOException {
        if (binary == null || !FileUtil.isFile(binary)) {
            return null;
        }
        try (RandomAccessFile accessFile = new RandomAccessFile(binary, "r")) {
            long size = accessFile.length();
            if (size < TRAILER_LENGTH) {
                return null;
            }
            accessFile.seek(size - MAGIC_LENGTH);
            byte[] magic = new byte[MAGIC_LENGTH];
            accessFile.readFully(magic);
            if (!StrUtil.equals(MAGIC, new String(magic, StandardCharsets.US_ASCII))) {
                return null;
            }
            accessFile.seek(size - TRAILER_LENGTH);
            long jsonLength = accessFile.readLong();
            if (jsonLength <= 0 || jsonLength > MAX_JSON_LENGTH) {
                return null;
            }
            byte[] bodySha = new byte[SHA256_LENGTH];
            accessFile.readFully(bodySha);
            long jsonStart = size - TRAILER_LENGTH - jsonLength;
            if (jsonStart <= 0) {
                // 断言 size >= 56 + jsonLen：长度字段比文件本身还大，说明尾部已被截断/篡改
                return null;
            }
            accessFile.seek(jsonStart);
            byte[] jsonBytes = new byte[(int) jsonLength];
            accessFile.readFully(jsonBytes);
            JSONObject json;
            try {
                json = JSONObject.parseObject(new String(jsonBytes, StandardCharsets.UTF_8));
            } catch (RuntimeException e) {
                return null;
            }
            if (json == null) {
                return null;
            }
            byte[] actualSha = sha256(binary, jsonStart);
            if (actualSha == null || !MessageDigest.isEqual(bodySha, actualSha)) {
                // body 与 trailer 声明不一致：按「无 trailer」处理，绝不执行候选程序
                return null;
            }
            Meta meta = new Meta();
            meta.setVersion(StrUtil.trimToNull(json.getString("version")));
            meta.setBuildTime(StrUtil.trimToNull(json.getString("buildTime")));
            meta.setMinVersion(StrUtil.trimToNull(json.getString("minVersion")));
            meta.setPlatform(StrUtil.trimToNull(json.getString("platform")));
            meta.setBodySha256(toHex(actualSha));
            meta.setBodyLength(jsonStart);
            return meta;
        }
    }

    /**
     * 流式计算 [0, length) 的 sha256（原始 32 字节摘要，与 trailer 里的 bodySha 直接逐字节比较）
     *
     * @param file   文件
     * @param length 参与摘要的字节数
     * @return 原始摘要；文件在读取过程中被截断时返回 null
     * @throws IOException 读取失败
     */
    static byte[] sha256(File file, long length) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 not available", e);
        }
        byte[] buffer = new byte[BUFFER_SIZE];
        long remaining = length;
        try (FileInputStream inputStream = new FileInputStream(file)) {
            while (remaining > 0) {
                int read = inputStream.read(buffer, 0, (int) Math.min(BUFFER_SIZE, remaining));
                if (read < 0) {
                    // 文件在读取过程中被截断：摘要不可能匹配
                    return null;
                }
                digest.update(buffer, 0, read);
                remaining -= read;
            }
        }
        return digest.digest();
    }

    private static String toHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            builder.append(Character.forDigit((value >> 4) & 0xF, 16));
            builder.append(Character.forDigit(value & 0xF, 16));
        }
        return builder.toString();
    }

    /**
     * trailer 元信息（Trailer v1 的四个字段 + 校验得到的 body 摘要）
     */
    public static class Meta {

        /**
         * 版本号（发布版本，例如 2.11.16.3）
         */
        private String version;
        /**
         * 构建时间（UTC ISO8601）
         */
        private String buildTime;
        /**
         * 最低兼容版本
         */
        private String minVersion;
        /**
         * 平台（os/arch，例如 linux/amd64）
         */
        private String platform;
        /**
         * body sha256（十六进制小写，已与文件内容比对一致）
         */
        private String bodySha256;
        /**
         * body 长度（trailer 起点）
         */
        private long bodyLength;

        public String getVersion() {
            return version;
        }

        public void setVersion(String version) {
            this.version = version;
        }

        public String getBuildTime() {
            return buildTime;
        }

        public void setBuildTime(String buildTime) {
            this.buildTime = buildTime;
        }

        public String getMinVersion() {
            return minVersion;
        }

        public void setMinVersion(String minVersion) {
            this.minVersion = minVersion;
        }

        public String getPlatform() {
            return platform;
        }

        public void setPlatform(String platform) {
            this.platform = platform;
        }

        public String getBodySha256() {
            return bodySha256;
        }

        public void setBodySha256(String bodySha256) {
            this.bodySha256 = bodySha256;
        }

        public long getBodyLength() {
            return bodyLength;
        }

        public void setBodyLength(long bodyLength) {
            this.bodyLength = bodyLength;
        }
    }
}
