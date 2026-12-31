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
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.assets.model.MachineSshModel;
import org.dromara.jpom.model.data.SshModel;
import org.dromara.jpom.model.data.SshTunnelModel;
import org.dromara.jpom.model.sshtunnel.SshTunnelType;
import org.dromara.jpom.service.node.ssh.SshService;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import jakarta.annotation.PreDestroy;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * SSH 隧道运行期管理器
 * <p>
 * 职责边界：只负责「建会话 + 开转发 + 关转发」，不读写数据库、不做工作空间校验（那是 {@link SshTunnelService} 的事）。
 * 一条隧道独占一个 SSH 会话，互不影响；服务端退出时统一关闭。
 *
 * @author bwcx_jzy
 * @since 2026/11/30
 */
@Slf4j
@Service
public class SshTunnelManager {

    /**
     * SSH 心跳间隔：链路静默时也能发现对端掉线
     */
    private static final int KEEP_ALIVE_INTERVAL = 30_000;
    /**
     * 心跳失败次数上限
     */
    private static final int KEEP_ALIVE_COUNT_MAX = 3;

    private final Map<String, SshTunnelRuntime> runtimeMap = new ConcurrentHashMap<>();
    private final SshService sshService;

    public SshTunnelManager(SshService sshService) {
        this.sshService = sshService;
    }

    /**
     * 启动隧道（已运行且存活时直接复用）
     *
     * @param model 隧道配置
     * @return 运行实例
     */
    public synchronized SshTunnelRuntime start(SshTunnelModel model) {
        // 启动前复校：自动拉起与历史数据不经过保存接口，必须再校验一次（回环监听/反向目标限制）
        SshTunnelChecks.assertValid(model);
        String tunnelId = model.getId();
        SshTunnelRuntime exists = this.runtime(tunnelId);
        if (exists != null) {
            return exists;
        }
        SshTunnelType type = model.typeEnum();
        Assert.notNull(type, StrUtil.format(I18nMessageUtil.get("i18n.ssh_tunnel_type_unsupported.7d85"), StrUtil.toStringOrNull(model.getType())));
        SshModel sshModel = sshService.getByKey(model.getSshId());
        Assert.notNull(sshModel, I18nMessageUtil.get("i18n.ssh_tunnel_ssh_required.e7f1"));
        // 本机监听的类型先自查端口，避免把「端口占用」包装成难读的 JSch 异常
        if (type.listenOnLocal()) {
            boolean available = SshTunnelChecks.portAvailable(model.getListenAddress(), model.getListenPort());
            Assert.state(available, StrUtil.format(I18nMessageUtil.get("i18n.ssh_tunnel_port_in_use.a2ba"), model.getListenPort()));
        }
        Session session = null;
        Socks5ProxyServer socks = null;
        try {
            session = sshService.getSessionByModel(sshModel);
            this.configureKeepAlive(session);
            switch (type) {
                case LOCAL:
                    session.setPortForwardingL(model.getListenAddress(), model.getListenPort(), model.getTargetHost(), model.getTargetPort());
                    break;
                case REMOTE:
                    session.setPortForwardingR(model.getListenPort(), model.getTargetHost(), model.getTargetPort());
                    break;
                case DYNAMIC:
                    socks = new Socks5ProxyServer(model.getListenAddress(), model.getListenPort(), session, this.connectTimeout(sshModel));
                    socks.start();
                    break;
                default:
                    throw new IllegalStateException(StrUtil.format(I18nMessageUtil.get("i18n.ssh_tunnel_type_unsupported.7d85"), type));
            }
        } catch (Exception e) {
            if (socks != null) {
                socks.close();
            }
            if (session != null) {
                try {
                    session.disconnect();
                } catch (Exception ignored) {
                }
            }
            log.warn("start ssh tunnel fail: {} {}", tunnelId, model.getName(), e);
            throw new IllegalStateException(StrUtil.format(I18nMessageUtil.get("i18n.ssh_tunnel_start_failed.ec75"), this.message(e)));
        }
        SshTunnelRuntime runtime = new SshTunnelRuntime(tunnelId, type.name(), session, socks);
        this.runtimeMap.put(tunnelId, runtime);
        log.info("ssh tunnel started: {} {} {} -> {}", tunnelId, model.getName(), type, model.listenDesc());
        return runtime;
    }

    /**
     * 停止隧道（未运行视为成功）
     *
     * @param tunnelId 隧道 id
     */
    public synchronized void stop(String tunnelId) {
        SshTunnelRuntime runtime = this.runtimeMap.remove(tunnelId);
        if (runtime == null) {
            return;
        }
        try {
            runtime.close();
        } catch (Exception e) {
            log.warn("stop ssh tunnel fail: {}", tunnelId, e);
        }
        log.info("ssh tunnel stopped: {}", tunnelId);
    }

    /**
     * 取运行实例（顺带清理已失效实例）
     *
     * @param tunnelId 隧道 id
     * @return 运行实例，未运行返回 null
     */
    public SshTunnelRuntime runtime(String tunnelId) {
        if (StrUtil.isEmpty(tunnelId)) {
            return null;
        }
        SshTunnelRuntime runtime = this.runtimeMap.get(tunnelId);
        if (runtime == null) {
            return null;
        }
        if (runtime.alive()) {
            return runtime;
        }
        this.stop(tunnelId);
        return null;
    }

    /**
     * 是否运行中
     *
     * @param tunnelId 隧道 id
     * @return true 运行中
     */
    public boolean isRunning(String tunnelId) {
        return this.runtime(tunnelId) != null;
    }

    /**
     * 服务端退出时关闭全部隧道
     */
    @PreDestroy
    public void stopAll() {
        for (String tunnelId : this.runtimeMap.keySet()) {
            this.stop(tunnelId);
        }
    }

    /**
     * SOCKS5 建立 SSH 通道的超时（毫秒），取自机器 SSH 资产的连接超时
     *
     * @param sshModel 工作空间 SSH 记录
     * @return 超时毫秒
     */
    private int connectTimeout(SshModel sshModel) {
        MachineSshModel machineSshModel = sshService.getMachineSshModel(sshModel);
        int seconds = machineSshModel.timeout();
        return (seconds <= 0 ? 10 : seconds) * 1000;
    }

    private void configureKeepAlive(Session session) {
        try {
            session.setServerAliveInterval(KEEP_ALIVE_INTERVAL);
            session.setServerAliveCountMax(KEEP_ALIVE_COUNT_MAX);
        } catch (JSchException e) {
            // 配置失败不影响转发本身，只是掉线发现变慢
            log.debug("ssh tunnel keep alive config fail: {}", e.getMessage());
        }
    }

    private String message(Exception e) {
        String message = e.getMessage();
        if (StrUtil.isNotEmpty(message)) {
            return message;
        }
        return e.getClass().getSimpleName();
    }
}
