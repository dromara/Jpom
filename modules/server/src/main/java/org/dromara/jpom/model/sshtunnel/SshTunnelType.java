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
 * SSH 隧道（端口转发）类型
 * <p>
 * 三种类型对应 ssh 命令行的 {@code -L} / {@code -R} / {@code -D}：
 * 监听端与本机目标/远端目标的组合由 {@link #listenOnLocal()}、{@link #needTarget()} 表达，
 * 调用方不要再按字符串分派（新增类型只需在此枚举 + 管理器一个分支）。
 *
 * @author bwcx_jzy
 * @since 2026/11/30
 */
public enum SshTunnelType {
    /**
     * 本机端口转发：Jpom 服务器监听 listenAddress:listenPort，流量经 SSH 通道转发到目标机 targetHost:targetPort
     */
    LOCAL,
    /**
     * 反向端口转发：目标机（sshd 侧）监听 listenPort，流量经 SSH 通道转发到本机 targetHost:targetPort
     */
    REMOTE,
    /**
     * 动态转发：Jpom 服务器监听 listenAddress:listenPort 提供 SOCKS5，目标由客户端请求决定
     */
    DYNAMIC;

    /**
     * 解析类型，无法识别返回 null（调用方负责给出可读错误）
     *
     * @param value 类型字符串
     * @return 类型
     */
    public static SshTunnelType parse(String value) {
        if (StrUtil.isBlank(value)) {
            return null;
        }
        String trim = StrUtil.trim(value);
        for (SshTunnelType type : values()) {
            if (type.name().equalsIgnoreCase(trim)) {
                return type;
            }
        }
        return null;
    }

    /**
     * 监听端是否在本机（Jpom 服务器）
     *
     * @return true 本机监听
     */
    public boolean listenOnLocal() {
        return this != REMOTE;
    }

    /**
     * 是否需要目标地址（动态转发由客户端在 SOCKS5 请求里指定目标）
     *
     * @return true 需要目标
     */
    public boolean needTarget() {
        return this != DYNAMIC;
    }
}
