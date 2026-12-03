/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.docker;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.plugin.PluginDownloadProbe;
import org.dromara.jpom.plugin.PluginSourceModel;
import org.dromara.jpom.plugin.PluginSourceRegistry;
import org.dromara.jpom.plugin.PluginVersionCatalogReader;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 容器构建依赖插件的可用版本查询
 * <p>
 * 版本来源写在 {@code config_default/docker/uses/<plugin>/sources.json} 的 versionCatalogs 里，
 * 支持镜像目录页（html-regex）与官方接口（json-path），结果做短时缓存，避免每次打开页面都请求外部站点。
 *
 * @author bwcx_jzy
 * @since 2026/12/3
 */
@Service
@Slf4j
public class DockerPluginVersionService {

    /**
     * 版本列表缓存时长（毫秒）
     */
    private static final long CACHE_MILLIS = 5 * 60 * 1000L;

    /**
     * 展示给用户的版本数量上限
     */
    private static final int SHOW_LIMIT = 40;

    private final Map<String, VersionCache> cacheMap = new ConcurrentHashMap<>();

    /**
     * 查询单个插件的可用版本
     *
     * @param plugin 插件名
     * @return 版本信息，插件未登记时返回 null
     */
    public Map<String, Object> versionInfo(String plugin) {
        PluginSourceModel model = PluginSourceRegistry.get(plugin);
        if (model == null) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("plugin", model.getPlugin());
        result.put("displayName", StrUtil.blankToDefault(model.getDisplayName(), model.getPlugin()));
        result.put("versionMode", StrUtil.blankToDefault(model.getVersionMode(), "exact"));
        result.put("defaultVersion", StrUtil.nullToEmpty(model.getDefaultVersion()));

        VersionCache cache = this.loadVersions(model);
        result.put("versions", cache.getVersions());
        result.put("versionSource", cache.getSourceName());
        result.put("degraded", cache.isDegraded());
        result.put("fetchedAt", cache.getFetchedAt());

        List<Map<String, String>> sources = new ArrayList<>();
        for (PluginSourceModel.DownloadSource source : model.getDownloadSources()) {
            Map<String, String> item = new LinkedHashMap<>();
            item.put("id", StrUtil.nullToEmpty(source.getId()));
            item.put("name", StrUtil.nullToEmpty(source.getName()));
            item.put("kind", StrUtil.nullToEmpty(source.getKind()));
            item.put("url", StrUtil.nullToEmpty(source.getUrl()));
            sources.add(item);
        }
        result.put("sources", sources);
        return result;
    }

    /**
     * 查询全部已登记插件的可用版本
     *
     * @return 版本信息列表
     */
    public List<Map<String, Object>> versionInfoAll() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (String plugin : PluginSourceRegistry.PLUGIN_NAMES) {
            Map<String, Object> info = this.versionInfo(plugin);
            if (info != null) {
                list.add(info);
            }
        }
        return list;
    }

    /**
     * 探测某个版本在全部镜像源的可用性（不走缓存，实时）
     *
     * @param plugin  插件名
     * @param version 版本号
     * @return 逐源结果
     */
    public List<PluginDownloadProbe.ProbeItem> probe(String plugin, String version) {
        PluginSourceModel model = PluginSourceRegistry.get(plugin);
        if (model == null) {
            return new ArrayList<>();
        }
        return PluginDownloadProbe.probe(model, version, PluginSourceRegistry.probeArch(plugin),
            PluginDownloadProbe.DEFAULT_TIMEOUT_MILLIS);
    }

    /**
     * 直接取版本列表（供内部校验复用）
     *
     * @param plugin 插件名
     * @return 版本列表
     */
    public List<String> versions(String plugin) {
        PluginSourceModel model = PluginSourceRegistry.get(plugin);
        if (model == null) {
            return new ArrayList<>();
        }
        return this.loadVersions(model).getVersions();
    }

    private VersionCache loadVersions(PluginSourceModel model) {
        String plugin = model.getPlugin();
        VersionCache cache = cacheMap.get(plugin);
        long now = System.currentTimeMillis();
        if (cache != null && now - cache.getFetchedAt() < CACHE_MILLIS) {
            return cache;
        }
        VersionCache fresh = new VersionCache();
        fresh.setFetchedAt(now);
        List<String> versions = new ArrayList<>();
        String sourceName = StrUtil.EMPTY;
        for (PluginSourceModel.VersionCatalog catalog : model.getVersionCatalogs()) {
            List<String> read = PluginVersionCatalogReader.readQuietly(catalog,
                PluginVersionCatalogReader.DEFAULT_TIMEOUT_MILLIS);
            if (CollUtil.isNotEmpty(read)) {
                versions = read;
                sourceName = StrUtil.blankToDefault(catalog.getName(), catalog.getId());
                break;
            }
        }
        if (versions.isEmpty()) {
            // 外部站点不可用：退回内置推荐版本，并标记为降级
            versions = CollUtil.isEmpty(model.getFallbackVersions())
                ? new ArrayList<>()
                : new ArrayList<>(model.getFallbackVersions());
            sourceName = "";
            fresh.setDegraded(true);
        }
        if (versions.size() > SHOW_LIMIT) {
            fresh.setVersions(new ArrayList<>(versions.subList(0, SHOW_LIMIT)));
        } else {
            fresh.setVersions(versions);
        }
        fresh.setSourceName(sourceName);
        cacheMap.put(plugin, fresh);
        return fresh;
    }

    /**
     * 清理缓存（插件元数据变更后可调用）
     */
    public void clearCache() {
        cacheMap.clear();
    }

    /**
     * 版本列表缓存项
     */
    @Data
    private static class VersionCache {
        private List<String> versions;
        private String sourceName;
        private boolean degraded;
        private long fetchedAt;
    }
}
