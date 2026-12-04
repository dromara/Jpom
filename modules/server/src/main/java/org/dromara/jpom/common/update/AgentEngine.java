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

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import lombok.Getter;

import java.util.ArrayList;
import java.util.List;

/**
 * 插件端运行引擎（Java 版 / Go 版）
 *
 * <p>节点引擎优先读取 Agent /info 返回的 manifest.engine 字段；旧版 Go 插件端没有该字段时，
 * 由 AgentPackageResolver#resolveEngine 使用 manifest.jarFile 是否以 .jar 结尾做兜底判断
 * （Java 插件端的运行文件一定是 jar，Go 插件端是平台可执行文件）。</p>
 *
 * @author jpom
 * @since 2.11.13
 */
@Getter
public enum AgentEngine {
    /**
     * Java 版插件端
     */
    JAVA("java", "Java"),
    /**
     * Go 版插件端
     */
    GO("go", "Go");

    /**
     * /info manifest.engine 约定的值
     */
    private final String name;
    /**
     * 展示名称
     */
    private final String display;

    AgentEngine(String name, String display) {
        this.name = name;
        this.display = display;
    }

    /**
     * 解析引擎名称，未知值按 Java 处理（保持旧行为）
     *
     * @param value manifest.engine 值
     * @return 引擎
     */
    public static AgentEngine parse(String value) {
        if (StrUtil.isBlank(value)) {
            return JAVA;
        }
        return StrUtil.equalsIgnoreCase(StrUtil.trim(value), GO.name) ? GO : JAVA;
    }

    /**
     * 归一化「进程探测」得到的引擎列表（如 {@code java}、{@code go}、{@code java,go}）。
     *
     * <p>与 {@link #parse(String)} 不同，这里保留「什么都没探测到」的结果：没有进程号或值为空时
     * 返回空串，表示该机器上没有可识别的插件端，界面据此展示「未安装」。同一台机器可能同时运行
     * Java 与 Go 两种插件端，因此允许多值，Java 排在前（与历史展示顺序一致），重复值去除。</p>
     *
     * @param detected 探测结果（逗号分隔，大小写不敏感）
     * @param pid      探测到的插件端进程号
     * @return 归一化后的引擎名称（逗号分隔），未探测到时为空串
     */
    public static String normalizeDetected(String detected, Integer pid) {
        if (pid == null || pid <= 0 || StrUtil.isBlank(detected)) {
            return StrUtil.EMPTY;
        }
        List<String> engines = new ArrayList<>(values().length);
        if (StrUtil.containsAnyIgnoreCase(detected, JAVA.name)) {
            engines.add(JAVA.name);
        }
        if (StrUtil.containsAnyIgnoreCase(detected, GO.name)) {
            engines.add(GO.name);
        }
        return CollUtil.join(engines, StrUtil.COMMA);
    }
}
