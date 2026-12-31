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

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.cron.task.Task;
import cn.hutool.db.sql.Direction;
import cn.hutool.db.sql.Order;
import cn.hutool.extra.spring.SpringUtil;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.model.data.MonitorModel;
import org.dromara.jpom.model.log.MonitorCheckLogModel;
import org.dromara.jpom.model.log.MonitorNotifyLog;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.dblog.DbMonitorCheckLogService;
import org.dromara.jpom.service.dblog.DbMonitorNotifyLogService;
import org.dromara.jpom.service.monitor.MonitorService;

import java.util.Collections;
import java.util.List;

/**
 * 监控执行器：查询模型、执行检查器、处理告警与检测记录
 *
 * @author bwcx_jzy
 * @since 2021/12/14
 */
@Slf4j
public class MonitorItem implements Task {

    private final DbMonitorNotifyLogService dbMonitorNotifyLogService;
    private final DbMonitorCheckLogService dbMonitorCheckLogService;
    private final MonitorService monitorService;
    private final MonitorCheckerRegistry checkerRegistry;
    private final MonitorAlarmEvaluator alarmEvaluator;
    private final MonitorNotifySender notifySender;
    private final String monitorId;
    private MonitorModel monitorModel;

    public MonitorItem(String id) {
        this.dbMonitorNotifyLogService = SpringUtil.getBean(DbMonitorNotifyLogService.class);
        this.dbMonitorCheckLogService = SpringUtil.getBean(DbMonitorCheckLogService.class);
        this.monitorService = SpringUtil.getBean(MonitorService.class);
        this.checkerRegistry = SpringUtil.getBean(MonitorCheckerRegistry.class);
        this.alarmEvaluator = SpringUtil.getBean(MonitorAlarmEvaluator.class);
        this.notifySender = SpringUtil.getBean(MonitorNotifySender.class);
        this.monitorId = id;
    }

    @Override
    public void execute() {
        // 重新查询
        this.monitorModel = monitorService.getByKey(monitorId);
        if (this.monitorModel == null) {
            return;
        }
        try {
            I18nMessageUtil.setLanguage(this.monitorModel.getUseLanguage());
            this.runCheck();
        } catch (Exception e) {
            log.error(I18nMessageUtil.get("i18n.monitor_execution_error.eba8"), this.monitorModel.getName(), e);
        } finally {
            I18nMessageUtil.clearLanguage();
        }
    }

    private void runCheck() {
        MonitorModel.MonitorType monitorType = this.monitorModel.monitorType();
        MonitorChecker checker = this.checkerRegistry.get(monitorType);
        List<MonitorCheckResult> results = checker.check(this.monitorModel);
        if (results == null) {
            results = Collections.emptyList();
        }
        long now = System.currentTimeMillis();
        boolean alarm = false;
        int total = 0;
        int okCount = 0;
        String firstAbnormal = null;
        for (MonitorCheckResult result : results) {
            if (result == null) {
                continue;
            }
            total++;
            if (result.isOk()) {
                okCount++;
            } else {
                alarm = true;
                if (firstAbnormal == null) {
                    firstAbnormal = this.abnormalSummary(result);
                }
            }
            MonitorNotifyLog pre = this.getPreData(monitorType, result);
            MonitorAlarmEvaluator.Decision decision = this.alarmEvaluator.evaluate(this.monitorModel, result, pre);
            this.insertCheckLog(monitorType, result, now);
            if (decision.isNotify()) {
                this.notifySender.send(this.monitorModel, result, decision.getTitle(), decision.getContent(), pre);
            }
        }
        String lastCheckResult = this.buildLastCheckResult(total, okCount, firstAbnormal);
        this.monitorService.updateCheckResult(this.monitorId, alarm, now, lastCheckResult);
    }

    private MonitorNotifyLog getPreData(MonitorModel.MonitorType monitorType, MonitorCheckResult result) {
        MonitorNotifyLog where = new MonitorNotifyLog();
        where.setMonitorId(this.monitorId);
        if (monitorType == MonitorModel.MonitorType.project) {
            where.setNodeId(result.getNodeId());
            where.setProjectId(result.getProjectId());
        } else {
            where.setMonitorType(monitorType.name());
            where.setTargetKey(result.getTargetKey());
        }
        List<MonitorNotifyLog> queryList = this.dbMonitorNotifyLogService.queryList(where, 1, new Order("createTime", Direction.DESC));
        if (CollUtil.isEmpty(queryList)) {
            return null;
        }
        return queryList.get(0);
    }

    private void insertCheckLog(MonitorModel.MonitorType monitorType, MonitorCheckResult result, long now) {
        MonitorCheckLogModel checkLog = new MonitorCheckLogModel();
        checkLog.setMonitorId(this.monitorId);
        checkLog.setMonitorType(monitorType.name());
        checkLog.setTargetKey(result.getTargetKey());
        checkLog.setTargetName(result.getTargetName());
        checkLog.setStatus(result.isOk() ? 1 : 0);
        checkLog.setSummary(this.truncate(this.resultSummary(result), 500));
        checkLog.setMetrics(result.getMetrics() == null ? null : result.getMetrics().toJSONString());
        checkLog.setCheckTime(now);
        checkLog.setWorkspaceId(this.monitorModel.getWorkspaceId());
        BaseServerController.resetInfo(UserModel.EMPTY);
        try {
            this.dbMonitorCheckLogService.insert(checkLog);
        } finally {
            BaseServerController.removeEmpty();
        }
    }

    private String resultSummary(MonitorCheckResult result) {
        if (StrUtil.isNotEmpty(result.getContent())) {
            return result.getContent();
        }
        if (result.isOk()) {
            return I18nMessageUtil.get("i18n.monitor_check_ok.5cec");
        }
        return StrUtil.blankToDefault(result.getTitle(), StrUtil.nullToEmpty(result.getTargetName()));
    }

    private String abnormalSummary(MonitorCheckResult result) {
        if (StrUtil.isNotEmpty(result.getTitle())) {
            return result.getTitle();
        }
        return this.resultSummary(result);
    }

    private String buildLastCheckResult(int total, int okCount, String firstAbnormal) {
        if (okCount >= total) {
            return this.truncate(StrUtil.format(I18nMessageUtil.get("i18n.monitor_last_check_all_ok.05a0"), total, okCount), 500);
        }
        int abnormal = total - okCount;
        return this.truncate(StrUtil.format(I18nMessageUtil.get("i18n.monitor_last_check_abnormal.c102"), abnormal, firstAbnormal), 500);
    }

    private String truncate(String text, int maxLength) {
        if (text == null) {
            return null;
        }
        return text.length() <= maxLength ? text : text.substring(0, maxLength);
    }

    /**
     * 计算监控检测历史清理截止时间（保留天数 <=0 表示不清理）
     *
     * @param keepDays 保留天数
     * @param now      当前时间毫秒
     * @return 截止时间；null 表示不清理
     */
    public static Long checkLogCutoffTime(int keepDays, long now) {
        if (keepDays <= 0) {
            return null;
        }
        return now - keepDays * 86400000L;
    }
}
