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

import com.jcraft.jsch.JSchException;
import org.dromara.jpom.configuration.AssetsConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 连接失败收敛：凭据失效后不再按 cron 无限重连。
 * <p>
 * 行为基线：连续失败 3 次开始退避（60s 起指数增长），5 次后停止自动重试；
 * 成功、人工重置、关闭开关都会让重试恢复原频率。
 *
 * @author jpom
 */
public class ConnectFailureGuardTest {

    private static final String KEY = "ssh-asset:test";

    private ConnectFailureGuard newGuard(AssetsConfig.SshConfig sshConfig) {
        AssetsConfig assetsConfig = new AssetsConfig();
        assetsConfig.setSsh(sshConfig);
        return new ConnectFailureGuard(assetsConfig);
    }

    private ConnectFailureGuard newGuard() {
        return this.newGuard(new AssetsConfig.SshConfig());
    }

    /**
     * 未达到暂停阈值前不干预：仍然按 cron 每分钟重试
     */
    @Test
    public void testRetryBeforePauseThreshold() {
        ConnectFailureGuard guard = this.newGuard();
        guard.recordFailure(KEY);
        assertTrue(guard.allowAttempt(KEY));
        ConnectFailureGuard.FailureState state = guard.recordFailure(KEY);
        assertNotNull(state);
        assertEquals(2, state.getFailCount());
        assertFalse(state.paused());
        assertTrue(guard.allowAttempt(KEY));
    }

    /**
     * 达到暂停阈值：退避生效，本轮不再建立连接，且间隔按次递增
     */
    @Test
    public void testPauseAndBackoff() {
        ConnectFailureGuard guard = this.newGuard();
        guard.recordFailure(KEY);
        guard.recordFailure(KEY);
        ConnectFailureGuard.FailureState state = guard.recordFailure(KEY);
        assertEquals(3, state.getFailCount());
        assertTrue(state.paused());
        assertFalse(state.isStopped());
        assertFalse(guard.allowAttempt(KEY));
        long firstRemaining = state.remainingSeconds();
        assertTrue(firstRemaining > 0 && firstRemaining <= 60, "首次退避应为 60s 内，实际 " + firstRemaining);

        // 第 4 次：退避翻倍
        ConnectFailureGuard.FailureState fourth = guard.recordFailure(KEY);
        assertEquals(4, fourth.getFailCount());
        long secondRemaining = fourth.remainingSeconds();
        assertTrue(secondRemaining > firstRemaining, "退避应随失败次数增长");
        assertTrue(secondRemaining <= 120, "第二次退避应在 120s 内，实际 " + secondRemaining);
    }

    /**
     * 刚达到暂停阈值后，下一轮调度必须被强制跳过
     * <p>
     * 反例（验收发现）：退避基数 60s 与监控周期 60s 同量级时，只按时间戳判断会因毫秒抖动在下一轮放行。
     */
    @Test
    public void testSkipNextRoundRightAfterPause() {
        ConnectFailureGuard guard = this.newGuard();
        guard.recordFailure(KEY);
        guard.recordFailure(KEY);
        ConnectFailureGuard.FailureState third = guard.recordFailure(KEY);
        assertTrue(third.paused());
        // 第一次询问：强制跳过本轮
        assertFalse(guard.allowAttempt(KEY));
        // 紧接着再问（退避时间还没到）：仍不放行
        assertFalse(guard.allowAttempt(KEY));
        // 计数继续累加，第 5 次停止
        guard.recordFailure(KEY);
        ConnectFailureGuard.FailureState fifth = guard.recordFailure(KEY);
        assertTrue(fifth.isStopped());
        assertFalse(guard.allowAttempt(KEY));
    }

    /**
     * 强制跳过必须独立于退避窗口
     * <p>
     * 反证：把退避基数调到 1s 并等窗口过期，若守卫只按时间判断会放行；只有「下一轮强制跳过」能挡住。
     */
    @Test
    public void testForceSkipIndependentOfBackoffWindow() throws InterruptedException {
        AssetsConfig.SshConfig sshConfig = new AssetsConfig.SshConfig();
        sshConfig.setMonitorPauseBaseSeconds(1);
        ConnectFailureGuard guard = this.newGuard(sshConfig);
        guard.recordFailure(KEY);
        guard.recordFailure(KEY);
        guard.recordFailure(KEY);
        // 退避窗口 1s 已过，仍应被强制跳过
        Thread.sleep(1100);
        assertFalse(guard.allowAttempt(KEY), "退避窗口过期后，下一轮仍必须被强制跳过");
        // 标记已消费：再问一次恢复按退避判断（已过期 → 放行）
        assertTrue(guard.allowAttempt(KEY), "强制跳过只应消耗一轮");
    }

    /**
     * 达到停止阈值：不再自动尝试，直到人工重置
     */
    @Test
    public void testStopAfterThreshold() {
        ConnectFailureGuard guard = this.newGuard();
        for (int i = 0; i < 4; i++) {
            guard.recordFailure(KEY);
        }
        ConnectFailureGuard.FailureState state = guard.recordFailure(KEY);
        assertEquals(5, state.getFailCount());
        assertTrue(state.isStopped());
        assertFalse(guard.allowAttempt(KEY));
        assertEquals(0, state.remainingSeconds(), "停止后不再给出等待秒数");

        guard.reset(KEY);
        assertNull(guard.state(KEY));
        assertTrue(guard.allowAttempt(KEY));
    }

    /**
     * 任意一次成功都会清零，避免偶发失败把资产永久钉在暂停状态
     */
    @Test
    public void testSuccessClearsCount() {
        ConnectFailureGuard guard = this.newGuard();
        for (int i = 0; i < 5; i++) {
            guard.recordFailure(KEY);
        }
        assertFalse(guard.allowAttempt(KEY));
        guard.recordSuccess(KEY);
        assertNull(guard.state(KEY));
        assertTrue(guard.allowAttempt(KEY));
    }

    /**
     * 关闭开关时完全回到旧行为：失败多少次都照旧重试
     */
    @Test
    public void testGuardDisabled() {
        AssetsConfig.SshConfig sshConfig = new AssetsConfig.SshConfig();
        sshConfig.setMonitorFailGuardEnabled(false);
        ConnectFailureGuard guard = this.newGuard(sshConfig);
        for (int i = 0; i < 10; i++) {
            assertNull(guard.recordFailure(KEY), "开关关闭时不记录失败");
            assertTrue(guard.allowAttempt(KEY), "开关关闭时必须保持旧的重试行为");
        }
        assertNull(guard.state(KEY));
    }

    /**
     * 网络类失败（主机不可达 / 连接超时 / 命令执行超时）不属于凭据失效：连续 10 次仍必须允许下一轮重试
     * <p>
     * 反证：把「任何异常都计数」的旧实现放回来（判定恒为 true），第 5 次后 {@code allowAttempt} 会变 false，
     * 本用例立刻失败。
     */
    @Test
    public void testNetworkFailureNeverCounts() {
        ConnectFailureGuard guard = this.newGuard();
        Throwable[] networkFailures = {
            new JSchException("java.net.ConnectException: Connection refused"),
            new JSchException("timeout: socket is not established"),
            new JSchException("Session.connect: SocketTimeoutException: connect timed out"),
            new JSchException("session is down"),
        };
        for (int i = 0; i < 10; i++) {
            Throwable failure = networkFailures[i % networkFailures.length];
            assertFalse(ConnectFailureGuard.isCredentialFailure(failure), "不应判定为凭据失败：" + failure.getMessage());
            // 与调用方同一规则：只有认证失败才记录，网络类失败只更新状态
            if (ConnectFailureGuard.isCredentialFailure(failure)) {
                guard.recordFailure(KEY, failure.getMessage());
            }
            assertTrue(guard.allowAttempt(KEY), "网络类失败第 " + (i + 1) + " 次后仍应允许重试");
        }
        assertNull(guard.state(KEY), "网络类失败不应产生退避状态");
    }

    /**
     * 认证类失败按原规则收敛：3 次退避、5 次停止，并把最后错误摘要带进状态（界面提示要用）
     */
    @Test
    public void testCredentialFailureStillBacksOff() {
        ConnectFailureGuard guard = this.newGuard();
        assertTrue(ConnectFailureGuard.isCredentialFailure(new JSchException("Auth fail")));
        assertTrue(ConnectFailureGuard.isCredentialFailure(new JSchException("Auth cancel")));
        assertTrue(ConnectFailureGuard.isCredentialFailure(new JSchException("USERAUTH fail")));
        assertTrue(ConnectFailureGuard.isCredentialFailure(new JSchException("invalid privatekey: xxx")));
        assertFalse(ConnectFailureGuard.isCredentialFailure(null));
        // 包装异常也要能识别（JschUtils 会把原始异常包一层）
        assertTrue(ConnectFailureGuard.isCredentialFailure(new IllegalStateException("exec failed", new JSchException("Auth fail"))));

        ConnectFailureGuard.FailureState pausedState = null;
        for (int i = 1; i <= 3; i++) {
            pausedState = guard.recordFailure(KEY, "Auth fail");
        }
        assertNotNull(pausedState);
        assertEquals(3, pausedState.getFailCount());
        assertTrue(pausedState.paused());
        assertEquals("Auth fail", pausedState.getLastError(), "暂停提示必须能带出最后错误摘要");
        assertFalse(guard.allowAttempt(KEY));

        guard.reset(KEY);
        ConnectFailureGuard.FailureState stopped = null;
        for (int i = 0; i < 5; i++) {
            stopped = guard.recordFailure(KEY, "Auth fail");
        }
        assertNotNull(stopped);
        assertTrue(stopped.isStopped());
        assertFalse(guard.allowAttempt(KEY));
        assertTrue(stopped.getLastError().contains("Auth fail"), stopped.getLastError());
    }

    /**
     * 错误摘要必须截断：状态消息要落库并展示在列表 tooltip 上，不能把整段堆栈塞进去
     */
    @Test
    public void testLastErrorTruncated() {
        ConnectFailureGuard guard = this.newGuard();
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < 500; i++) {
            builder.append('x');
        }
        ConnectFailureGuard.FailureState state = guard.recordFailure(KEY, builder.toString());
        assertNotNull(state);
        assertTrue(state.getLastError().length() <= 200, "错误摘要应截断到 200 字符以内，实际 " + state.getLastError().length());
    }

    /**
     * 阈值可配置：改小阈值后按自定义节奏收敛
     */
    @Test
    public void testCustomThresholds() {
        AssetsConfig.SshConfig sshConfig = new AssetsConfig.SshConfig();
        sshConfig.setMonitorFailPauseAfter(1);
        sshConfig.setMonitorFailStopAfter(2);
        sshConfig.setMonitorPauseBaseSeconds(5);
        ConnectFailureGuard guard = this.newGuard(sshConfig);
        ConnectFailureGuard.FailureState first = guard.recordFailure(KEY);
        assertTrue(first.paused());
        assertFalse(guard.allowAttempt(KEY));
        ConnectFailureGuard.FailureState second = guard.recordFailure(KEY);
        assertTrue(second.isStopped());
    }
}
