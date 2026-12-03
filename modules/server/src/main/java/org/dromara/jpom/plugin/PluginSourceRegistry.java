/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.plugin;

import cn.hutool.core.io.IoUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSON;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.system.ExtConfigBean;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 容器构建依赖插件的元数据注册表
 * <p>
 * 装配点：新增一个插件 = 新增目录 {@code config_default/docker/uses/<plugin>/}（install.sh + sources.json）
 * 并在 {@link #PLUGIN_NAMES} 登记插件名，校验、版本查询与下载源回退无需改动代码。
 *
 * @author bwcx_jzy
 * @since 2026/12/3
 */
@Slf4j
public final class PluginSourceRegistry {

    /**
     * 支持声明 sources.json 的插件（新增插件时在此登记）
     */
    public static final List<String> PLUGIN_NAMES = Collections.unmodifiableList(
        Arrays.asList("java", "maven", "gradle", "node", "go", "python3"));

    private static final String CLASS_PATH_PATTERN = "config_default/docker/uses/%s/sources.json";

    private static final String EXT_CONFIG_PATTERN = "docker/uses/%s/sources.json";

    /**
     * 解析失败的占位对象，避免每次请求都重复解析
     */
    private static final PluginSourceModel EMPTY = new PluginSourceModel();

    private static final Map<String, PluginSourceModel> CACHE = new ConcurrentHashMap<>();

    private PluginSourceRegistry() {
    }

    /**
     * 获取插件元数据，未登记或解析失败返回 null
     *
     * @param plugin 插件名
     * @return 元数据
     */
    public static PluginSourceModel get(String plugin) {
        if (StrUtil.isEmpty(plugin) || !PLUGIN_NAMES.contains(plugin)) {
            return null;
        }
        PluginSourceModel model = CACHE.computeIfAbsent(plugin, PluginSourceRegistry::loadQuietly);
        return model == EMPTY ? null : model;
    }

    /**
     * 全部已登记插件的元数据
     *
     * @return 元数据列表
     */
    public static List<PluginSourceModel> all() {
        List<PluginSourceModel> list = new ArrayList<>();
        for (String name : PLUGIN_NAMES) {
            PluginSourceModel model = get(name);
            if (model != null) {
                list.add(model);
            }
        }
        return list;
    }

    /**
     * 清理缓存（修改 extConfig 下的 sources.json 后可调用）
     */
    public static void clear() {
        CACHE.clear();
    }

    private static PluginSourceModel loadQuietly(String plugin) {
        try {
            PluginSourceModel model = load(plugin);
            return model == null ? EMPTY : model;
        } catch (Throwable e) {
            log.warn("load plugin source config failure: {}", plugin, e);
            return EMPTY;
        }
    }

    private static PluginSourceModel load(String plugin) {
        // 1. 外部配置优先（允许用户自定义镜像源，无需改动内置文件）
        String extConfigName = String.format(EXT_CONFIG_PATTERN, plugin);
        try {
            InputStream stream = ExtConfigBean.tryGetConfigResourceInputStream(extConfigName);
            if (stream != null) {
                try (InputStream input = stream) {
                    PluginSourceModel model = JSON.parseObject(IoUtil.read(input, StandardCharsets.UTF_8), PluginSourceModel.class);
                    PluginSourceModel checked = check(model, plugin);
                    if (checked != null) {
                        log.debug("load plugin source config from extConfig: {}", extConfigName);
                        return checked;
                    }
                }
            }
        } catch (Throwable ignored) {
            // 无 Spring 上下文（单测）或外部配置不可用，继续使用内置配置
        }
        // 2. 内置配置
        String classPathName = String.format(CLASS_PATH_PATTERN, plugin);
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        if (classLoader == null) {
            classLoader = PluginSourceRegistry.class.getClassLoader();
        }
        try (InputStream stream = classLoader.getResourceAsStream(classPathName)) {
            if (stream == null) {
                log.warn("not found plugin source config: {}", classPathName);
                return null;
            }
            PluginSourceModel model = JSON.parseObject(IoUtil.read(stream, StandardCharsets.UTF_8), PluginSourceModel.class);
            return check(model, plugin);
        } catch (Exception e) {
            log.warn("parse plugin source config failure: {}", classPathName, e);
            return null;
        }
    }

    private static PluginSourceModel check(PluginSourceModel model, String plugin) {
        if (model == null || StrUtil.isEmpty(model.getPlugin())) {
            return null;
        }
        if (!plugin.equals(model.getPlugin())) {
            log.warn("plugin source config name mismatch: expect {} but {}", plugin, model.getPlugin());
            return null;
        }
        if (model.getDownloadSources() == null) {
            model.setDownloadSources(new ArrayList<>());
        }
        if (model.getVersionCatalogs() == null) {
            model.setVersionCatalogs(new ArrayList<>());
        }
        if (model.getFallbackVersions() == null) {
            model.setFallbackVersions(new ArrayList<>());
        }
        return model;
    }

    /**
     * 渲染某个版本的候选下载地址（按声明顺序）
     *
     * @param model   插件元数据
     * @param version 版本号
     * @param arch    目标容器架构（如 x64、aarch64、arm64、amd64）
     * @return 候选地址
     */
    public static List<Map<String, String>> renderUrls(PluginSourceModel model, String version, String arch) {
        List<Map<String, String>> result = new ArrayList<>();
        if (model == null || StrUtil.isEmpty(version)) {
            return result;
        }
        for (PluginSourceModel.DownloadSource source : model.getDownloadSources()) {
            String url = renderUrl(source, version, arch);
            if (StrUtil.isEmpty(url)) {
                continue;
            }
            Map<String, String> item = new LinkedHashMap<>();
            item.put("id", StrUtil.nullToEmpty(source.getId()));
            item.put("name", StrUtil.nullToEmpty(source.getName()));
            item.put("kind", StrUtil.nullToEmpty(source.getKind()));
            item.put("url", url);
            result.add(item);
        }
        return result;
    }

    /**
     * 保存配置时探测版本用的默认架构
     * <p>
     * 服务端不知道构建节点架构，这里取各插件最常见的 x86_64 命名（Go 的架构名是 amd64）。
     *
     * @param plugin 插件名
     * @return 架构名
     */
    public static String probeArch(String plugin) {
        if ("go".equals(plugin)) {
            return "amd64";
        }
        return "x64";
    }

    /**
     * 渲染单个下载源的地址，占位符无法解析时返回 null
     *
     * @param source  下载源
     * @param version 版本号
     * @param arch    目标架构
     * @return 地址
     */
    public static String renderUrl(PluginSourceModel.DownloadSource source, String version, String arch) {
        if (source == null || StrUtil.isEmpty(source.getUrl())) {
            return null;
        }
        String url = StrUtil.replace(source.getUrl(), "${version}", StrUtil.nullToEmpty(version));
        url = StrUtil.replace(url, "${arch}", StrUtil.nullToEmpty(arch));
        if (url.contains("${")) {
            // 仍有未解析占位符（例如 ${fileName}），该源无法在服务端渲染，跳过
            return null;
        }
        return url;
    }
}
