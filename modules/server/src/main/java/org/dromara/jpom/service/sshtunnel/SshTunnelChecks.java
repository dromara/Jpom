/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.sshtunnel;

import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.model.data.SshTunnelModel;
import org.dromara.jpom.model.sshtunnel.SshTunnelType;
import org.springframework.util.Assert;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.UnknownHostException;

/**
 * SSH 隧道参数校验与端口探测（纯函数，便于单测）
 * <p>
 * 校验规则集中在这里：保存接口与启动流程共用同一套判断，避免「保存能过、启动才炸」。
 *
 * @author bwcx_jzy
 * @since 2026/11/30
 */
public final class SshTunnelChecks {

    /**
     * 合法端口下限
     */
    public static final int MIN_PORT = 1;
    /**
     * 合法端口上限
     */
    public static final int MAX_PORT = 65535;
    /**
     * 默认监听地址：只对本机开放
     */
    public static final String DEFAULT_LISTEN_ADDRESS = "127.0.0.1";

    private static final String IPV4_PATTERN = "^\\d{1,3}(\\.\\d{1,3}){3}$";

    private SshTunnelChecks() {
    }

    /**
     * 校验并规范化隧道配置（就地修正名称/类型/监听地址）
     *
     * @param model 隧道配置
     */
    public static void assertValid(SshTunnelModel model) {
        Assert.notNull(model, I18nMessageUtil.get("i18n.ssh_tunnel_not_exist.f859"));
        String name = StrUtil.trimToEmpty(model.getName());
        Assert.hasText(name, I18nMessageUtil.get("i18n.ssh_tunnel_name_required.5bb5"));
        Assert.isTrue(name.length() <= 100, StrUtil.format(I18nMessageUtil.get("i18n.ssh_tunnel_name_too_long.c3d0"), 100));
        model.setName(name);
        Assert.hasText(StrUtil.trimToEmpty(model.getSshId()), I18nMessageUtil.get("i18n.ssh_tunnel_ssh_required.e7f1"));
        SshTunnelType type = model.typeEnum();
        Assert.notNull(type, StrUtil.format(I18nMessageUtil.get("i18n.ssh_tunnel_type_unsupported.7d85"), StrUtil.toStringOrNull(model.getType())));
        model.setType(type.name());
        // 监听端
        String listenAddress = StrUtil.trimToEmpty(model.getListenAddress());
        if (type.listenOnLocal()) {
            listenAddress = StrUtil.emptyToDefault(listenAddress, DEFAULT_LISTEN_ADDRESS);
            Assert.isTrue(isListenAddress(listenAddress), StrUtil.format(I18nMessageUtil.get("i18n.ssh_tunnel_listen_address_invalid.dba6"), listenAddress));
        } else {
            // 反向转发：监听地址由目标机 sshd 的 GatewayPorts 决定，不回显也不落库
            listenAddress = StrUtil.EMPTY;
        }
        model.setListenAddress(listenAddress);
        Assert.notNull(model.getListenPort(), StrUtil.format(I18nMessageUtil.get("i18n.ssh_tunnel_listen_port_invalid.ad48"), MIN_PORT, MAX_PORT));
        Assert.isTrue(isPort(model.getListenPort()), StrUtil.format(I18nMessageUtil.get("i18n.ssh_tunnel_listen_port_invalid.ad48"), MIN_PORT, MAX_PORT));
        // 目标
        if (type.needTarget()) {
            String targetHost = StrUtil.trimToEmpty(model.getTargetHost());
            Assert.hasText(targetHost, I18nMessageUtil.get("i18n.ssh_tunnel_target_required.3ec1"));
            Assert.isTrue(targetHost.length() <= 200 && !StrUtil.containsAny(targetHost, " ", "\t", "\r", "\n"),
                I18nMessageUtil.get("i18n.ssh_tunnel_target_required.3ec1"));
            model.setTargetHost(targetHost);
            Assert.notNull(model.getTargetPort(), StrUtil.format(I18nMessageUtil.get("i18n.ssh_tunnel_target_port_invalid.e2de"), MIN_PORT, MAX_PORT));
            Assert.isTrue(isPort(model.getTargetPort()), StrUtil.format(I18nMessageUtil.get("i18n.ssh_tunnel_target_port_invalid.e2de"), MIN_PORT, MAX_PORT));
            // 反向转发（-R）的目标连接由 Jpom 服务端发起：禁止回环/链路本地/CGNAT 等服务端敏感地址
            if (type == SshTunnelType.REMOTE) {
                Assert.isTrue(isRemoteTargetAllowed(targetHost),
                    StrUtil.format(I18nMessageUtil.get("i18n.ssh_tunnel_target_forbidden.6d2a"), targetHost));
            }
        } else {
            model.setTargetHost(StrUtil.EMPTY);
            model.setTargetPort(null);
        }
        model.setRemark(StrUtil.sub(StrUtil.trimToEmpty(model.getRemark()), 0, 200));
    }

    /**
     * 端口是否合法
     *
     * @param port 端口
     * @return true 合法
     */
    public static boolean isPort(Integer port) {
        return port != null && port >= MIN_PORT && port <= MAX_PORT;
    }

    /**
     * 监听地址是否合法（只接受字面量 IP 与 localhost，避免保存时触发 DNS 解析）
     *
     * @param address 地址
     * @return true 合法
     */
    public static boolean isListenAddress(String address) {
        if (StrUtil.isEmpty(address)) {
            return false;
        }
        if (StrUtil.equalsIgnoreCase("localhost", address)) {
            return true;
        }
        boolean ipv4Literal = address.matches(IPV4_PATTERN);
        if (!ipv4Literal && !StrUtil.contains(address, ':')) {
            // 非 IPv4 字面量且不含冒号：一定是主机名，拒绝
            return false;
        }
        try {
            InetAddress inetAddress = InetAddress.getByName(address);
            if (ipv4Literal) {
                if (!(inetAddress instanceof Inet4Address)) {
                    return false;
                }
            } else if (!(inetAddress instanceof Inet6Address)) {
                return false;
            }
            // 只允许回环地址：SOCKS5 无认证、本地转发同样不应暴露到服务端其它网卡
            return inetAddress.isLoopbackAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }

    /**
     * 反向转发目标是否允许（目标连接由 Jpom 服务端发起）
     * <p>
     * 拒绝回环、链路本地（含 169.254.169.254）、未指定、组播与 CGNAT（100.64.0.0/10）；
     * 主机名在服务端解析后逐个地址检查，解析失败也拒绝。
     *
     * @param targetHost 目标主机
     * @return true 允许
     */
    public static boolean isRemoteTargetAllowed(String targetHost) {
        if (StrUtil.isBlank(targetHost)) {
            return false;
        }
        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(targetHost);
        } catch (UnknownHostException e) {
            return false;
        }
        for (InetAddress address : addresses) {
            if (isForbiddenRemoteTarget(address)) {
                return false;
            }
        }
        return true;
    }

    static boolean isForbiddenRemoteTarget(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int first = bytes[0] & 0xff;
            int second = bytes[1] & 0xff;
            // 100.64.0.0/10（CGNAT）
            return first == 100 && (second & 0xc0) == 64;
        }
        return false;
    }

    /**
     * 探测本机端口是否可绑定
     *
     * @param address 监听地址
     * @param port    端口
     * @return true 可用
     */
    public static boolean portAvailable(String address, Integer port) {
        if (!isPort(port)) {
            return false;
        }
        String bindAddress = StrUtil.emptyToDefault(address, DEFAULT_LISTEN_ADDRESS);
        try (ServerSocket socket = new ServerSocket()) {
            socket.setReuseAddress(false);
            InetAddress inetAddress = StrUtil.equalsIgnoreCase("localhost", bindAddress)
                ? InetAddress.getLoopbackAddress()
                : InetAddress.getByName(bindAddress);
            socket.bind(new InetSocketAddress(inetAddress, port), 1);
            return true;
        } catch (IOException | SecurityException e) {
            return false;
        }
    }
}
