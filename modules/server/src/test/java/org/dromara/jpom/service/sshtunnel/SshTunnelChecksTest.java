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

import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.model.data.SshTunnelModel;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.ServerSocket;

/**
 * SSH 隧道参数校验与端口探测
 * <p>
 * 这些规则同时被「保存」与「启动」使用：这里锁住行为，避免以后只改一处导致「保存能过、启动才炸」。
 *
 * @author bwcx_jzy
 * @since 2026/11/30
 */
class SshTunnelChecksTest {

    @BeforeEach
    void setUp() {
        TestI18nSupport.init();
    }

    private SshTunnelModel localModel() {
        SshTunnelModel model = new SshTunnelModel();
        model.setName("db");
        model.setSshId("ssh-1");
        model.setType("local");
        model.setListenAddress("");
        model.setListenPort(15432);
        model.setTargetHost("db.internal");
        model.setTargetPort(5432);
        return model;
    }

    @Test
    void validLocalTunnelIsNormalized() {
        SshTunnelModel model = this.localModel();
        SshTunnelChecks.assertValid(model);
        Assertions.assertEquals("LOCAL", model.getType());
        Assertions.assertEquals("127.0.0.1", model.getListenAddress());
        Assertions.assertEquals("127.0.0.1:15432", model.listenDesc());
        Assertions.assertEquals("db.internal:5432", model.targetDesc());
    }

    @Test
    void nameAndSshIdRequired() {
        SshTunnelModel noName = this.localModel();
        noName.setName("  ");
        Assertions.assertThrows(IllegalArgumentException.class, () -> SshTunnelChecks.assertValid(noName));

        SshTunnelModel noSsh = this.localModel();
        noSsh.setSshId(null);
        Assertions.assertThrows(IllegalArgumentException.class, () -> SshTunnelChecks.assertValid(noSsh));
    }

    @Test
    void unsupportedTypeRejected() {
        SshTunnelModel model = this.localModel();
        model.setType("SOCKS4");
        Assertions.assertThrows(IllegalArgumentException.class, () -> SshTunnelChecks.assertValid(model));
    }

    @Test
    void portRangeEnforced() {
        SshTunnelModel zero = this.localModel();
        zero.setListenPort(0);
        Assertions.assertThrows(IllegalArgumentException.class, () -> SshTunnelChecks.assertValid(zero));

        SshTunnelModel tooLarge = this.localModel();
        tooLarge.setListenPort(65536);
        Assertions.assertThrows(IllegalArgumentException.class, () -> SshTunnelChecks.assertValid(tooLarge));

        SshTunnelModel noTargetPort = this.localModel();
        noTargetPort.setTargetPort(null);
        Assertions.assertThrows(IllegalArgumentException.class, () -> SshTunnelChecks.assertValid(noTargetPort));

        Assertions.assertTrue(SshTunnelChecks.isPort(SshTunnelChecks.MIN_PORT));
        Assertions.assertTrue(SshTunnelChecks.isPort(SshTunnelChecks.MAX_PORT));
        Assertions.assertFalse(SshTunnelChecks.isPort(SshTunnelChecks.MAX_PORT + 1));
        Assertions.assertFalse(SshTunnelChecks.isPort(null));
    }

    @Test
    void listenAddressMustBeLiteral() {
        // 主机名会让保存动作触发 DNS 解析（且解析结果不稳定），一律拒绝
        Assertions.assertFalse(SshTunnelChecks.isListenAddress("example.com"));
        Assertions.assertFalse(SshTunnelChecks.isListenAddress(""));
        Assertions.assertTrue(SshTunnelChecks.isListenAddress("127.0.0.1"));
        Assertions.assertTrue(SshTunnelChecks.isListenAddress("127.0.0.2"));
        Assertions.assertTrue(SshTunnelChecks.isListenAddress("localhost"));
        Assertions.assertTrue(SshTunnelChecks.isListenAddress("::1"));
        // 只允许回环：通配地址与非回环 IP 一律拒绝
        Assertions.assertFalse(SshTunnelChecks.isListenAddress("0.0.0.0"));
        Assertions.assertFalse(SshTunnelChecks.isListenAddress("::"));
        Assertions.assertFalse(SshTunnelChecks.isListenAddress("10.0.0.1"));

        SshTunnelModel model = this.localModel();
        model.setListenAddress("example.com");
        Assertions.assertThrows(IllegalArgumentException.class, () -> SshTunnelChecks.assertValid(model));
    }

    @Test
    void dynamicTunnelDropsTarget() {
        SshTunnelModel model = this.localModel();
        model.setType("DYNAMIC");
        SshTunnelChecks.assertValid(model);
        Assertions.assertEquals("", model.getTargetHost());
        Assertions.assertNull(model.getTargetPort());
        Assertions.assertEquals("SOCKS5", model.targetDesc());
    }

    @Test
    void remoteTunnelIgnoresListenAddress() {
        SshTunnelModel model = this.localModel();
        model.setType("REMOTE");
        model.setTargetHost("10.0.0.5");
        model.setListenAddress("0.0.0.0");
        SshTunnelChecks.assertValid(model);
        // 反向转发的监听地址由目标机 sshd 的 GatewayPorts 决定
        Assertions.assertEquals("", model.getListenAddress());
    }

    @Test
    void wildcardListenAddressRejected() {
        SshTunnelModel local = this.localModel();
        local.setListenAddress("0.0.0.0");
        Assertions.assertThrows(IllegalArgumentException.class, () -> SshTunnelChecks.assertValid(local));

        SshTunnelModel dynamic = this.localModel();
        dynamic.setType("DYNAMIC");
        dynamic.setListenAddress("::");
        Assertions.assertThrows(IllegalArgumentException.class, () -> SshTunnelChecks.assertValid(dynamic));
    }

    @Test
    void remoteTargetRestricted() {
        for (String target : new String[]{"127.0.0.1", "localhost", "::1", "169.254.169.254", "100.64.1.2", "0.0.0.0"}) {
            SshTunnelModel model = this.localModel();
            model.setType("REMOTE");
            model.setTargetHost(target);
            Assertions.assertThrows(IllegalArgumentException.class, () -> SshTunnelChecks.assertValid(model), target);
        }
        for (String target : new String[]{"10.0.0.5", "192.168.1.10", "8.8.8.8", "100.128.0.1"}) {
            SshTunnelModel model = this.localModel();
            model.setType("REMOTE");
            model.setTargetHost(target);
            Assertions.assertDoesNotThrow(() -> SshTunnelChecks.assertValid(model), target);
        }
        Assertions.assertFalse(SshTunnelChecks.isRemoteTargetAllowed("unresolvable.invalid"));
    }

    @Test
    void localTargetIsNotRestricted() {
        // LOCAL 的目标由目标机 sshd 发起连接，目标机回环是合法用法
        SshTunnelModel loopback = this.localModel();
        loopback.setTargetHost("127.0.0.1");
        Assertions.assertDoesNotThrow(() -> SshTunnelChecks.assertValid(loopback));
        SshTunnelModel metadata = this.localModel();
        metadata.setTargetHost("169.254.169.254");
        Assertions.assertDoesNotThrow(() -> SshTunnelChecks.assertValid(metadata));
    }

    @Test
    void portAvailabilityDetectsBoundPort() throws IOException {
        try (ServerSocket serverSocket = new ServerSocket(0)) {
            int port = serverSocket.getLocalPort();
            Assertions.assertFalse(SshTunnelChecks.portAvailable("127.0.0.1", port));
        }
    }

    @Test
    void portAvailabilityAcceptsClosedPort() throws IOException {
        int port;
        try (ServerSocket serverSocket = new ServerSocket(0)) {
            port = serverSocket.getLocalPort();
        }
        Assertions.assertTrue(SshTunnelChecks.portAvailable("127.0.0.1", port));
    }
}
