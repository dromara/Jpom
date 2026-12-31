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

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.model.data.MonitorModel;
import org.springframework.stereotype.Component;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.net.InetSocketAddress;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * SSL 证书到期检查器
 *
 * @author bwcx_jzy
 * @since 2026/12/31
 */
@Slf4j
@Component
public class SslMonitorChecker implements MonitorChecker {

    private static final int DEFAULT_TIMEOUT = 10;
    private static final int DEFAULT_PORT = 443;
    private static final int DEFAULT_EXPIRE_DAYS = 30;
    private static final long ONE_DAY_MILLIS = 86400000L;
    /**
     * 证书到期监控需要读取自签名或已过期证书的到期时间，不校验信任链
     */
    private static final TrustManager[] TRUST_ALL = new TrustManager[]{
        new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) {
                // 不校验客户端证书
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) {
                // 不校验服务端证书信任链
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        }
    };

    @Override
    public MonitorModel.MonitorType type() {
        return MonitorModel.MonitorType.ssl;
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
            this.validateExpireDays(target.getExpireDays());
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
        int port = portValue == null ? DEFAULT_PORT : portValue;
        MonitorCheckResult result = baseResult(target, host, port);
        if (StrUtil.isBlank(host)) {
            result.setTitle(I18nMessageUtil.get("i18n.ssl_monitor_handshake_title.8855"));
            result.setContent(StrUtil.format(I18nMessageUtil.get("i18n.ssl_monitor_handshake_failed.1dca"), I18nMessageUtil.get("i18n.monitor_host_required.951a")));
            return result;
        }
        SSLSocket socket = null;
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, TRUST_ALL, null);
            SSLSocketFactory factory = context.getSocketFactory();
            socket = (SSLSocket) factory.createSocket();
            int timeoutMillis = this.timeoutMillis(target.getTimeoutSeconds());
            socket.setSoTimeout(timeoutMillis);
            try {
                SSLParameters parameters = socket.getSSLParameters();
                parameters.setServerNames(Collections.singletonList(new SNIHostName(host)));
                socket.setSSLParameters(parameters);
            } catch (IllegalArgumentException e) {
                log.debug(I18nMessageUtil.get("i18n.ssl_monitor_handshake_failed.1dca"), e.getMessage());
            }
            socket.connect(new InetSocketAddress(host, port), timeoutMillis);
            socket.startHandshake();
            SSLSession session = socket.getSession();
            Certificate[] certificates = session.getPeerCertificates();
            X509Certificate certificate = (X509Certificate) certificates[0];
            long now = System.currentTimeMillis();
            return certificateResult(target, host, port, certificate.getNotAfter().getTime(), now);
        } catch (Exception e) {
            result.setOk(false);
            result.setTitle(I18nMessageUtil.get("i18n.ssl_monitor_handshake_title.8855"));
            result.setContent(StrUtil.format(I18nMessageUtil.get("i18n.ssl_monitor_handshake_failed.1dca"), this.shortErrorMessage(e)));
            return result;
        } finally {
            if (socket != null) {
                try {
                    socket.close();
                } catch (Exception e) {
                    log.debug("close ssl socket failed: {}", e.getMessage());
                }
            }
        }
    }

    static MonitorCheckResult certificateResult(MonitorModel.MonitorTarget target, String host, int port, long notAfterMillis, long now) {
        MonitorCheckResult result = baseResult(target, host, port);
        int expireDays = target.getExpireDays() == null ? DEFAULT_EXPIRE_DAYS : target.getExpireDays();
        long daysLeft = calculateDaysLeft(notAfterMillis, now);
        JSONObject metrics = new JSONObject();
        metrics.put("daysLeft", daysLeft);
        metrics.put("expireTime", notAfterMillis);
        result.setMetrics(metrics);
        result.setOk(daysLeft > expireDays);
        String expireDate = DateUtil.formatDate(new Date(notAfterMillis));
        if (result.isOk()) {
            result.setContent(StrUtil.format(I18nMessageUtil.get("i18n.ssl_monitor_ok_summary.0225"), daysLeft, expireDate));
        } else {
            result.setTitle(I18nMessageUtil.get("i18n.ssl_monitor_expiring_title.30d9"));
            result.setContent(StrUtil.format(I18nMessageUtil.get("i18n.ssl_monitor_expiring.0412"), daysLeft, expireDate, expireDays));
        }
        return result;
    }

    static long calculateDaysLeft(long notAfterMillis, long nowMillis) {
        return Math.floorDiv(notAfterMillis - nowMillis, ONE_DAY_MILLIS);
    }

    private static MonitorCheckResult baseResult(MonitorModel.MonitorTarget target, String host, int port) {
        String targetKey = host + ":" + port;
        MonitorCheckResult result = new MonitorCheckResult();
        result.setTargetKey(targetKey);
        result.setTargetName(StrUtil.blankToDefault(target.getName(), targetKey));
        result.setOk(false);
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
            return DEFAULT_PORT;
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_port_invalid.6ab8"), port));
        }
        return port;
    }

    private void validateExpireDays(Integer expireDays) {
        if (expireDays != null && (expireDays < 1 || expireDays > 365)) {
            throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_expire_days_invalid.07bf"), expireDays));
        }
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
