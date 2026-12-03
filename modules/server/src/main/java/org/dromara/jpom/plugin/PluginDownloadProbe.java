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
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import cn.hutool.http.Method;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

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
     * 视为可用的 HTTP 状态（HEAD 不被支持时返回 405 也算可达）
     */
    private static final int[] AVAILABLE_STATUS = new int[]{200, 204, 301, 302, 303, 307, 308, 405};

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
            for (Future<ProbeItem> future : futures) {
                try {
                    result.add(future.get(timeoutMillis + 2000L, TimeUnit.MILLISECONDS));
                } catch (Exception e) {
                    ProbeItem item = new ProbeItem();
                    item.setStatus(-1);
                    item.setMessage(e.getMessage());
                    result.add(item);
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

    private static ProbeItem head(Map<String, String> source, int timeoutMillis) {
        ProbeItem item = new ProbeItem();
        item.setId(source.get("id"));
        item.setName(source.get("name"));
        item.setKind(source.get("kind"));
        item.setUrl(source.get("url"));
        try (HttpResponse response = HttpUtil.createRequest(Method.HEAD, item.getUrl())
            .timeout(timeoutMillis)
            .setFollowRedirects(true)
            .execute()) {
            int status = response.getStatus();
            item.setStatus(status);
            item.setAvailable(isAvailableStatus(status));
            return item;
        } catch (Exception e) {
            item.setStatus(-1);
            item.setMessage(e.getMessage());
            log.debug("probe plugin download source failure: {}", item.getUrl(), e);
            return item;
        }
    }

    private static boolean isAvailableStatus(int status) {
        for (int available : AVAILABLE_STATUS) {
            if (available == status) {
                return true;
            }
        }
        return false;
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
