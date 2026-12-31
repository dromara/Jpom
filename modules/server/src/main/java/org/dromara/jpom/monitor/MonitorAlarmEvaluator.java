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

import cn.hutool.core.util.EnumUtil;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.model.data.MonitorModel;
import org.dromara.jpom.model.log.MonitorNotifyLog;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * 监控告警状态机：根据上次通知日志判断本次是否通知
 *
 * @author bwcx_jzy
 * @since 2026/12/31
 */
@Slf4j
@Component
public class MonitorAlarmEvaluator {

    /**
     * 计算是否需要通知
     *
     * @param model  监控模型
     * @param result 本次检测结果
     * @param pre    上一次通知日志（可为空）
     * @return 决策
     */
    public Decision evaluate(MonitorModel model, MonitorCheckResult result, MonitorNotifyLog pre) {
        boolean prevOk = pre == null || pre.status();
        boolean ok = result.isOk();
        if (ok) {
            if (!prevOk || result.isForceNotify()) {
                String title = StrUtil.blankToDefault(result.getRecoveryTitle(), I18nMessageUtil.get("i18n.monitor_recovered.f872"));
                return new Decision(true, title, StrUtil.nullToEmpty(result.getContent()));
            }
            return Decision.silent();
        }
        if (prevOk) {
            return new Decision(true, StrUtil.nullToEmpty(result.getTitle()), StrUtil.nullToEmpty(result.getContent()));
        }
        Integer silenceTime = model.getSilenceTime();
        if (silenceTime == null) {
            log.warn(I18nMessageUtil.get("i18n.auto_ignore_current_continuous_alert.2e21"), model.getName());
            return Decision.silent();
        }
        TimeUnit timeUnit = EnumUtil.fromString(TimeUnit.class, model.getSilenceUnit(), TimeUnit.MINUTES);
        long millis = timeUnit.toMillis(silenceTime);
        Long preCreateTime = pre.getCreateTime();
        if (preCreateTime != null && preCreateTime + millis > System.currentTimeMillis()) {
            if (Boolean.TRUE.equals(pre.getNotifyStatus())) {
                log.warn(I18nMessageUtil.get("i18n.auto_ignore_continuous_alert.9a9a"), model.getName());
                return Decision.silent();
            }
        }
        return new Decision(true, StrUtil.nullToEmpty(result.getTitle()), StrUtil.nullToEmpty(result.getContent()));
    }

    /**
     * 通知决策
     */
    public static class Decision {
        private final boolean notify;
        private final String title;
        private final String content;

        public Decision(boolean notify, String title, String content) {
            this.notify = notify;
            this.title = title;
            this.content = content;
        }

        public static Decision silent() {
            return new Decision(false, null, null);
        }

        public boolean isNotify() {
            return notify;
        }

        public String getTitle() {
            return title;
        }

        public String getContent() {
            return content;
        }
    }
}
