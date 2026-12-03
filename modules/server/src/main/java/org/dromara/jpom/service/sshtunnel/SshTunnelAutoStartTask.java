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
import cn.hutool.cron.task.Task;
import cn.keepbx.jpom.event.IAsyncLoad;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.ILoadEvent;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.cron.CronUtils;
import org.dromara.jpom.model.data.SshTunnelModel;
import org.dromara.jpom.model.sshtunnel.SshTunnelStatus;
import org.dromara.jpom.service.connect.ConnectFailureGuard;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * SSH 隧道自动启动与状态对账
 * <p>
 * 启动加载时先把库里残留的 RUNNING 归一为「服务端重启，隧道已停止」（进程退出的转发不可能还活着），
 * 随后每分钟：{@code autoStart=1} 且当前没在跑的隧道按配置拉起；运行期实例消失的标记为异常。
 * 多实例部署时各实例只管理自己进程内的转发，端口冲突由绑定失败暴露，不做跨实例选主。
 *
 * @author bwcx_jzy
 * @since 2026/11/30
 */
@Slf4j
@Component
public class SshTunnelAutoStartTask implements ILoadEvent, IAsyncLoad, Task {

    private static final String CRON_ID = "ssh-tunnel-autostart";
    /**
     * 连接失败收敛守卫的 key 前缀
     */
    public static final String GUARD_KEY_PREFIX = "ssh-tunnel:";

    private final SshTunnelService sshTunnelService;
    private final SshTunnelManager sshTunnelManager;
    private final ConnectFailureGuard connectFailureGuard;

    public SshTunnelAutoStartTask(SshTunnelService sshTunnelService, SshTunnelManager sshTunnelManager, ConnectFailureGuard connectFailureGuard) {
        this.sshTunnelService = sshTunnelService;
        this.sshTunnelManager = sshTunnelManager;
        this.connectFailureGuard = connectFailureGuard;
    }

    @Override
    public void afterPropertiesSet(ApplicationContext applicationContext) {
        // 不需要额外初始化
    }

    @Override
    public void startLoad() {
        this.resetStatusOnBoot();
        CronUtils.add(CRON_ID, "0 0/1 * * * ?", () -> SshTunnelAutoStartTask.this);
    }

    /**
     * 启动加载：把上次进程残留的「运行中」改为已停止
     */
    private void resetStatusOnBoot() {
        try {
            List<SshTunnelModel> list = sshTunnelService.listAll();
            String message = I18nMessageUtil.get("i18n.ssh_tunnel_stopped_by_restart.8c7a");
            for (SshTunnelModel item : list) {
                if (item.statusEnum() != SshTunnelStatus.RUNNING) {
                    continue;
                }
                sshTunnelService.updateStatus(item.getId(), SshTunnelStatus.STOPPED, message, null, false);
            }
        } catch (Exception e) {
            log.warn("ssh tunnel reset status on boot fail: {}", e.getMessage());
        }
    }

    @Override
    public void execute() {
        try {
            List<SshTunnelModel> list = sshTunnelService.listAll();
            for (SshTunnelModel item : list) {
                this.reconcile(item);
            }
        } catch (Exception e) {
            log.warn("ssh tunnel auto start task error: {}", e.getMessage());
        }
    }

    /**
     * 单条对账：运行中→保持；配置自动启动→拉起；运行中但实例消失→标记异常
     *
     * @param item 隧道
     */
    private void reconcile(SshTunnelModel item) {
        boolean running = sshTunnelManager.isRunning(item.getId());
        if (running) {
            return;
        }
        if (item.statusEnum() == SshTunnelStatus.RUNNING) {
            // 转发曾经在跑、现在实例不见了（SSH 断开或进程异常）
            sshTunnelService.updateStatus(item.getId(), SshTunnelStatus.ERROR,
                I18nMessageUtil.get("i18n.ssh_tunnel_connection_lost.70ed"), null, false);
        }
        if (!item.autoStartEnabled()) {
            return;
        }
        // 凭据失效时收敛重试：退避期间跳过，达到停止阈值后等待人工启动（启动会清空计数）
        String guardKey = GUARD_KEY_PREFIX + item.getId();
        if (!connectFailureGuard.allowAttempt(guardKey)) {
            ConnectFailureGuard.FailureState state = connectFailureGuard.state(guardKey);
            if (state != null && !(state.isStopped() && item.statusEnum() == SshTunnelStatus.ERROR)) {
                sshTunnelService.updateStatus(item.getId(), SshTunnelStatus.ERROR,
                    this.guardMessage(item.getName(), state), null, false);
            }
            return;
        }
        try {
            log.info("auto start ssh tunnel: {} {}", item.getId(), item.getName());
            sshTunnelManager.start(item);
            connectFailureGuard.recordSuccess(guardKey);
            sshTunnelService.updateStatus(item.getId(), SshTunnelStatus.RUNNING, "", null, true);
        } catch (Exception e) {
            log.warn("auto start ssh tunnel fail: {} {}", item.getId(), item.getName(), e);
            if (!ConnectFailureGuard.isCredentialFailure(e)) {
                // 只有凭据失效才计入退避：目标机重启、网络抖动、转发端口被占用属于环境问题，
                // 计入会在几分钟内把自动拉起永久停掉（与监控同一口径）
                sshTunnelService.updateStatus(item.getId(), SshTunnelStatus.ERROR, e.getMessage(), null, false);
                return;
            }
            ConnectFailureGuard.FailureState state = connectFailureGuard.recordFailure(guardKey);
            String message = e.getMessage();
            if (state != null && state.paused()) {
                message = this.guardMessage(item.getName(), state);
            }
            sshTunnelService.updateStatus(item.getId(), SshTunnelStatus.ERROR,
                message, null, false);
        }
    }

    /**
     * 失败收敛提示文案
     *
     * @param name  隧道名称
     * @param state 守卫状态
     * @return 提示
     */
    private String guardMessage(String name, ConnectFailureGuard.FailureState state) {
        if (state.isStopped()) {
            return StrUtil.format(I18nMessageUtil.get("i18n.auto_start_retry_stopped.0e66"), name, state.getFailCount());
        }
        return StrUtil.format(I18nMessageUtil.get("i18n.auto_start_retry_paused.15d4"), name, state.getFailCount(), state.remainingSeconds());
    }

    @Override
    public int getOrder() {
        return HIGHEST_PRECEDENCE + 3;
    }
}
