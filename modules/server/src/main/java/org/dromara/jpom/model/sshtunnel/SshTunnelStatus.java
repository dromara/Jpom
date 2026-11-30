/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.model.sshtunnel;

import cn.hutool.core.util.StrUtil;

/**
 * SSH 隧道运行状态
 * <p>
 * 库里只存最近一次结果，运行期真源在 {@code SshTunnelManager}：
 * 读取时以运行期为准覆盖展示值，避免「库说运行中、实际已断开」。
 *
 * @author bwcx_jzy
 * @since 2026/11/30
 */
public enum SshTunnelStatus {
    /**
     * 运行中
     */
    RUNNING,
    /**
     * 已停止
     */
    STOPPED,
    /**
     * 异常（启动失败或连接已断开）
     */
    ERROR;

    /**
     * 解析状态，无法识别返回 STOPPED
     *
     * @param value 状态字符串
     * @return 状态
     */
    public static SshTunnelStatus parse(String value) {
        if (StrUtil.isBlank(value)) {
            return STOPPED;
        }
        for (SshTunnelStatus status : values()) {
            if (status.name().equalsIgnoreCase(StrUtil.trim(value))) {
                return status;
            }
        }
        return STOPPED;
    }
}
