/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.sshproject;

import cn.hutool.cron.task.Task;
import cn.keepbx.jpom.event.IAsyncLoad;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.ILoadEvent;
import org.dromara.jpom.func.system.service.ClusterInfoService;
import org.dromara.jpom.model.data.SshProjectModel;
import org.dromara.jpom.service.connect.ConnectFailureGuard;
import org.dromara.jpom.socket.ConsoleCommandOp;
import org.dromara.jpom.cron.CronUtils;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * SSH 项目自动启动
 * <p>
 * 每分钟扫描 {@code autoStart=1} 的项目，未在运行则按 {@code start} 钩子拉起。
 * 多实例部署时可能重复触发，内置模板的 start 脚本都做了「已在运行直接退出 0」的幂等保护；
 * 严格租约留到 M3（集群链路组 + 分布式锁）。
 *
 * @author bwcx_jzy
 * @since 2026/11/20
 */
@Slf4j
@Component
public class SshProjectAutoStartTask implements ILoadEvent, IAsyncLoad, Task {

    private static final String CRON_ID = "ssh-project-autostart";
    /**
     * 连接失败收敛守卫的 key 前缀
     */
    public static final String GUARD_KEY_PREFIX = "ssh-project:";

    private final SshProjectService sshProjectService;
    private final SshProjectExecutor sshProjectExecutor;
    private final ClusterInfoService clusterInfoService;
    private final ConnectFailureGuard connectFailureGuard;

    public SshProjectAutoStartTask(SshProjectService sshProjectService,
                                   SshProjectExecutor sshProjectExecutor,
                                   ClusterInfoService clusterInfoService,
                                   ConnectFailureGuard connectFailureGuard) {
        this.sshProjectService = sshProjectService;
        this.sshProjectExecutor = sshProjectExecutor;
        this.clusterInfoService = clusterInfoService;
        this.connectFailureGuard = connectFailureGuard;
    }

    @Override
    public void afterPropertiesSet(ApplicationContext applicationContext) {
        // 不需要额外初始化
    }

    @Override
    public void startLoad() {
        CronUtils.add(CRON_ID, "0 0/1 * * * ?", () -> SshProjectAutoStartTask.this);
    }

    @Override
    public void execute() {
        if (clusterInfoService.isMultiServer()) {
            // 多实例：交给集群链路组判断（未绑定分组时退化为全量，靠脚本幂等兜底）
            List<String> linkGroups = clusterInfoService.currentLinkGroups();
            if (linkGroups == null) {
                return;
            }
        }
        List<SshProjectModel> list = sshProjectService.listAutoStart();
        for (SshProjectModel project : list) {
            // 凭据失效时收敛重试：退避期间跳过本轮，达到停止阈值后等待人工启动（启动会清空计数）
            String guardKey = GUARD_KEY_PREFIX + project.getId();
            if (!connectFailureGuard.allowAttempt(guardKey)) {
                ConnectFailureGuard.FailureState state = connectFailureGuard.state(guardKey);
                if (state != null) {
                    log.info("auto start ssh project skipped: {} {}, fail {} times, stopped={}",
                        project.getId(), project.getName(), state.getFailCount(), state.isStopped());
                }
                continue;
            }
            try {
                if (sshProjectExecutor.status(project).isRunning()) {
                    connectFailureGuard.recordSuccess(guardKey);
                    continue;
                }
                log.info("auto start ssh project: {}", project.getName());
                sshProjectService.execute(project, ConsoleCommandOp.start.name(), null);
                connectFailureGuard.recordSuccess(guardKey);
            } catch (Exception e) {
                if (!ConnectFailureGuard.isCredentialFailure(e)) {
                    // 只有凭据失效才计入退避（与 SSH 资产监控、隧道自动拉起同一口径），
                    // 主机不可达/执行超时等环境问题只记录，不累计
                    log.warn("auto start ssh project fail (not credential): {} {}", project.getId(), project.getName(), e);
                    continue;
                }
                ConnectFailureGuard.FailureState state = connectFailureGuard.recordFailure(guardKey);
                log.warn("auto start ssh project fail: {} {}, fail {} times, stopped={}",
                    project.getId(), project.getName(), state == null ? 0 : state.getFailCount(), state != null && state.isStopped(), e);
            }
        }
    }

    @Override
    public int getOrder() {
        return HIGHEST_PRECEDENCE + 3;
    }
}
