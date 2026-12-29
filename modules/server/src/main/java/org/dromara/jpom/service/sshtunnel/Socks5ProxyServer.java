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

import cn.hutool.core.io.IoUtil;
import cn.hutool.core.util.StrUtil;
import com.jcraft.jsch.ChannelDirectTCPIP;
import com.jcraft.jsch.Session;
import lombok.extern.slf4j.Slf4j;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 基于 SSH 会话的 SOCKS5 代理（对应 ssh 的 {@code -D}）
 * <p>
 * JSch 不提供动态转发，这里在本机起一个 SOCKS5 服务：每个客户端连接按 CONNECT 目标
 * 打开 SSH {@code direct-tcpip} 通道，流量由 SSH 通道承载，目标地址由客户端请求决定。
 * <p>
 * 只支持 CONNECT（不支持 BIND / UDP ASSOCIATE），不提供用户名口令认证——代理只应绑定回环地址。
 *
 * @author bwcx_jzy
 * @since 2026/11/30
 */
@Slf4j
public class Socks5ProxyServer {

    private final String bindAddress;
    private final int port;
    private final Session session;
    private final int connectTimeout;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Set<Socket> clients = ConcurrentHashMap.newKeySet();
    private final AtomicInteger threadIndex = new AtomicInteger();
    private final ExecutorService executor;
    private ServerSocket serverSocket;
    private Thread acceptThread;

    public Socks5ProxyServer(String bindAddress, int port, Session session, int connectTimeout) {
        this.bindAddress = StrUtil.emptyToDefault(bindAddress, SshTunnelChecks.DEFAULT_LISTEN_ADDRESS);
        this.port = port;
        this.session = session;
        this.connectTimeout = connectTimeout;
        this.executor = Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "sshtunnel-socks-" + this.port + "-" + this.threadIndex.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * 绑定端口并开始接受连接
     *
     * @throws IOException 绑定失败（端口占用等）
     */
    public void start() throws IOException {
        if (running.get()) {
            return;
        }
        ServerSocket socket = new ServerSocket();
        socket.setReuseAddress(true);
        InetAddress inetAddress = StrUtil.equalsIgnoreCase("localhost", this.bindAddress)
            ? InetAddress.getLoopbackAddress()
            : InetAddress.getByName(this.bindAddress);
        if (!inetAddress.isLoopbackAddress()) {
            // 无认证 SOCKS5 代理只允许绑定回环地址，避免暴露到服务端其它网卡
            socket.close();
            throw new IOException("SOCKS5 proxy only allows loopback bind address: " + this.bindAddress);
        }
        socket.bind(new InetSocketAddress(inetAddress, this.port), 128);
        this.serverSocket = socket;
        this.running.set(true);
        this.acceptThread = new Thread(this::acceptLoop, "sshtunnel-socks-accept-" + this.port);
        this.acceptThread.setDaemon(true);
        this.acceptThread.start();
    }

    public boolean isRunning() {
        return running.get();
    }

    /**
     * 关闭监听与全部在途连接
     */
    public void close() {
        this.running.set(false);
        IoUtil.close(this.serverSocket);
        this.serverSocket = null;
        for (Socket client : this.clients) {
            IoUtil.close(client);
        }
        this.clients.clear();
        this.executor.shutdownNow();
    }

    private void acceptLoop() {
        while (this.running.get()) {
            try {
                Socket client = this.serverSocket.accept();
                this.clients.add(client);
                this.executor.execute(() -> this.handle(client));
            } catch (IOException e) {
                if (this.running.get()) {
                    log.warn("ssh tunnel socks accept error: {}", e.getMessage());
                }
                return;
            }
        }
    }

    /**
     * 处理单个客户端连接：握手 → 读请求 → 打开 SSH 通道 → 双向转发
     *
     * @param client 客户端连接
     */
    private void handle(Socket client) {
        DataOutputStream out = null;
        ChannelDirectTCPIP channel = null;
        try {
            client.setTcpNoDelay(true);
            // 不使用缓冲流：缓冲流可能把 CONNECT 之后的应用数据读进缓冲区，导致转发时丢包
            DataInputStream in = new DataInputStream(client.getInputStream());
            out = new DataOutputStream(client.getOutputStream());
            if (!Socks5Protocol.handshake(in, out)) {
                return;
            }
            Socks5Request request = Socks5Protocol.readRequest(in);
            if (request.getCommand() != Socks5Protocol.CMD_CONNECT) {
                Socks5Protocol.writeReply(out, Socks5Protocol.REP_COMMAND_UNSUPPORTED);
                return;
            }
            channel = (ChannelDirectTCPIP) this.session.openChannel("direct-tcpip");
            channel.setHost(request.getHost());
            channel.setPort(request.getPort());
            channel.setOrgIPAddress(client.getInetAddress().getHostAddress());
            channel.setOrgPort(client.getPort());
            channel.connect(this.connectTimeout);
            Socks5Protocol.writeReply(out, Socks5Protocol.REP_SUCCESS);
            this.relay(client, channel);
        } catch (Socks5Exception e) {
            this.safeReply(out, e.getReplyCode());
        } catch (Exception e) {
            log.debug("ssh tunnel socks connect fail: {}", e.getMessage());
            this.safeReply(out, Socks5Protocol.REP_CONNECTION_REFUSED);
        } finally {
            if (channel != null) {
                try {
                    channel.disconnect();
                } catch (Exception ignored) {
                }
            }
            this.clients.remove(client);
            IoUtil.close(client);
        }
    }

    private void safeReply(DataOutputStream out, int replyCode) {
        if (out == null) {
            return;
        }
        try {
            Socks5Protocol.writeReply(out, replyCode);
        } catch (IOException ignored) {
        }
    }

    /**
     * 双向转发：上行在当前线程，下行独立线程；任一端结束即关闭两端
     *
     * @param client  客户端连接
     * @param channel SSH 通道
     */
    private void relay(Socket client, ChannelDirectTCPIP channel) {
        Thread up = new Thread(() -> this.copy(client, channel, true), "sshtunnel-socks-up-" + this.port);
        up.setDaemon(true);
        up.start();
        this.copy(client, channel, false);
    }

    private void copy(Socket client, ChannelDirectTCPIP channel, boolean clientToChannel) {
        byte[] buffer = new byte[8192];
        try {
            InputStream in = clientToChannel ? client.getInputStream() : channel.getInputStream();
            OutputStream out = clientToChannel ? channel.getOutputStream() : client.getOutputStream();
            int len;
            while ((len = in.read(buffer)) != -1) {
                out.write(buffer, 0, len);
                out.flush();
            }
        } catch (Exception ignored) {
            // 任一端关闭都会走到这里，属正常断开
        } finally {
            IoUtil.close(client);
            try {
                channel.disconnect();
            } catch (Exception ignored) {
            }
        }
    }
}
