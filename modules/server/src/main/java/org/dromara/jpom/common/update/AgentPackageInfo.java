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

import lombok.Data;

/**
 * 插件端在线升级包信息
 *
 * <p>Java 版插件端升级包信息来自 jar 的 MANIFEST；Go 版插件端旧格式升级容器（jar/zip 运输容器）
 * 信息来自容器内的 go-agent/agent.json，同时 MANIFEST 仍然保留用于兼容旧版 Server 的
 * JpomManifest#checkJpomJar 校验。</p>
 *
 * <p>2.11.16.3 起 Go 插件端发布会直接提供 {@code agent-go-<ver>-release-<os>-<arch>.tar.gz}，
 * 它同时就是在线升级包：元信息来自包内可执行文件尾部的 trailer，不再有旁挂 agent.json。
 * 新增的 {@link #format} / {@link #buildTime} 字段只增不改，旧调用方读取原有字段的行为不变。</p>
 *
 * @author jpom
 * @since 2.11.13
 */
@Data
public class AgentPackageInfo {

    /**
     * 升级包对应的引擎
     */
    private AgentEngine engine = AgentEngine.JAVA;
    /**
     * 版本号
     */
    private String version;
    /**
     * 打包时间
     */
    private String timeStamp;
    /**
     * 最低兼容版本
     */
    private String minVersion;
    /**
     * Go 容器包平台，例如 linux/amd64（Java 包为空）
     */
    private String platform;
    /**
     * Go 可执行文件 sha256（Java 包为空）
     */
    private String sha256;
    /**
     * 包文件名
     */
    private String fileName;
    /**
     * 包大小
     */
    private long size;
    /**
     * 载体格式（zip/jar 容器或 tar.gz 发布包）
     *
     * <p>新增字段（additive）：默认按 zip 容器处理，保证历史上手工构造/反序列化的对象语义不变。</p>
     */
    private AgentPackageFormat format = AgentPackageFormat.ZIP;
    /**
     * Go 发布包的构建时间（来自 trailer buildTime；旧字段 {@link #timeStamp} 同时镜像该值）
     */
    private String buildTime;

    /**
     * 是否 Go 升级容器（旧格式：zip/jar 容器内包含 go-agent/agent.json）
     *
     * <p>语义保持不变：老调用方用这个判断「这是 Go 的包」时不需要区分载体，因此它只排除
     * tar.gz 发布包；需要区分新旧格式时用 {@link #isGoPackage()}。</p>
     *
     * @return true 是旧格式 Go 容器
     */
    public boolean isGoContainer() {
        return engine == AgentEngine.GO && format != AgentPackageFormat.TAR_GZ;
    }

    /**
     * 是否 Go 发布包（新格式：tar.gz 内的 bin/agent 带 trailer）
     *
     * @return true 是 tar.gz Go 发布包
     */
    public boolean isGoPackage() {
        return engine == AgentEngine.GO && format == AgentPackageFormat.TAR_GZ;
    }

    /**
     * 是否是任意载体格式的 Go 插件端包（升级容器或 tar.gz 发布包）
     *
     * <p>选包/校验只关心「能不能给 Go 节点用」，不应按载体分叉，统一用这个方法。</p>
     *
     * @return true 是 Go 插件端包
     */
    public boolean isGoAgentPackage() {
        return engine == AgentEngine.GO;
    }
}
