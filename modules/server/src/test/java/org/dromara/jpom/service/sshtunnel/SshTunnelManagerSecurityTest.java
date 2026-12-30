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

import com.jcraft.jsch.Session;
import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.model.data.SshTunnelModel;
import org.dromara.jpom.service.node.ssh.SshService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;

/**
 * SSH 隧道启动入口安全校验
 * <p>
 * 自动拉起与历史数据不经过保存接口：启动前必须复校监听地址/反向目标，
 * SOCKS5 服务本身也要拒绝非回环绑定。
 */
class SshTunnelManagerSecurityTest {

    private SshService sshService;
    private SshTunnelManager manager;

    @BeforeEach
    void setUp() {
        TestI18nSupport.init();
        this.sshService = Mockito.mock(SshService.class);
        this.manager = new SshTunnelManager(this.sshService);
    }

    private SshTunnelModel model(String type, String listenAddress, String targetHost) {
        SshTunnelModel model = new SshTunnelModel("t-1");
        model.setName("legacy");
        model.setSshId("ssh-1");
        model.setType(type);
        model.setListenAddress(listenAddress);
        model.setListenPort(11080);
        model.setTargetHost(targetHost);
        model.setTargetPort(8080);
        return model;
    }

    @Test
    void managerRejectsLegacyWildcardDynamicTunnel() {
        SshTunnelModel model = this.model("DYNAMIC", "0.0.0.0", null);
        Assertions.assertThrows(IllegalArgumentException.class, () -> this.manager.start(model));
        Mockito.verifyNoInteractions(this.sshService);
    }

    @Test
    void managerRejectsLegacyRemoteLoopbackTarget() {
        SshTunnelModel model = this.model("REMOTE", "", "127.0.0.1");
        Assertions.assertThrows(IllegalArgumentException.class, () -> this.manager.start(model));
        Mockito.verifyNoInteractions(this.sshService);
    }

    @Test
    void managerAcceptsLoopbackTunnelAndReachesSshLookup() {
        SshTunnelModel model = this.model("DYNAMIC", "127.0.0.1", null);
        Mockito.when(this.sshService.getByKey("ssh-1")).thenReturn(null);
        Assertions.assertThrows(IllegalArgumentException.class, () -> this.manager.start(model));
        Mockito.verify(this.sshService).getByKey("ssh-1");
    }

    @Test
    void socks5ServerRefusesNonLoopbackBind() {
        Socks5ProxyServer server = new Socks5ProxyServer("0.0.0.0", 0, Mockito.mock(Session.class), 1000);
        try {
            Assertions.assertThrows(IOException.class, server::start);
        } finally {
            server.close();
        }
    }
}
