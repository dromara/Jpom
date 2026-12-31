/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.dblog;

import cn.hutool.db.Entity;
import cn.keepbx.jpom.event.ISystemTask;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.configuration.MonitorConfig;
import org.dromara.jpom.model.log.MonitorCheckLogModel;
import org.dromara.jpom.monitor.MonitorItem;
import org.dromara.jpom.service.h2db.BaseWorkspaceService;
import org.dromara.jpom.system.ServerConfig;
import org.springframework.stereotype.Service;

/**
 * 监控检测历史记录
 *
 * @author bwcx_jzy
 * @since 2026/12/31
 */
@Service
@Slf4j
public class DbMonitorCheckLogService extends BaseWorkspaceService<MonitorCheckLogModel> implements ISystemTask {

    private final MonitorConfig monitorConfig;

    public DbMonitorCheckLogService(ServerConfig serverConfig) {
        this.monitorConfig = serverConfig.getMonitor();
    }

    @Override
    public void executeTask() {
        int checkLogKeepDays = monitorConfig.getCheckLogKeepDays();
        log.debug(I18nMessageUtil.get("i18n.monitor_check_log_keep_days.5c2f"), checkLogKeepDays);
        Long expireTime = MonitorItem.checkLogCutoffTime(checkLogKeepDays, System.currentTimeMillis());
        if (expireTime == null) {
            return;
        }
        Entity entity = Entity.create();
        entity.set("checkTime", "< " + expireTime);
        int del = this.del(entity);
        log.info(I18nMessageUtil.get("i18n.auto_clear_monitor_check_logs.4b9e"), del);
    }
}
