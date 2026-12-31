/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.monitor;

import org.dromara.jpom.model.data.MonitorModel;
import org.dromara.jpom.model.log.MonitorNotifyLog;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 告警状态机单测：告警、恢复、沉默时间
 *
 * @author jpom
 * @since 2026/12/31
 */
public class MonitorAlarmEvaluatorTest {

    private final MonitorAlarmEvaluator evaluator = new MonitorAlarmEvaluator();

    private MonitorModel model(Integer silenceTime, String silenceUnit) {
        MonitorModel model = new MonitorModel();
        model.setName("test-monitor");
        model.setSilenceTime(silenceTime);
        model.setSilenceUnit(silenceUnit);
        return model;
    }

    private MonitorCheckResult result(boolean ok, String title, String recoveryTitle, String content) {
        MonitorCheckResult result = new MonitorCheckResult();
        result.setTargetKey("target-key");
        result.setTargetName("target-name");
        result.setOk(ok);
        result.setTitle(title);
        result.setRecoveryTitle(recoveryTitle);
        result.setContent(content);
        return result;
    }

    private MonitorNotifyLog pre(boolean status, Long createTime, Boolean notifyStatus) {
        MonitorNotifyLog pre = new MonitorNotifyLog();
        pre.setStatus(status);
        pre.setCreateTime(createTime);
        pre.setNotifyStatus(notifyStatus);
        return pre;
    }

    @Test
    public void testNormalWhenPreviousNormalIsSilent() {
        MonitorAlarmEvaluator.Decision decision = evaluator.evaluate(model(10, "MINUTES"), result(true, null, "恢复标题", "正常"), pre(true, System.currentTimeMillis(), true));
        assertFalse(decision.isNotify());
    }

    @Test
    public void testForceNotifyWhenPreviousNormal() {
        MonitorCheckResult result = result(true, null, "自动重启成功", "重启内容");
        result.setForceNotify(true);
        MonitorAlarmEvaluator.Decision decision = evaluator.evaluate(model(10, "MINUTES"), result, pre(true, System.currentTimeMillis(), true));
        assertTrue(decision.isNotify());
        assertEquals("自动重启成功", decision.getTitle());
        assertEquals("重启内容", decision.getContent());
    }

    @Test
    public void testNoPreviousLogNormalIsSilent() {
        MonitorAlarmEvaluator.Decision decision = evaluator.evaluate(model(10, "MINUTES"), result(true, null, "恢复标题", "正常"), null);
        assertFalse(decision.isNotify());
    }

    @Test
    public void testRecoveryNotifiesOnceWithRecoveryTitle() {
        MonitorCheckResult result = result(true, null, "恢复标题", "恢复内容");
        MonitorAlarmEvaluator.Decision decision = evaluator.evaluate(model(10, "MINUTES"), result, pre(false, System.currentTimeMillis(), true));
        assertTrue(decision.isNotify());
        assertEquals("恢复标题", decision.getTitle());
        assertEquals("恢复内容", decision.getContent());
    }

    @Test
    public void testRecoveryUsesDefaultTitleWhenMissing() {
        MonitorCheckResult result = result(true, null, null, "恢复内容");
        MonitorAlarmEvaluator.Decision decision = evaluator.evaluate(model(10, "MINUTES"), result, pre(false, System.currentTimeMillis(), true));
        assertTrue(decision.isNotify());
        assertNotNull(decision.getTitle());
        assertFalse(decision.getTitle().trim().isEmpty());
    }

    @Test
    public void testFirstFailureNotifies() {
        MonitorCheckResult result = result(false, "告警标题", null, "告警内容");
        MonitorAlarmEvaluator.Decision decision = evaluator.evaluate(model(null, null), result, null);
        assertTrue(decision.isNotify());
        assertEquals("告警标题", decision.getTitle());
        assertEquals("告警内容", decision.getContent());
    }

    @Test
    public void testFailureAfterNormalNotifies() {
        MonitorCheckResult result = result(false, "告警标题", null, "告警内容");
        MonitorAlarmEvaluator.Decision decision = evaluator.evaluate(model(null, null), result, pre(true, System.currentTimeMillis(), true));
        assertTrue(decision.isNotify());
    }

    @Test
    public void testContinuousFailureSilentWhenSilenceTimeNull() {
        MonitorCheckResult result = result(false, "告警标题", null, "告警内容");
        MonitorAlarmEvaluator.Decision decision = evaluator.evaluate(model(null, null), result, pre(false, System.currentTimeMillis(), true));
        assertFalse(decision.isNotify());
    }

    @Test
    public void testContinuousFailureSuppressedWithinSilenceWhenNotified() {
        long now = System.currentTimeMillis();
        MonitorCheckResult result = result(false, "告警标题", null, "告警内容");
        MonitorAlarmEvaluator.Decision decision = evaluator.evaluate(model(10, "MINUTES"), result, pre(false, now - TimeUnit.MINUTES.toMillis(5), true));
        assertFalse(decision.isNotify());
    }

    @Test
    public void testContinuousFailureNotifiesWhenPreviousNotifyFailed() {
        long now = System.currentTimeMillis();
        MonitorCheckResult result = result(false, "告警标题", null, "告警内容");
        MonitorAlarmEvaluator.Decision decision = evaluator.evaluate(model(10, "MINUTES"), result, pre(false, now - TimeUnit.MINUTES.toMillis(5), false));
        assertTrue(decision.isNotify());
    }

    @Test
    public void testContinuousFailureNotifiesAfterSilenceExpired() {
        long now = System.currentTimeMillis();
        MonitorCheckResult result = result(false, "告警标题", null, "告警内容");
        MonitorAlarmEvaluator.Decision decision = evaluator.evaluate(model(10, "MINUTES"), result, pre(false, now - TimeUnit.MINUTES.toMillis(11), true));
        assertTrue(decision.isNotify());
    }

    @Test
    public void testSilenceUnitHours() {
        long now = System.currentTimeMillis();
        MonitorCheckResult result = result(false, "告警标题", null, "告警内容");
        assertFalse(evaluator.evaluate(model(1, "HOURS"), result, pre(false, now - TimeUnit.MINUTES.toMillis(30), true)).isNotify());
        assertTrue(evaluator.evaluate(model(1, "HOURS"), result, pre(false, now - TimeUnit.HOURS.toMillis(2), true)).isNotify());
    }

    @Test
    public void testInvalidSilenceUnitDefaultsToMinutes() {
        long now = System.currentTimeMillis();
        MonitorCheckResult result = result(false, "告警标题", null, "告警内容");
        assertFalse(evaluator.evaluate(model(10, null), result, pre(false, now - TimeUnit.MINUTES.toMillis(5), true)).isNotify());
    }
}
