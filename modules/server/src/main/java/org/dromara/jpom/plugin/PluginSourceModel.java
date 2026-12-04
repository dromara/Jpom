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

import lombok.Data;

import java.util.List;

/**
 * 容器构建依赖插件（uses）的下载源与版本目录元数据
 * <p>
 * 每个插件在 {@code config_default/docker/uses/<plugin>/sources.json} 声明一份，
 * 允许通过 {@code extConfig/docker/uses/<plugin>/sources.json} 覆盖（自定义镜像源）。
 * <p>
 * 该类只描述数据，不做任何网络请求，便于单测与复用。
 *
 * @author bwcx_jzy
 * @since 2026/12/3
 */
@Data
public class PluginSourceModel {

    /**
     * 插件名（与 uses 名称一致）
     */
    private String plugin;
    /**
     * 展示名称
     */
    private String displayName;
    /**
     * 版本形态：exact（精确版本号）/ major（大版本号，如 JDK 17）
     */
    private String versionMode;
    /**
     * 推荐版本，网络不可用时也用于提示
     */
    private String defaultVersion;
    /**
     * 兜底版本列表，版本目录抓取失败时展示
     */
    private List<String> fallbackVersions;
    /**
     * 受支持的版本白名单（为空表示不限制）
     * <p>
     * 版本目录（外部站点）能列出的版本不一定都能安装：install.sh 的候选版本、插件端依赖卷命名都按这份清单收敛，
     * 保存校验、版本查询都以它为准，避免「弹窗说能下、保存被拒绝」的错位。
     */
    private List<String> supportedVersions;
    /**
     * 下载源，按顺序尝试
     */
    private List<DownloadSource> downloadSources;
    /**
     * 版本目录来源
     */
    private List<VersionCatalog> versionCatalogs;

    /**
     * 具体版本对应的下载地址模板，占位符：${version}、${arch}
     */
    @Data
    public static class DownloadSource {
        private String id;
        private String name;
        /**
         * mirror（国内镜像）/ official（官方）/ archive（归档）/ manifest（下载清单）/ api（接口）
         * <p>
         * manifest 表示该地址返回的是「真实下载地址清单」而不是压缩包本身：探测只验证清单可达，
         * 真正的下载地址由 install.sh 从清单内容里取，所以它不能与普通镜像源等价看待。
         */
        private String kind;
        /**
         * 源说明，展示在「插件可用版本」弹窗里
         */
        private String description;
        private String url;
    }

    /**
     * 可用版本的来源（目录页、接口）
     */
    @Data
    public static class VersionCatalog {
        private String id;
        private String name;
        /**
         * html-regex（目录页正则提取）/ json-path（接口 JSON 提取）
         */
        private String type;
        private String url;
        /**
         * html-regex 的捕获组正则
         */
        private String pattern;
        /**
         * json-path 的表达式，支持 {@code $.field[*]} 与 {@code $[*].field}
         */
        private String path;
        /**
         * 提取结果的过滤正则（可选）
         */
        private String filterRegex;
        /**
         * 需要去掉的版本前缀（如 node 的 v、go 的 go）
         */
        private String stripPrefix;
        /**
         * 排序：desc（默认，新版本在前）/ asc
         */
        private String sort;
    }
}
