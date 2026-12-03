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

import cn.hutool.core.util.ReUtil;
import cn.hutool.core.util.StrUtil;

import java.net.InetAddress;
import java.net.URI;

/**
 * 插件下载源地址校验
 * <p>
 * 下载源可以在「系统管理 → 外部配置」里由有编辑权限的账号改写，服务端会按这些地址发起请求；
 * 因此读取配置与发起请求前都要校验地址，避免服务端被当成访问内网或本机的跳板。
 * <p>
 * 规则：只允许 https、不允许 userinfo、只允许默认端口（443）、不允许 IP 字面量与 localhost。
 * {@link #check(String)} 只做语法判定（读取配置时用，不做 DNS 解析，避免离线环境拖慢首访）；
 * {@link #checkResolved(String)} 额外校验域名解析结果（真正发起请求前用）。
 * 域名解析失败不算非法——离线环境下内置配置仍然可用，实际请求失败由调用方降级处理。
 *
 * @author bwcx_jzy
 * @since 2026/12/3
 */
public final class PluginSourceUrlGuard {

    /**
     * 允许的协议
     */
    private static final String ALLOWED_SCHEME = "https";

    /**
     * 允许的端口（-1 表示使用协议默认端口）
     */
    private static final int DEFAULT_PORT = -1;
    private static final int HTTPS_PORT = 443;

    /**
     * IPv4 字面量（含被浏览器接受的简写形式）
     */
    private static final String IPV4_REGEX = "^\\d{1,3}(\\.\\d{1,3}){0,3}$";

    /**
     * 十六进制整数型地址（如 http://0x7f000001/）
     */
    private static final String HEX_IP_REGEX = "^0x[0-9a-f]+$";

    /**
     * 地址模板占位符，例如 ${version}、${arch}
     */
    private static final String PLACEHOLDER_REGEX = "\\$\\{[^}]*}";

    private PluginSourceUrlGuard() {
    }

    /**
     * 校验地址（只做语法判定），合法返回 null，非法返回原因
     * <p>
     * 原因只用于日志与探测结果，不含凭据等敏感信息。
     *
     * @param url 地址
     * @return 非法原因，合法时为 null
     */
    public static String check(String url) {
        URI uri = parse(url);
        if (uri == null) {
            return StrUtil.isBlank(url) ? "empty url" : "malformed url";
        }
        String scheme = uri.getScheme();
        if (!ALLOWED_SCHEME.equalsIgnoreCase(StrUtil.nullToEmpty(scheme))) {
            return "scheme not allowed";
        }
        if (StrUtil.isNotEmpty(uri.getRawUserInfo()) || StrUtil.contains(uri.getRawAuthority(), "@")) {
            return "userinfo not allowed";
        }
        String host = uri.getHost();
        if (StrUtil.isBlank(host)) {
            return "host missing";
        }
        int port = uri.getPort();
        if (port != DEFAULT_PORT && port != HTTPS_PORT) {
            return "port not allowed";
        }
        String lowerHost = StrUtil.trim(host).toLowerCase();
        if (lowerHost.startsWith("[") || lowerHost.contains(":")
            || ReUtil.isMatch(IPV4_REGEX, lowerHost) || ReUtil.isMatch(HEX_IP_REGEX, lowerHost)) {
            return "ip literal not allowed";
        }
        if ("localhost".equals(lowerHost) || lowerHost.endsWith(".localhost") || lowerHost.endsWith(".local")) {
            return "loopback host not allowed";
        }
        return null;
    }

    /**
     * 校验地址并校验解析结果（发起请求前使用）
     *
     * @param url 地址
     * @return 非法原因，合法时为 null
     */
    public static String checkResolved(String url) {
        String reason = check(url);
        if (reason != null) {
            return reason;
        }
        URI uri = parse(url);
        if (uri == null || StrUtil.isBlank(uri.getHost())) {
            return "malformed url";
        }
        try {
            for (InetAddress address : InetAddress.getAllByName(uri.getHost())) {
                if (isForbiddenAddress(address)) {
                    return "resolved to internal address";
                }
            }
        } catch (Exception e) {
            // 域名无法解析：不据此判定非法，交给实际请求失败降级
            return null;
        }
        return null;
    }

    /**
     * 解析地址：模板占位符会先替换成安全字符，否则带 ${version} 的合法模板无法通过 URI 解析
     *
     * @param url 地址
     * @return URI，无法解析返回 null
     */
    private static URI parse(String url) {
        if (StrUtil.isBlank(url)) {
            return null;
        }
        String candidate = ReUtil.replaceAll(StrUtil.trim(url), PLACEHOLDER_REGEX, "v");
        try {
            return new URI(candidate);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 判定是否为不允许访问的地址类型
     *
     * @param address 地址
     * @return true 表示禁止访问
     */
    private static boolean isForbiddenAddress(InetAddress address) {
        if (address == null) {
            return true;
        }
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
            || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        // 保留地址段：0.0.0.0/8、100.64.0.0/10（运营商级 NAT）、198.18.0.0/15（基准测试）
        String ip = address.getHostAddress();
        if (ip == null) {
            return true;
        }
        String[] parts = ip.split("\\.");
        if (parts.length != 4) {
            // IPv6 已由上面的 Loopback/LinkLocal/AnyLocal 覆盖，其余放行
            return false;
        }
        try {
            int first = Integer.parseInt(parts[0]);
            int second = Integer.parseInt(parts[1]);
            if (first == 0) {
                return true;
            }
            if (first == 100 && second >= 64 && second <= 127) {
                return true;
            }
            return first == 198 && (second == 18 || second == 19);
        } catch (NumberFormatException e) {
            return true;
        }
    }
}
