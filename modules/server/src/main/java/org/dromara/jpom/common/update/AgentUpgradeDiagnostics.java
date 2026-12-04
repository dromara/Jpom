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
 * 用户拿不到任何可执行动作；更早的版本只给相对路径 {@code bin/Agent.sh}，用户不知道它相对哪个目录，
 * 也不去看插件端自己的日志，等于没法自助恢复。</p>
 *
 * <p>因此提示里必须同时给出：安装目录的定位方式（{@code bin} 的上一级）、按引擎区分的启停脚本
 * （{@code bin/AgentGo.sh} / {@code bin/Agent.sh}）与按引擎区分的日志文件（Go 端标准输出在
 * {@code logs/stdout.log}，Java 端另有一份 {@code logs/agent.log}）。</p>
 *
 * <p>模板与组装分开：{@link #compose} 是纯函数，可在不启动 Spring 容器的单测里验证参数替换；
 * {@link #reconnectFailure} 负责按当前语言取模板。</p>
 *
 * @author jpom
 * @since 2.11.15.6
 */
public final class AgentUpgradeDiagnostics {

    /**
     * 升级后重连失败的可操作提示（参数：节点名、等待秒数、最后错误、启停脚本命令、日志文件路径）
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
     * 插件端的日志文件（按引擎区分，与启动脚本里的输出重定向一致）
     *
     * @param engine 节点引擎
     * @return 相对安装目录的日志路径
     */
    public static String agentLogPath(AgentEngine engine) {
        // Go 端进程的标准输出/错误都进 logs/stdout.log；Java 端脚本额外把控制台日志写进 logs/agent.log
        return engine == AgentEngine.GO ? "logs/stdout.log" : "logs/agent.log, logs/stdout.log";
    }

    /**
     * 组装可操作提示（纯函数，便于单测）
     *
     * @param template      当前语言的模板（含 5 个 {} 占位：节点名、等待秒数、最后错误、启停脚本、日志路径）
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
            agentStartCommand(engine),
            agentLogPath(engine));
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
