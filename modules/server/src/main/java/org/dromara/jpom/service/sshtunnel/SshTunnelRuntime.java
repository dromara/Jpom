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

/**
 * 一条隧道的运行实例：一个独立 SSH 会话 + 可选的 SOCKS5 监听
 * <p>
 * 运行期状态只认这个对象；库里的 lastStatus 只是最近一次操作结果。
 *
 * @author bwcx_jzy
 * @since 2026/11/30
 */
public class SshTunnelRuntime {

    private final String tunnelId;
    private final String type;
    private final Session session;
    private final Socks5ProxyServer socks;
    private final long startTime;

    public SshTunnelRuntime(String tunnelId, String type, Session session, Socks5ProxyServer socks) {
        this.tunnelId = tunnelId;
        this.type = type;
        this.session = session;
        this.socks = socks;
        this.startTime = System.currentTimeMillis();
    }

    public String getTunnelId() {
        return tunnelId;
    }

    public String getType() {
        return type;
    }

    public long getStartTime() {
        return startTime;
    }

    /**
     * 是否仍然存活：SSH 会话连通，动态转发额外要求 SOCKS5 监听在跑
     *
     * @return true 存活
     */
    public boolean alive() {
        if (this.session == null || !this.session.isConnected()) {
            return false;
        }
        return this.socks == null || this.socks.isRunning();
    }

    /**
     * 关闭隧道：先停 SOCKS5 监听，再断开会话（转发随会话一起消失）
     */
    public void close() {
        if (this.socks != null) {
            this.socks.close();
        }
        if (this.session != null) {
            this.session.disconnect();
        }
    }
}
