/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.common.update;

import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.common.i18n.I18nMessageUtil;

/**
 * 插件端在线升级「重连失败」的诊断文案
 *
 * <p>升级本身只保证「新二进制装上了并重启一次」，是否还能连上取决于插件端进程是否存活、
 * 端口是否在听、以及部署侧是否有 supervisor 兜底。历史上这里只回一句「重连失败」，
 * 用户拿不到任何可执行动作（见 2026-12 demo Go 插件端升级后离线事件）。</p>
 *
 * <p>模板与组装分开：{@link #compose} 是纯函数，可在不启动 Spring 容器的单测里验证参数替换；
 * {@link #reconnectFailure} 负责按当前语言取模板。</p>
 *
 * @author jpom
 * @since 2.11.15.6
 */
public final class AgentUpgradeDiagnostics {

    /**
     * 升级后重连失败的可操作提示（参数：节点名、等待秒数、最后错误、启停脚本命令）
     */
    public static final String RECONNECT_FAILED_KEY = "i18n.upgrade_reconnect_failed_with_hint.8146";

    private AgentUpgradeDiagnostics() {
    }

    /**
     * 插件端的启停脚本命令（按引擎区分，与发布包布局一致）
     *
     * @param engine 节点引擎
     * @return 相对安装目录的脚本路径
     */
    public static String agentStartCommand(AgentEngine engine) {
        return engine == AgentEngine.GO ? "bin/AgentGo.sh" : "bin/Agent.sh";
    }

    /**
     * 组装可操作提示（纯函数，便于单测）
     *
     * @param template      当前语言的模板（含 4 个 {} 占位）
     * @param engine        节点引擎
     * @param nodeName      节点名
     * @param waitedSeconds 等待重连的秒数
     * @param lastError     最后一次连接错误（空则用通用「节点连接丢失」文案）
     * @return 提示文案
     */
    public static String compose(String template, AgentEngine engine, String nodeName, long waitedSeconds, String lastError) {
        String error = StrUtil.blankToDefault(StrUtil.trim(lastError), I18nMessageUtil.get("i18n.node_connection_lost.b6c7"));
        return StrUtil.format(template,
            StrUtil.nullToEmpty(nodeName),
            String.valueOf(Math.max(waitedSeconds, 0L)),
            error,
            agentStartCommand(engine));
    }

    /**
     * 运行时入口：按当前语言取模板后组装
     *
     * @param engine        节点引擎
     * @param nodeName      节点名
     * @param waitedSeconds 等待重连的秒数
     * @param lastError     最后一次连接错误
     * @return 提示文案
     */
    public static String reconnectFailure(AgentEngine engine, String nodeName, long waitedSeconds, String lastError) {
        return compose(I18nMessageUtil.get(RECONNECT_FAILED_KEY), engine, nodeName, waitedSeconds, lastError);
    }
}
