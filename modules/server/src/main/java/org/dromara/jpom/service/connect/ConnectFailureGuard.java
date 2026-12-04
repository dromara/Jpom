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
import cn.hutool.core.util.StrUtil;
import com.jcraft.jsch.JSchException;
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
 * <p>
 * 只有「凭据失效」类失败（密码/密钥被拒、认证被取消）才计数，见 {@link #isCredentialFailure(Throwable)}：
 * 主机不可达、连接/命令执行超时、脚本输出解析异常等属于运行环境问题，计数会让一次目标机重启
 * 在几分钟内演成「永久停止自动监控」，因此这些失败只更新状态与提示，不进入退避。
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
     * 状态消息里保留的错误摘要上限（字符）
     * <p>
     * 摘要在列表 tooltip 上展示，整段堆栈既读不下去也会把状态消息撑爆，因此只留开头部分。
     */
    private static final int MAX_ERROR_SUMMARY_LENGTH = 200;
    /**
     * 认证失败的判定关键字（JSch 原始英文消息，大小写不敏感）
     */
    private static final String[] CREDENTIAL_FAILURE_TOKENS = {
        "auth fail", "auth cancel", "userauth", "invalid privatekey", "invalid key", "auth failure"
    };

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
        /**
         * 最后一次认证失败的错误摘要（已截断，可能为 null）
         * <p>
         * 暂停/停止后资产不再建立连接，界面上的提示只能来自这里，否则用户只看到「失败 3 次」而看不到原因。
         */
        private final String lastError;

        FailureState(int failCount, long nextAttemptAt, boolean stopped, boolean skipNextRound, String lastError) {
            this.failCount = failCount;
            this.nextAttemptAt = nextAttemptAt;
            this.stopped = stopped;
            this.skipNextRound = skipNextRound;
            this.lastError = lastError;
        }

        FailureState withSkipNextRound(boolean skip) {
            return new FailureState(this.failCount, this.nextAttemptAt, this.stopped, skip, this.lastError);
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
        return this.recordFailure(key, null);
    }

    /**
     * 记录一次连接失败，并按阈值计算下一次允许尝试的时间
     *
     * <p>调用方必须先确认这是凭据类失败（{@link #isCredentialFailure(Throwable)}），
     * 网络不可达、超时等环境问题不计入本守卫。</p>
     *
     * @param key       连接目标标识
     * @param lastError 最后一次失败的错误摘要（用于暂停/停止后的界面提示，可空）
     * @return 失败后的状态，守卫关闭时为 null
     */
    public FailureState recordFailure(String key, String lastError) {
        if (!this.enabled()) {
            return null;
        }
        String trimmedError = StrUtil.trimToEmpty(lastError);
        String errorSummary = trimmedError.length() > MAX_ERROR_SUMMARY_LENGTH
            ? StrUtil.subPre(trimmedError, MAX_ERROR_SUMMARY_LENGTH - 3) + "..."
            : trimmedError;
        long now = System.currentTimeMillis();
        int pauseAfter = this.pauseAfter();
        int stopAfter = Math.max(this.stopAfter(), pauseAfter);
        long pauseBaseMillis = this.pauseBaseMillis();
        long pauseMaxMillis = Math.max(this.pauseMaxMillis(), pauseBaseMillis);
        FailureState state = this.stateMap.compute(key, (k, old) -> {
            int failCount = (old == null ? 0 : old.getFailCount()) + 1;
            String mergedError = StrUtil.isBlank(errorSummary) && old != null ? old.getLastError() : errorSummary;
            if (failCount >= stopAfter) {
                return new FailureState(failCount, Long.MAX_VALUE, true, false, mergedError);
            }
            if (failCount >= pauseAfter) {
                int exponent = Math.min(failCount - pauseAfter, 20);
                long delayMillis = Math.min(pauseBaseMillis << exponent, pauseMaxMillis);
                return new FailureState(failCount, now + delayMillis, false, true, mergedError);
            }
            return new FailureState(failCount, 0L, false, false, mergedError);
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
     * 是否为「凭据失效」类失败
     *
     * <p>只有服务端明确拒绝认证（密码错误、密钥不被接受、认证被取消）才代表凭据需要人工修正；
     * 主机不可达、连接超时、命令执行超时、脚本输出异常等都必须继续按原频率重试，不能把
     * 目标机重启或网络抖动放大成「停止自动监控」。</p>
     *
     * <p>判定集中在守卫里做，避免每个调用点各写一份字符串匹配；消息关键字来自 JSch 的原始英文错误，
     * 大小写不敏感（不同版本有 {@code Auth fail}/{@code Auth cancel}/{@code USERAUTH fail} 等写法）。
     * JSch 的 {@code JSchAuthCancelException} 是包级可见类、无法从业务包引用，按会话最终抛出的
     * 消息判定即可覆盖同一种情况。</p>
     *
     * @param throwable 连接/执行抛出的异常
     * @return true 表示认证失败，应计入退避
     */
    public static boolean isCredentialFailure(Throwable throwable) {
        Throwable current = throwable;
        int depth = 0;
        while (current != null && depth++ < 10) {
            if (current instanceof JSchException) {
                String message = current.getMessage();
                if (StrUtil.isNotBlank(message)) {
                    for (String token : CREDENTIAL_FAILURE_TOKENS) {
                        if (StrUtil.containsIgnoreCase(message, token)) {
                            return true;
                        }
                    }
                }
            }
            Throwable cause = current.getCause();
            current = cause == current ? null : cause;
        }
        return false;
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
