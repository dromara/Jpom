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
import cn.hutool.core.thread.ThreadUtil;
import cn.hutool.core.util.StrUtil;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.plugin.PluginDownloadProbe;
import org.dromara.jpom.plugin.PluginSourceModel;
import org.dromara.jpom.plugin.PluginSourceRegistry;
import org.dromara.jpom.plugin.PluginVersionCatalogReader;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * 容器构建依赖插件的可用版本查询
 * <p>
 * 版本来源写在 {@code config_default/docker/uses/<plugin>/sources.json} 的 versionCatalogs 里，
 * 支持镜像目录页（html-regex）与官方接口（json-path），结果做短时缓存，避免每次打开页面都请求外部站点。
 * <p>
 * 首次访问的成本必须可控：多个插件并行抓取、单插件超时降级为内置版本、同一插件并发请求合并为一次外部请求，
 * 否则服务端出网受限时（正是该功能的目标场景）请求会超过前端超时阈值。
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

    /**
     * 单插件抓取预算（毫秒），超过即降级为内置版本
     */
    private static final long PLUGIN_BUDGET_MILLIS = 6000L;

    /**
     * 全部插件抓取总预算（毫秒），须明显小于前端接口超时
     */
    private static final long TOTAL_BUDGET_MILLIS = 10000L;

    /**
     * 单个版本目录请求超时（毫秒）
     */
    private static final long CATALOG_TIMEOUT_MILLIS = 4000L;

    /**
     * 剩余预算小于该值时不再发起新的目录请求
     */
    private static final long MIN_CATALOG_BUDGET_MILLIS = 500L;

    /**
     * 合并等待同一插件在跑的请求的最长时间（毫秒）
     */
    private static final long CACHE_WAIT_MILLIS = 12000L;

    /**
     * 并行抓取的最大并发
     */
    private static final int MAX_PARALLEL = 6;

    private final Map<String, VersionCache> cacheMap = new ConcurrentHashMap<>();

    /**
     * 正在抓取的插件（合并并发请求，避免首访击穿外部站点）
     */
    private final Map<String, CompletableFuture<VersionCache>> loadingMap = new ConcurrentHashMap<>();

    /**
     * 插件元数据变化（外部配置改写）后同步清理版本缓存
     */
    @PostConstruct
    private void registerSourceReloadListener() {
        PluginSourceRegistry.addReloadListener(this::clearCache);
    }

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
        return this.toInfo(model, this.loadVersions(model));
    }

    /**
     * 查询全部已登记插件的可用版本
     * <p>
     * 有界并行：总预算内完成的插件返回真实目录结果，超过预算的插件降级为内置版本并标记 degraded。
     *
     * @return 版本信息列表
     */
    public List<Map<String, Object>> versionInfoAll() {
        List<PluginSourceModel> models = new ArrayList<>();
        for (String plugin : PluginSourceRegistry.PLUGIN_NAMES) {
            PluginSourceModel model = PluginSourceRegistry.get(plugin);
            if (model != null) {
                models.add(model);
            }
        }
        List<Map<String, Object>> list = new ArrayList<>();
        if (models.isEmpty()) {
            return list;
        }
        ExecutorService executorService = ThreadUtil.newExecutor(Math.min(models.size(), MAX_PARALLEL));
        try {
            Map<String, Future<VersionCache>> futures = new LinkedHashMap<>();
            for (PluginSourceModel model : models) {
                futures.put(model.getPlugin(), executorService.submit(() -> this.loadVersions(model)));
            }
            long deadline = System.currentTimeMillis() + TOTAL_BUDGET_MILLIS;
            for (PluginSourceModel model : models) {
                VersionCache cache = null;
                long wait = deadline - System.currentTimeMillis();
                try {
                    if (wait > 0) {
                        cache = futures.get(model.getPlugin()).get(wait, TimeUnit.MILLISECONDS);
                    }
                } catch (Exception e) {
                    futures.get(model.getPlugin()).cancel(true);
                    log.warn("load plugin {} versions over budget, fallback to build-in versions", model.getPlugin());
                }
                if (cache == null) {
                    cache = this.fallback(model);
                }
                list.add(this.toInfo(model, cache));
            }
        } finally {
            executorService.shutdownNow();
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

    /**
     * 清理全部版本缓存
     * <p>
     * 调用点：插件元数据失效（外部配置改写）与「刷新」请求。
     */
    public void clearCache() {
        cacheMap.clear();
        loadingMap.clear();
    }

    /**
     * 清理单个插件的版本缓存
     *
     * @param plugin 插件名
     */
    public void clearCache(String plugin) {
        if (StrUtil.isEmpty(plugin)) {
            this.clearCache();
            return;
        }
        cacheMap.remove(plugin);
        loadingMap.remove(plugin);
    }

    private Map<String, Object> toInfo(PluginSourceModel model, VersionCache cache) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("plugin", model.getPlugin());
        result.put("displayName", StrUtil.blankToDefault(model.getDisplayName(), model.getPlugin()));
        result.put("versionMode", StrUtil.blankToDefault(model.getVersionMode(), "exact"));
        result.put("defaultVersion", StrUtil.nullToEmpty(model.getDefaultVersion()));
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
            item.put("description", StrUtil.nullToEmpty(source.getDescription()));
            item.put("url", StrUtil.nullToEmpty(source.getUrl()));
            sources.add(item);
        }
        result.put("sources", sources);
        return result;
    }

    /**
     * 取缓存（未过期才返回）
     *
     * @param plugin 插件名
     * @return 缓存
     */
    private VersionCache freshCache(String plugin) {
        VersionCache cache = cacheMap.get(plugin);
        if (cache == null) {
            return null;
        }
        if (System.currentTimeMillis() - cache.getFetchedAt() < CACHE_MILLIS) {
            return cache;
        }
        return null;
    }

    private VersionCache loadVersions(PluginSourceModel model) {
        String plugin = model.getPlugin();
        VersionCache cached = this.freshCache(plugin);
        if (cached != null) {
            return cached;
        }
        CompletableFuture<VersionCache> mine = new CompletableFuture<>();
        CompletableFuture<VersionCache> inflight = loadingMap.putIfAbsent(plugin, mine);
        if (inflight != null) {
            // 同一插件已有请求在跑：合并等待，避免并发首访把外部站点打满
            try {
                VersionCache shared = inflight.get(CACHE_WAIT_MILLIS, TimeUnit.MILLISECONDS);
                return shared == null ? this.fallback(model) : shared;
            } catch (Exception e) {
                log.debug("wait plugin {} version cache failure: {}", plugin, e.getMessage());
                return this.fallback(model);
            }
        }
        try {
            VersionCache fresh = this.fetch(model);
            // 原子写入：读取方要么读到旧值，要么读到完整新值
            cacheMap.put(plugin, fresh);
            mine.complete(fresh);
            return fresh;
        } catch (Throwable e) {
            mine.completeExceptionally(e);
            log.warn("fetch plugin {} versions failure: {}", plugin, e.getMessage());
            return this.fallback(model);
        } finally {
            loadingMap.remove(plugin, mine);
        }
    }

    /**
     * 抓取版本目录（受单插件预算约束），失败或全部被过滤时降级
     *
     * @param model 插件元数据
     * @return 缓存项
     */
    private VersionCache fetch(PluginSourceModel model) {
        long deadline = System.currentTimeMillis() + PLUGIN_BUDGET_MILLIS;
        List<String> versions = new ArrayList<>();
        String sourceName = StrUtil.EMPTY;
        for (PluginSourceModel.VersionCatalog catalog : model.getVersionCatalogs()) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining < MIN_CATALOG_BUDGET_MILLIS) {
                log.debug("plugin {} version catalog budget exhausted", model.getPlugin());
                break;
            }
            long timeout = Math.min(CATALOG_TIMEOUT_MILLIS, remaining);
            List<String> read = PluginVersionCatalogReader.readQuietly(catalog, (int) timeout);
            // 目录能列出的版本不一定都能安装，按 sources.json 声明的支持版本收敛
            List<String> supported = PluginSourceRegistry.filterSupported(model, read);
            if (CollUtil.isNotEmpty(supported)) {
                versions = supported;
                sourceName = StrUtil.blankToDefault(catalog.getName(), catalog.getId());
                break;
            }
        }
        VersionCache cache = new VersionCache();
        cache.setFetchedAt(System.currentTimeMillis());
        if (versions.isEmpty()) {
            // 外部站点不可用或目录里的版本都不受支持：退回内置推荐版本，并标记为降级
            cache.setVersions(this.fallbackVersions(model));
            cache.setSourceName(StrUtil.EMPTY);
            cache.setDegraded(true);
        } else {
            cache.setVersions(this.limit(versions));
            cache.setSourceName(sourceName);
        }
        return cache;
    }

    /**
     * 降级结果（不写缓存，下一次请求仍会尝试抓取）
     *
     * @param model 插件元数据
     * @return 缓存项
     */
    private VersionCache fallback(PluginSourceModel model) {
        VersionCache cache = new VersionCache();
        cache.setFetchedAt(System.currentTimeMillis());
        cache.setVersions(this.fallbackVersions(model));
        cache.setSourceName(StrUtil.EMPTY);
        cache.setDegraded(true);
        return cache;
    }

    private List<String> fallbackVersions(PluginSourceModel model) {
        List<String> fallbackVersions = CollUtil.isEmpty(model.getFallbackVersions())
            ? new ArrayList<>()
            : new ArrayList<>(model.getFallbackVersions());
        return this.limit(PluginSourceRegistry.filterSupported(model, fallbackVersions));
    }

    private List<String> limit(List<String> versions) {
        if (versions == null) {
            return new ArrayList<>();
        }
        if (versions.size() > SHOW_LIMIT) {
            return new ArrayList<>(versions.subList(0, SHOW_LIMIT));
        }
        return versions;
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
