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
import cn.hutool.core.comparator.VersionComparator;
import cn.hutool.core.util.ReUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpUtil;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 插件可用版本目录读取
 * <p>
 * 从镜像目录页（html-regex）或官方接口（json-path）提取该插件当前可下载的版本，
 * 让用户在配置界面就能看到「到底哪些版本现在能下」。
 *
 * @author bwcx_jzy
 * @since 2026/12/3
 */
@Slf4j
public final class PluginVersionCatalogReader {

    /**
     * 版本目录网络请求默认超时（毫秒）
     */
    public static final int DEFAULT_TIMEOUT_MILLIS = 8000;

    private PluginVersionCatalogReader() {
    }

    /**
     * 读取一个版本目录，失败返回空列表（不抛异常）
     *
     * @param catalog       版本目录定义
     * @param timeoutMillis 超时毫秒
     * @return 版本列表（已过滤、去重、排序）
     */
    public static List<String> readQuietly(PluginSourceModel.VersionCatalog catalog, int timeoutMillis) {
        try {
            return read(catalog, timeoutMillis);
        } catch (Exception e) {
            log.warn("read plugin version catalog failure: {} - {}", catalog == null ? StrUtil.EMPTY : catalog.getUrl(), e.getMessage());
            return new ArrayList<>();
        }
    }

    /**
     * 读取一个版本目录，网络或解析失败时抛出异常
     *
     * @param catalog       版本目录定义
     * @param timeoutMillis 超时毫秒
     * @return 版本列表
     */
    public static List<String> read(PluginSourceModel.VersionCatalog catalog, int timeoutMillis) {
        if (catalog == null || StrUtil.isEmpty(catalog.getUrl())) {
            return new ArrayList<>();
        }
        String body = HttpUtil.createGet(catalog.getUrl())
            .timeout(timeoutMillis)
            .setFollowRedirects(true)
            .execute()
            .body();
        return parse(catalog, body);
    }

    /**
     * 解析版本目录内容（不做网络请求，便于单测）
     *
     * @param catalog 版本目录定义
     * @param body    目录页/接口响应内容
     * @return 版本列表
     */
    public static List<String> parse(PluginSourceModel.VersionCatalog catalog, String body) {
        List<String> versions = extract(catalog, body);
        Set<String> distinct = new LinkedHashSet<>();
        for (String version : versions) {
            if (StrUtil.isBlank(version)) {
                continue;
            }
            String value = StrUtil.trim(version);
            // 过滤针对原始值（例如 node 的 v20.11.0），去前缀只是去掉展示用的前缀
            if (StrUtil.isNotEmpty(catalog.getFilterRegex()) && !ReUtil.isMatch(catalog.getFilterRegex(), value)) {
                continue;
            }
            if (StrUtil.isNotEmpty(catalog.getStripPrefix())) {
                value = StrUtil.removePrefix(value, catalog.getStripPrefix());
            }
            distinct.add(value);
        }
        List<String> list = new ArrayList<>(distinct);
        Comparator<String> comparator = VersionComparator.INSTANCE;
        if ("asc".equalsIgnoreCase(catalog.getSort())) {
            list.sort(comparator);
        } else {
            list.sort(comparator.reversed());
        }
        return list;
    }

    private static List<String> extract(PluginSourceModel.VersionCatalog catalog, String body) {
        if (StrUtil.isEmpty(body)) {
            return new ArrayList<>();
        }
        String type = StrUtil.nullToEmpty(catalog.getType());
        if ("html-regex".equalsIgnoreCase(type)) {
            if (StrUtil.isEmpty(catalog.getPattern())) {
                return new ArrayList<>();
            }
            return ReUtil.findAll(catalog.getPattern(), body, 1);
        }
        if ("json-path".equalsIgnoreCase(type)) {
            return extractJsonPath(catalog.getPath(), body);
        }
        return new ArrayList<>();
    }

    /**
     * 支持两种简单表达式：{@code $.field[*]}（对象内数组）与 {@code $[*].field}（顶层数组）
     */
    private static List<String> extractJsonPath(String path, String body) {
        List<String> versions = new ArrayList<>();
        if (StrUtil.isEmpty(path)) {
            return versions;
        }
        if (path.startsWith("$.") && path.endsWith("[*]")) {
            String field = StrUtil.subBetween(path, "$.", "[*]");
            if (StrUtil.isEmpty(field)) {
                return versions;
            }
            JSONObject jsonObject = JSON.parseObject(body);
            JSONArray array = jsonObject.getJSONArray(field);
            if (array == null) {
                return versions;
            }
            for (Object item : array) {
                versions.add(StrUtil.toStringOrNull(item));
            }
            return versions;
        }
        if (path.startsWith("$[*].")) {
            String field = StrUtil.subSuf(path, 5);
            if (StrUtil.isEmpty(field)) {
                return versions;
            }
            JSONArray array = JSON.parseArray(body);
            for (int i = 0; i < array.size(); i++) {
                JSONObject item = array.getJSONObject(i);
                if (item != null) {
                    versions.add(item.getString(field));
                }
            }
        }
        return versions;
    }

    /**
     * 汇总多个版本目录的结果
     *
     * @param catalogs      版本目录
     * @param timeoutMillis 超时毫秒
     * @return 版本列表（按目录顺序合并，去重）
     */
    public static List<String> readAllQuietly(List<PluginSourceModel.VersionCatalog> catalogs, int timeoutMillis) {
        List<String> result = new ArrayList<>();
        if (CollUtil.isEmpty(catalogs)) {
            return result;
        }
        for (PluginSourceModel.VersionCatalog catalog : catalogs) {
            for (String version : readQuietly(catalog, timeoutMillis)) {
                if (!result.contains(version)) {
                    result.add(version);
                }
            }
        }
        return result;
    }
}
