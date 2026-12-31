/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.monitor;

import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.model.data.MonitorModel;
import org.springframework.stereotype.Component;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * TCP 端口连通性检查器
 *
 * @author bwcx_jzy
 * @since 2026/12/31
 */
@Component
public class PortMonitorChecker implements MonitorChecker {

    private static final int DEFAULT_TIMEOUT = 5;

    @Override
    public MonitorModel.MonitorType type() {
        return MonitorModel.MonitorType.port;
    }

    @Override
    public void validate(MonitorModel model) {
        List<MonitorModel.MonitorTarget> targets = model.targets();
        if (targets == null || targets.isEmpty()) {
            throw new IllegalArgumentException(I18nMessageUtil.get("i18n.monitor_targets_required.82c9"));
        }
        Set<String> keys = new HashSet<>();
        for (MonitorModel.MonitorTarget target : targets) {
            if (target == null) {
                throw new IllegalArgumentException(I18nMessageUtil.get("i18n.monitor_targets_required.82c9"));
            }
            this.validateHost(target.getHost());
            int port = this.port(target);
            this.validateTimeout(target.getTimeoutSeconds());
            String targetKey = target.getHost().trim() + ":" + port;
            if (!keys.add(targetKey)) {
                throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_target_duplicate.fef6"), targetKey));
            }
        }
    }

    @Override
    public List<MonitorCheckResult> check(MonitorModel model) {
        List<MonitorCheckResult> results = new ArrayList<>();
        List<MonitorModel.MonitorTarget> targets = model.targets();
        if (targets == null) {
            return results;
        }
        for (MonitorModel.MonitorTarget target : targets) {
            if (target != null) {
                results.add(this.checkTarget(target));
            }
        }
        return results;
    }

    private MonitorCheckResult checkTarget(MonitorModel.MonitorTarget target) {
        String host = StrUtil.trim(target.getHost());
        Integer portValue = target.getPort();
        int port = portValue == null ? 0 : portValue;
        String targetKey = host + ":" + port;
        MonitorCheckResult result = new MonitorCheckResult();
        result.setTargetKey(targetKey);
        result.setTargetName(StrUtil.blankToDefault(target.getName(), targetKey));
        JSONObject metrics = new JSONObject();
        long start = System.currentTimeMillis();
        Socket socket = null;
        try {
            if (StrUtil.isBlank(host)) {
                throw new IllegalArgumentException(I18nMessageUtil.get("i18n.monitor_host_required.951a"));
            }
            if (portValue == null) {
                throw new IllegalArgumentException(I18nMessageUtil.get("i18n.monitor_port_required.eea1"));
            }
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_port_invalid.6ab8"), port));
            }
            socket = new Socket();
            socket.connect(new InetSocketAddress(host, port), this.timeoutMillis(target.getTimeoutSeconds()));
            long connectMs = System.currentTimeMillis() - start;
            metrics.put("connectMs", connectMs);
            result.setMetrics(metrics);
            result.setOk(true);
            result.setContent(StrUtil.format(I18nMessageUtil.get("i18n.port_monitor_ok_summary.b9a4"), connectMs));
        } catch (Exception e) {
            long connectMs = System.currentTimeMillis() - start;
            metrics.put("connectMs", connectMs);
            result.setMetrics(metrics);
            result.setOk(false);
            result.setTitle(I18nMessageUtil.get("i18n.port_monitor_failed_title.ca02"));
            result.setContent(StrUtil.format(I18nMessageUtil.get("i18n.port_monitor_failed.af25"), this.shortErrorMessage(e)));
        } finally {
            if (socket != null) {
                try {
                    socket.close();
                } catch (Exception e) {
                    // 忽略关闭异常
                }
            }
        }
        return result;
    }

    private void validateHost(String host) {
        if (StrUtil.isBlank(host)) {
            throw new IllegalArgumentException(I18nMessageUtil.get("i18n.monitor_host_required.951a"));
        }
        String value = host.trim();
        if (value.contains("://") || value.contains("/")) {
            throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_host_invalid.a251"), value));
        }
    }

    private int port(MonitorModel.MonitorTarget target) {
        Integer port = target.getPort();
        if (port == null) {
            throw new IllegalArgumentException(I18nMessageUtil.get("i18n.monitor_port_required.eea1"));
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_port_invalid.6ab8"), port));
        }
        return port;
    }

    private void validateTimeout(Integer timeout) {
        if (timeout != null && (timeout < 1 || timeout > 60)) {
            throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_timeout_invalid.7461"), timeout));
        }
    }

    private int timeoutMillis(Integer timeout) {
        int seconds = timeout == null ? DEFAULT_TIMEOUT : timeout;
        seconds = Math.max(1, Math.min(60, seconds));
        return seconds * 1000;
    }

    private String shortErrorMessage(Exception e) {
        String message = e.getMessage();
        if (StrUtil.isBlank(message)) {
            message = e.getClass().getSimpleName();
        }
        message = message.replace('\r', ' ').replace('\n', ' ');
        return message.length() > 200 ? message.substring(0, 200) : message;
    }
}
