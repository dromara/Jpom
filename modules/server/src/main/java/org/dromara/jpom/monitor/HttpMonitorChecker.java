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

import cn.hutool.core.lang.RegexPool;
import cn.hutool.core.util.ReUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.model.data.MonitorModel;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HTTP 监控检查器
 *
 * @author bwcx_jzy
 * @since 2026/12/31
 */
@Component
public class HttpMonitorChecker implements MonitorChecker {

    private static final int DEFAULT_TIMEOUT = 10;
    private static final String DEFAULT_EXPECT_STATUS = "200-399";
    private static final int MAX_KEYWORD_LENGTH = 200;
    private static final int MAX_BODY_BYTES = 8 * 1024;
    private static final Pattern SINGLE_STATUS = Pattern.compile("^[0-9]{3}$");
    private static final Pattern RANGE_STATUS = Pattern.compile("^([0-9]{3})-([0-9]{3})$");

    @Override
    public MonitorModel.MonitorType type() {
        return MonitorModel.MonitorType.http;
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
            String url = target.getUrl();
            this.validateUrl(url);
            String method = this.normalizeMethod(target.getMethod());
            if (!"GET".equals(method) && !"HEAD".equals(method)) {
                throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_http_method_invalid.9cff"), StrUtil.nullToEmpty(target.getMethod())));
            }
            this.parseExpectStatus(target.getExpectStatus());
            String keyword = target.getKeyword();
            if (keyword != null && keyword.length() > MAX_KEYWORD_LENGTH) {
                throw new IllegalArgumentException(I18nMessageUtil.get("i18n.monitor_keyword_too_long.89e9"));
            }
            if ("HEAD".equals(method) && StrUtil.isNotEmpty(keyword)) {
                throw new IllegalArgumentException(I18nMessageUtil.get("i18n.monitor_head_keyword_not_allowed.66ea"));
            }
            this.validateTimeout(target.getTimeoutSeconds());
            if (!keys.add(url)) {
                throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_target_duplicate.fef6"), url));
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
        String urlText = target.getUrl();
        MonitorCheckResult result = new MonitorCheckResult();
        result.setTargetKey(urlText);
        result.setTargetName(StrUtil.blankToDefault(target.getName(), urlText));
        JSONObject metrics = new JSONObject();
        long start = System.currentTimeMillis();
        HttpURLConnection connection = null;
        try {
            String method = this.normalizeMethod(target.getMethod());
            if (!"GET".equals(method) && !"HEAD".equals(method)) {
                method = "GET";
            }
            URL url = new URL(urlText);
            connection = (HttpURLConnection) url.openConnection();
            int timeoutMillis = this.timeoutMillis(target.getTimeoutSeconds());
            connection.setConnectTimeout(timeoutMillis);
            connection.setReadTimeout(timeoutMillis);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestMethod(method);
            int statusCode = connection.getResponseCode();
            long responseMs = System.currentTimeMillis() - start;
            metrics.put("statusCode", statusCode);
            metrics.put("responseMs", responseMs);
            result.setMetrics(metrics);
            result.setContent(StrUtil.format(I18nMessageUtil.get("i18n.http_monitor_ok_summary.b47f"), statusCode, responseMs));
            int[] expectRange = this.parseExpectStatus(target.getExpectStatus());
            boolean statusOk = statusCode >= expectRange[0] && statusCode <= expectRange[1];
            boolean keywordOk = true;
            String keywordProblem = null;
            String keyword = target.getKeyword();
            if (StrUtil.isNotEmpty(keyword)) {
                if ("HEAD".equals(method)) {
                    keywordOk = false;
                    keywordProblem = I18nMessageUtil.get("i18n.monitor_head_keyword_not_allowed.66ea");
                } else {
                    String body = this.readBody(connection, statusCode);
                    boolean contains = body.contains(keyword);
                    if (Boolean.TRUE.equals(target.getKeywordInverted())) {
                        keywordOk = !contains;
                        if (!keywordOk) {
                            keywordProblem = StrUtil.format(I18nMessageUtil.get("i18n.http_monitor_keyword_forbidden.71e3"), keyword);
                        }
                    } else {
                        keywordOk = contains;
                        if (!keywordOk) {
                            keywordProblem = StrUtil.format(I18nMessageUtil.get("i18n.http_monitor_keyword_missing.0e78"), keyword);
                        }
                    }
                }
            }
            if (!statusOk) {
                result.setOk(false);
                result.setTitle(I18nMessageUtil.get("i18n.http_monitor_abnormal_title.1982"));
                result.setContent(StrUtil.format(I18nMessageUtil.get("i18n.http_monitor_status_mismatch.669d"), statusCode,
                    StrUtil.blankToDefault(target.getExpectStatus(), DEFAULT_EXPECT_STATUS)));
            } else if (!keywordOk) {
                result.setOk(false);
                result.setTitle(I18nMessageUtil.get("i18n.http_monitor_abnormal_title.1982"));
                result.setContent(keywordProblem);
            } else {
                result.setOk(true);
            }
        } catch (Exception e) {
            long responseMs = System.currentTimeMillis() - start;
            metrics.put("statusCode", -1);
            metrics.put("responseMs", responseMs);
            result.setMetrics(metrics);
            result.setOk(false);
            result.setTitle(I18nMessageUtil.get("i18n.http_monitor_abnormal_title.1982"));
            result.setContent(StrUtil.format(I18nMessageUtil.get("i18n.http_monitor_request_failed.7a62"), this.shortErrorMessage(e)));
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
        return result;
    }

    private String readBody(HttpURLConnection connection, int statusCode) throws IOException {
        InputStream inputStream = statusCode >= 400 ? connection.getErrorStream() : connection.getInputStream();
        if (inputStream == null) {
            return StrUtil.EMPTY;
        }
        try (InputStream in = inputStream) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int total = 0;
            while (total < MAX_BODY_BYTES) {
                int read = in.read(buffer, 0, Math.min(buffer.length, MAX_BODY_BYTES - total));
                if (read < 0) {
                    break;
                }
                out.write(buffer, 0, read);
                total += read;
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private void validateUrl(String url) {
        if (StrUtil.isBlank(url) || !ReUtil.isMatch(RegexPool.URL_HTTP, url)) {
            throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_http_url_invalid.8254"), StrUtil.nullToEmpty(url)));
        }
        try {
            URL parsed = new URL(url);
            String protocol = parsed.getProtocol();
            if (!"http".equalsIgnoreCase(protocol) && !"https".equalsIgnoreCase(protocol)) {
                throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_http_url_invalid.8254"), url));
            }
            if (StrUtil.isBlank(parsed.getHost()) || parsed.getUserInfo() != null) {
                throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_http_url_invalid.8254"), url));
            }
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_http_url_invalid.8254"), url));
        }
    }

    private String normalizeMethod(String method) {
        return StrUtil.blankToDefault(method, "GET").trim().toUpperCase(Locale.ROOT);
    }

    private int[] parseExpectStatus(String expectStatus) {
        String value = StrUtil.blankToDefault(expectStatus, DEFAULT_EXPECT_STATUS).trim();
        if (SINGLE_STATUS.matcher(value).matches()) {
            int code = Integer.parseInt(value);
            return new int[]{code, code};
        }
        Matcher matcher = RANGE_STATUS.matcher(value);
        if (matcher.matches()) {
            int low = Integer.parseInt(matcher.group(1));
            int high = Integer.parseInt(matcher.group(2));
            if (low <= high) {
                return new int[]{low, high};
            }
        }
        throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_expect_status_invalid.5bb0"), value));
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
