/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.model.log;

import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.jpom.db.TableName;
import org.dromara.jpom.model.BaseWorkspaceModel;

/**
 * 监控检测历史记录
 *
 * @author bwcx_jzy
 * @since 2026/12/31
 */
@EqualsAndHashCode(callSuper = true)
@TableName(value = "MONITOR_CHECK_LOG",
    nameKey = "i18n.monitor_check_log.7a3c")
@Data
public class MonitorCheckLogModel extends BaseWorkspaceModel {

    /**
     * 监控id
     */
    private String monitorId;
    /**
     * 监控类型名称
     */
    private String monitorType;
    /**
     * 监控目标标识
     */
    private String targetKey;
    /**
     * 监控目标名称
     */
    private String targetName;
    /**
     * 检测状态 1 正常 0 异常
     */
    private Integer status;
    /**
     * 检测结果摘要
     */
    private String summary;
    /**
     * 指标 JSON（曲线用）
     */
    private String metrics;
    /**
     * 检测时间毫秒
     */
    private Long checkTime;
}
