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

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.IoUtil;
import cn.hutool.core.util.ReUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSON;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.system.ExtConfigBean;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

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
     * 版本号允许的字符：版本号会替换进下载地址模板，必须限制字符集合，避免被当作路径/查询片段
     */
    public static final String VERSION_REGEX = "^[0-9A-Za-z][0-9A-Za-z._+-]{0,63}$";

    /**
     * 解析失败的占位对象，避免每次请求都重复解析
     */
    private static final PluginSourceModel EMPTY = new PluginSourceModel();

    private static final Map<String, PluginSourceModel> CACHE = new ConcurrentHashMap<>();

    /**
     * 外部配置文件指纹（最后修改时间 + 长度），用于外部配置保存后自动失效缓存
     */
    private static final Map<String, String> EXT_CONFIG_STAMP = new ConcurrentHashMap<>();

    /**
     * 元数据失效监听（版本缓存等派生数据在此清空）
     */
    private static final List<Runnable> RELOAD_LISTENERS = new CopyOnWriteArrayList<>();

    private PluginSourceRegistry() {
    }

    /**
     * 注册元数据变更监听，配置变化后同步清理派生缓存
     *
     * @param listener 监听器
     */
    public static void addReloadListener(Runnable listener) {
        if (listener != null) {
            RELOAD_LISTENERS.add(listener);
        }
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
        if (stampChanged(plugin)) {
            // 外部配置被改写：整体失效，避免不同插件读到新旧混合的配置
            clear();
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
     * 清理缓存
     * <p>
     * 调用点：外部配置 {@code extConfig/docker/uses/<plugin>/sources.json} 被改写（按文件指纹自动触发）
     * 或「刷新」请求显式要求重新读取。
     */
    public static void clear() {
        CACHE.clear();
        for (Runnable listener : RELOAD_LISTENERS) {
            try {
                listener.run();
            } catch (Throwable e) {
                log.warn("plugin source reload listener failure", e);
            }
        }
    }

    /**
     * 外部配置文件指纹是否变化
     *
     * @param plugin 插件名
     * @return true 表示需要重新读取
     */
    private static boolean stampChanged(String plugin) {
        String name = String.format(EXT_CONFIG_PATTERN, plugin);
        String stamp = stamp(name);
        String old = EXT_CONFIG_STAMP.get(plugin);
        if (old == null) {
            // 第一次观察只记录指纹，不当作变化，避免启动后每个插件都触发一次整体失效
            EXT_CONFIG_STAMP.put(plugin, StrUtil.nullToEmpty(stamp));
            return false;
        }
        if (!StrUtil.equals(old, StrUtil.nullToEmpty(stamp))) {
            EXT_CONFIG_STAMP.put(plugin, StrUtil.nullToEmpty(stamp));
            return true;
        }
        return false;
    }

    /**
     * 取外部配置文件指纹，不存在返回 null
     *
     * @param name 配置名
     * @return 指纹
     */
    private static String stamp(String name) {
        try {
            File file = ExtConfigBean.getConfigResourceFile(name);
            if (file == null || !file.isFile()) {
                return null;
            }
            return file.lastModified() + ":" + file.length();
        } catch (Exception e) {
            // 无 Spring 上下文（单测）或配置目录不可用
            return null;
        }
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

    /**
     * 校验并规范化元数据（同包内测试直接调用，避免为测试开放更多入口）
     *
     * @param model  元数据
     * @param plugin 插件名
     * @return 规范化后的元数据，非法返回 null
     */
    static PluginSourceModel check(PluginSourceModel model, String plugin) {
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
        if (model.getSupportedVersions() == null) {
            model.setSupportedVersions(new ArrayList<>());
        }
        model.setDownloadSources(filterInvalidSources(plugin, model.getDownloadSources()));
        model.setVersionCatalogs(filterInvalidCatalogs(plugin, model.getVersionCatalogs()));
        return model;
    }

    /**
     * 过滤下载源里地址非法的项（非法项记 WARN 并跳过，不参与探测与保存校验）
     *
     * @param plugin  插件名
     * @param sources 下载源
     * @return 合法下载源
     */
    private static List<PluginSourceModel.DownloadSource> filterInvalidSources(String plugin,
                                                                              List<PluginSourceModel.DownloadSource> sources) {
        List<PluginSourceModel.DownloadSource> result = new ArrayList<>();
        if (sources == null) {
            return result;
        }
        for (PluginSourceModel.DownloadSource source : sources) {
            String reason = PluginSourceUrlGuard.check(source.getUrl());
            if (reason != null) {
                log.warn("skip invalid plugin {} source: id={} url={} reason={}", plugin, source.getId(), source.getUrl(), reason);
                continue;
            }
            result.add(source);
        }
        return result;
    }

    /**
     * 过滤版本目录里地址非法的项
     *
     * @param plugin   插件名
     * @param catalogs 版本目录
     * @return 合法版本目录
     */
    private static List<PluginSourceModel.VersionCatalog> filterInvalidCatalogs(String plugin,
                                                                              List<PluginSourceModel.VersionCatalog> catalogs) {
        List<PluginSourceModel.VersionCatalog> result = new ArrayList<>();
        if (catalogs == null) {
            return result;
        }
        for (PluginSourceModel.VersionCatalog catalog : catalogs) {
            String reason = PluginSourceUrlGuard.check(catalog.getUrl());
            if (reason != null) {
                log.warn("skip invalid plugin {} version catalog: id={} url={} reason={}", plugin, catalog.getId(), catalog.getUrl(), reason);
                continue;
            }
            result.add(catalog);
        }
        return result;
    }

    /**
     * 版本是否在受支持清单内（未声明清单表示不限制）
     *
     * @param plugin  插件名
     * @param version 版本号
     * @return true 表示受支持
     */
    public static boolean supportsVersion(String plugin, String version) {
        PluginSourceModel model = get(plugin);
        if (model == null) {
            return true;
        }
        return supportsVersion(model, version);
    }

    /**
     * 版本是否在受支持清单内（未声明清单表示不限制）
     *
     * @param model   插件元数据
     * @param version 版本号
     * @return true 表示受支持
     */
    public static boolean supportsVersion(PluginSourceModel model, String version) {
        if (model == null) {
            return true;
        }
        List<String> supportedVersions = model.getSupportedVersions();
        if (CollUtil.isEmpty(supportedVersions)) {
            return true;
        }
        return supportedVersions.contains(StrUtil.trim(version));
    }

    /**
     * 按受支持清单过滤版本列表（保持原顺序）
     *
     * @param model    插件元数据
     * @param versions 版本列表
     * @return 过滤后的版本列表
     */
    public static List<String> filterSupported(PluginSourceModel model, List<String> versions) {
        if (model == null || CollUtil.isEmpty(versions)) {
            return versions == null ? new ArrayList<>() : versions;
        }
        List<String> supportedVersions = model.getSupportedVersions();
        if (CollUtil.isEmpty(supportedVersions)) {
            return versions;
        }
        List<String> result = new ArrayList<>();
        for (String version : versions) {
            if (supportedVersions.contains(StrUtil.trim(version))) {
                result.add(version);
            }
        }
        return result;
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
            item.put("description", StrUtil.nullToEmpty(source.getDescription()));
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
        if (!ReUtil.isMatch(VERSION_REGEX, StrUtil.nullToEmpty(version))) {
            // 版本号会进入地址模板，非法字符（如 ../、?、&）一律不渲染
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
