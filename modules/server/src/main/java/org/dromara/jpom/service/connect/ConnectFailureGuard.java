/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.connect;

import cn.hutool.core.util.ObjectUtil;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.configuration.AssetsConfig;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 连接失败收敛守卫
 * <p>
 * 定时任务（SSH 资产监控、SSH 隧道自动拉起、SSH 项目自动启动）在凭据失效后会按 cron 反复建立连接，
 * 对目标机器形成持续的登录失败。本守卫按连接目标累计连续失败次数：
 * <ul>
 *     <li>未达到暂停阈值：不干预，按原 cron 重试；</li>
 *     <li>达到暂停阈值：按指数退避推迟下一次尝试（{@code pauseBaseSeconds} 起，{@code pauseMaxSeconds} 封顶）；</li>
 *     <li>达到停止阈值：不再自动尝试，等待人工「立即重试」或修改配置后重置。</li>
 * </ul>
 * 状态只保存在进程内：服务重启后重新计数，代价是重启后最多再试 stopAfter 次，换取零 DDL 与零迁移风险。
 *
 * @author bwcx_jzy
 * @since 2026/12/03
 */
@Slf4j
@Component
public class ConnectFailureGuard {

    /**
     * 连接目标失败状态，key 形如 {@code ssh-asset:<id>}
     */
    private final Map<String, FailureState> stateMap = new ConcurrentHashMap<>();

    private final AssetsConfig assetsConfig;

    public ConnectFailureGuard(AssetsConfig assetsConfig) {
        this.assetsConfig = assetsConfig;
    }

    /**
     * 失败状态快照
     */
    @Getter
    public static class FailureState {
        /**
         * 连续失败次数
         */
        private final int failCount;
        /**
         * 下一次允许尝试的时间戳，停止后为 {@link Long#MAX_VALUE}
         */
        private final long nextAttemptAt;
        /**
         * 是否已停止自动尝试
         */
        private final boolean stopped;
        /**
         * 是否强制跳过下一次调度
         * <p>
         * 退避时间与监控周期可能同量级（默认都是 60s），只靠时间戳会因毫秒级抖动在下一轮被放行；
         * 该标记保证「刚达到暂停阈值后的下一轮一定不建连」，与 cron 周期无关。
         */
        private final boolean skipNextRound;

        FailureState(int failCount, long nextAttemptAt, boolean stopped, boolean skipNextRound) {
            this.failCount = failCount;
            this.nextAttemptAt = nextAttemptAt;
            this.stopped = stopped;
            this.skipNextRound = skipNextRound;
        }

        FailureState withSkipNextRound(boolean skip) {
            return new FailureState(this.failCount, this.nextAttemptAt, this.stopped, skip);
        }

        /**
         * 是否处于暂停/停止状态（本轮不应再建立连接）
         *
         * @return true 表示需要等待
         */
        public boolean paused() {
            if (this.stopped) {
                return true;
            }
            return System.currentTimeMillis() < this.nextAttemptAt;
        }

        /**
         * 距离下次允许尝试的剩余秒数（至少 0）
         *
         * @return 秒
         */
        public long remainingSeconds() {
            if (this.stopped || this.nextAttemptAt == Long.MAX_VALUE) {
                return 0;
            }
            long millis = this.nextAttemptAt - System.currentTimeMillis();
            return millis <= 0 ? 0 : (millis + 999) / 1000;
        }
    }

    /**
     * 本轮是否允许建立连接
     *
     * @param key 连接目标标识
     * @return true 允许
     */
    public boolean allowAttempt(String key) {
        if (!this.enabled()) {
            return true;
        }
        boolean[] forceSkip = new boolean[1];
        FailureState state = this.stateMap.computeIfPresent(key, (k, old) -> {
            if (old.isStopped() || !old.isSkipNextRound()) {
                return old;
            }
            // 刚达到暂停阈值：本轮强制跳过，并清掉标记（下一轮起按退避时间判断）
            forceSkip[0] = true;
            return old.withSkipNextRound(false);
        });
        if (state == null || forceSkip[0]) {
            return state == null;
        }
        return !state.paused();
    }

    /**
     * 记录一次连接失败，并按阈值计算下一次允许尝试的时间
     *
     * @param key 连接目标标识
     * @return 失败后的状态，守卫关闭时为 null
     */
    public FailureState recordFailure(String key) {
        if (!this.enabled()) {
            return null;
        }
        long now = System.currentTimeMillis();
        int pauseAfter = this.pauseAfter();
        int stopAfter = Math.max(this.stopAfter(), pauseAfter);
        long pauseBaseMillis = this.pauseBaseMillis();
        long pauseMaxMillis = Math.max(this.pauseMaxMillis(), pauseBaseMillis);
        FailureState state = this.stateMap.compute(key, (k, old) -> {
            int failCount = (old == null ? 0 : old.getFailCount()) + 1;
            if (failCount >= stopAfter) {
                return new FailureState(failCount, Long.MAX_VALUE, true, false);
            }
            if (failCount >= pauseAfter) {
                int exponent = Math.min(failCount - pauseAfter, 20);
                long delayMillis = Math.min(pauseBaseMillis << exponent, pauseMaxMillis);
                return new FailureState(failCount, now + delayMillis, false, true);
            }
            return new FailureState(failCount, 0L, false, false);
        });
        if (state.getFailCount() >= pauseAfter) {
            log.warn("connect failure guard: {} fail {} times, stopped={} next in {}s",
                key, state.getFailCount(), state.isStopped(), state.remainingSeconds());
        }
        return state;
    }

    /**
     * 记录一次连接成功，清空失败计数
     *
     * @param key 连接目标标识
     */
    public void recordSuccess(String key) {
        FailureState state = this.stateMap.remove(key);
        if (state != null && state.getFailCount() > 0) {
            log.info("connect failure guard: {} recovered after {} failures", key, state.getFailCount());
        }
    }

    /**
     * 清空失败计数：人工修改配置、手动启动或点「立即重试」后调用
     *
     * @param key 连接目标标识
     */
    public void reset(String key) {
        FailureState state = this.stateMap.remove(key);
        if (state != null) {
            log.info("connect failure guard: {} reset (was {} failures, stopped={})", key, state.getFailCount(), state.isStopped());
        }
    }

    /**
     * 查询失败状态
     *
     * @param key 连接目标标识
     * @return 状态，未失败过时为 null
     */
    public FailureState state(String key) {
        return this.stateMap.get(key);
    }

    /**
     * 守卫开关，关闭后完全回到「每次 cron 都重试」的旧行为
     *
     * @return true 启用
     */
    public boolean enabled() {
        Boolean value = this.assetsConfig.getSsh().getMonitorFailGuardEnabled();
        return ObjectUtil.defaultIfNull(value, true);
    }

    private int pauseAfter() {
        Integer value = this.assetsConfig.getSsh().getMonitorFailPauseAfter();
        int pauseAfter = ObjectUtil.defaultIfNull(value, 3);
        return Math.max(pauseAfter, 1);
    }

    private int stopAfter() {
        Integer value = this.assetsConfig.getSsh().getMonitorFailStopAfter();
        int stopAfter = ObjectUtil.defaultIfNull(value, 5);
        return Math.max(stopAfter, 1);
    }

    private long pauseBaseMillis() {
        Integer value = this.assetsConfig.getSsh().getMonitorPauseBaseSeconds();
        int seconds = ObjectUtil.defaultIfNull(value, 60);
        return Math.max(seconds, 1) * 1000L;
    }

    private long pauseMaxMillis() {
        Integer value = this.assetsConfig.getSsh().getMonitorPauseMaxSeconds();
        int seconds = ObjectUtil.defaultIfNull(value, 1800);
        return Math.max(seconds, 1) * 1000L;
    }
}
