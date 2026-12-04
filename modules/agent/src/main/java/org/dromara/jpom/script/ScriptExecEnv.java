/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.script;

/**
 * 脚本执行环境标记
 *
 * <p>Jpom 执行节点脚本 / 机器自由脚本时会注入 {@code JPOM_SCRIPT_EXEC=1}：
 * 这些进程属于插件端进程树，拉起的常驻服务会继承插件端的 systemd cgroup，
 * 插件端升级重启（KillMode=control-group）时会被连带终止。</p>
 *
 * <p>插件端启停脚本（Agent.sh / AgentGo.sh）的 start 检测到该变量会拒绝启动，
 * 提示改用 systemd 单元托管；确有需要时用 {@code JPOM_ALLOW_AGENT_IN_SCRIPT=1} 显式放行（会打印警告）。</p>
 *
 * @author jpom
 */
public interface ScriptExecEnv {

    /**
     * 标记变量名
     */
    String NAME = "JPOM_SCRIPT_EXEC";

    /**
     * 标记变量值
     */
    String VALUE = "1";
}
