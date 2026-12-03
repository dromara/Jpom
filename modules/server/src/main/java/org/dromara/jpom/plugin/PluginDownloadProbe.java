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
import cn.hutool.core.thread.ThreadUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.Header;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import cn.hutool.http.Method;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * 插件下载源可用性探测
 * <p>
 * 保存容器构建配置时，用同一份 sources.json 里的多个镜像源并行探测，
 * 只要有一个源可用即视为该版本可下载；全部不可用时错误信息里逐源给出状态。
 * <p>
 * 地址来自可编辑的配置，因此每一跳（含重定向）都先校验再请求，防止服务端被当作访问内网的跳板。
 *
 * @author bwcx_jzy
 * @since 2026/12/3
 */
@Slf4j
public final class PluginDownloadProbe {

    /**
     * 单源探测默认超时（毫秒）
     */
    public static final int DEFAULT_TIMEOUT_MILLIS = 5000;

    /**
     * 视为可用的 HTTP 状态（HEAD 不被支持时返回 405、部分响应 206 也算可达）
     */
    private static final int[] AVAILABLE_STATUS = new int[]{200, 204, 206, 301, 302, 303, 307, 308, 405};

    /**
     * 重定向状态码（逐跳跟随并校验，不交给 HTTP 客户端自动跟随）
     */
    private static final int[] REDIRECT_STATUS = new int[]{301, 302, 303, 307, 308};

    /**
     * 最大跟随跳数
     */
    private static final int MAX_REDIRECT = 3;

    /**
     * 部分镜像对 HEAD 返回该状态，改用带 Range 的 GET 复测一次
     */
    private static final int REQUEST_BLOCKED_STATUS = 403;

    private PluginDownloadProbe() {
    }

    /**
     * 并行探测某个版本在全部镜像源的可用性
     *
     * @param model         插件元数据
     * @param version       版本号
     * @param arch          目标架构（校验阶段使用默认架构）
     * @param timeoutMillis 单源超时
     * @return 逐源结果（与 sources.json 声明顺序一致）
     */
    public static List<ProbeItem> probe(PluginSourceModel model, String version, String arch, int timeoutMillis) {
        List<Map<String, String>> urls = PluginSourceRegistry.renderUrls(model, version, arch);
        List<ProbeItem> result = new ArrayList<>();
        if (CollUtil.isEmpty(urls)) {
            return result;
        }
        ExecutorService executorService = ThreadUtil.newExecutor(Math.min(urls.size(), 4));
        try {
            List<Future<ProbeItem>> futures = new ArrayList<>();
            for (Map<String, String> item : urls) {
                futures.add(executorService.submit(() -> head(item, timeoutMillis)));
            }
            for (int i = 0; i < futures.size(); i++) {
                Map<String, String> source = urls.get(i);
                try {
                    result.add(futures.get(i).get(timeoutMillis + 2000L, TimeUnit.MILLISECONDS));
                } catch (Exception e) {
                    // 超时/取消也要给出完整来源信息，否则提示里无法定位是哪一条源
                    result.add(rejected(source, StrUtil.format("probe aborted: {}", e.getMessage())));
                }
            }
        } finally {
            executorService.shutdownNow();
        }
        return result;
    }

    /**
     * 是否存在可用源
     *
     * @param items 探测结果
     * @return true 表示至少一个源可用
     */
    public static boolean anyAvailable(List<ProbeItem> items) {
        if (CollUtil.isEmpty(items)) {
            return false;
        }
        for (ProbeItem item : items) {
            if (item.isAvailable()) {
                return true;
            }
        }
        return false;
    }

    /**
     * 探测结果摘要，用于错误提示（例如「清华大学镜像: HTTP 404; 华为云镜像: HTTP 200」）
     *
     * @param items 探测结果
     * @return 摘要
     */
    public static String summary(List<ProbeItem> items) {
        if (CollUtil.isEmpty(items)) {
            return "no download source";
        }
        StringBuilder builder = new StringBuilder();
        for (ProbeItem item : items) {
            if (builder.length() > 0) {
                builder.append("; ");
            }
            builder.append(StrUtil.blankToDefault(item.getName(), StrUtil.nullToEmpty(item.getId())));
            builder.append(": ");
            if (item.getStatus() > 0) {
                builder.append("HTTP ").append(item.getStatus());
            } else {
                builder.append("unreachable");
            }
        }
        return builder.toString();
    }

    /**
     * 探测单个下载源
     *
     * @param source        下载源（id/name/kind/url）
     * @param timeoutMillis 超时
     * @return 探测结果
     */
    private static ProbeItem head(Map<String, String> source, int timeoutMillis) {
        ProbeItem item = newItem(source);
        String target = item.getUrl();
        try {
            int status = -1;
            for (int hop = 0; hop <= MAX_REDIRECT; hop++) {
                // 逐跳校验（含解析结果），避免重定向把请求带到内网地址
                String reason = PluginSourceUrlGuard.checkResolved(target);
                if (reason != null) {
                    return rejected(item, reason);
                }
                String location;
                try (HttpResponse response = HttpUtil.createRequest(Method.HEAD, target)
                    .timeout(timeoutMillis)
                    // 逐跳校验，禁止客户端自动跟随到未校验的地址
                    .setFollowRedirects(false)
                    .execute()) {
                    status = response.getStatus();
                    location = response.header(Header.LOCATION);
                }
                if (!isRedirectStatus(status) || StrUtil.isBlank(location)) {
                    break;
                }
                target = resolve(target, location);
                if (StrUtil.isBlank(target)) {
                    break;
                }
            }
            if (status == REQUEST_BLOCKED_STATUS) {
                status = rangeGet(target, timeoutMillis);
            }
            item.setStatus(status);
            item.setAvailable(isAvailableStatus(status));
            return item;
        } catch (Exception e) {
            item.setStatus(-1);
            item.setMessage(e.getMessage());
            log.debug("probe plugin download source failure: {} {}", item.getId(), item.getUrl(), e);
            return item;
        }
    }

    /**
     * HEAD 被拒绝时用带 Range 的 GET 复测一次（不少 CDN/对象存储拒绝 HEAD）
     *
     * @param url           地址
     * @param timeoutMillis 超时
     * @return HTTP 状态，请求异常返回 -1
     */
    private static int rangeGet(String url, int timeoutMillis) {
        if (StrUtil.isBlank(url)) {
            return -1;
        }
        String reason = PluginSourceUrlGuard.checkResolved(url);
        if (reason != null) {
            return -1;
        }
        try (HttpResponse response = HttpUtil.createRequest(Method.GET, url)
            .header("Range", "bytes=0-0")
            .timeout(timeoutMillis)
            .setFollowRedirects(false)
            .execute()) {
            return response.getStatus();
        } catch (Exception e) {
            log.debug("probe plugin download source with range failure: {}", url, e);
            return -1;
        }
    }

    /**
     * 解析重定向地址（支持相对地址）
     *
     * @param base     当前地址
     * @param location Location 头
     * @return 新地址，无法解析返回 null
     */
    private static String resolve(String base, String location) {
        try {
            return new URI(base).resolve(StrUtil.trim(location)).toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isRedirectStatus(int status) {
        for (int redirect : REDIRECT_STATUS) {
            if (redirect == status) {
                return true;
            }
        }
        return false;
    }

    private static boolean isAvailableStatus(int status) {
        for (int available : AVAILABLE_STATUS) {
            if (available == status) {
                return true;
            }
        }
        return false;
    }

    private static ProbeItem newItem(Map<String, String> source) {
        ProbeItem item = new ProbeItem();
        item.setId(source.get("id"));
        item.setName(source.get("name"));
        item.setKind(source.get("kind"));
        item.setUrl(source.get("url"));
        return item;
    }

    /**
     * 构造「被拒绝」的探测结果（保留 id/name/url，便于界面定位）
     *
     * @param item   探测项
     * @param reason 原因
     * @return 探测项
     */
    private static ProbeItem rejected(ProbeItem item, String reason) {
        item.setStatus(-1);
        item.setAvailable(false);
        item.setMessage(reason);
        log.warn("plugin download source rejected: id={} name={} url={} reason={}",
            item.getId(), item.getName(), item.getUrl(), reason);
        return item;
    }

    private static ProbeItem rejected(Map<String, String> source, String reason) {
        return rejected(newItem(source), reason);
    }

    /**
     * 单个下载源的探测结果
     */
    @Data
    public static class ProbeItem {
        private String id;
        private String name;
        private String kind;
        private String url;
        private int status;
        private boolean available;
        private String message;
    }
}
