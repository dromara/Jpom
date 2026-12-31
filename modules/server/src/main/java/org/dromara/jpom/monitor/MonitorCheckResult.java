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

import com.alibaba.fastjson2.JSONObject;
import lombok.Data;

/**
 * 监控检测结果
 *
 * @author bwcx_jzy
 * @since 2026/12/31
 */
@Data
public class MonitorCheckResult {

    /**
     * 目标标识（http=url / ssl=host:port / port=host:port / node=nodeId / project=nodeId:projectId）
     */
    private String targetKey;
    /**
     * 目标名称
     */
    private String targetName;
    /**
     * 节点id（project 类型使用）
     */
    private String nodeId;
    /**
     * 项目id（project 类型使用）
     */
    private String projectId;
    /**
     * 本次检测是否正常
     */
    private boolean ok;
    /**
     * 告警标题
     */
    private String title;
    /**
     * 恢复标题（为空时使用默认恢复文案）
     */
    private String recoveryTitle;
    /**
     * 上次正常时也强制发送通知（自动重启成功场景）
     */
    private boolean forceNotify;
    /**
     * 告警/检测内容
     */
    private String content;
    /**
     * 指标（检测历史曲线用）
     */
    private JSONObject metrics;
}
