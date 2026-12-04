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

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.common.i18n.I18nMessageUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 插件端「同 systemd 单元」诊断
 *
 * <p>同机部署多个插件端时，谁拉起谁决定了 cgroup 归属：被另一个插件端（或它的节点脚本）拉起的进程会落进
 * 对方的 systemd 单元；该单元重启/升级时 systemd 按 {@code KillMode=control-group} 把整组进程 SIGTERM，
 * 于是「升级 A 把 B 打掉」，且 B 没有守护就永久离线。</p>
 *
 * <p>插件端在 manifest 里上报两个事实：所在单元（{@code serviceUnit}、主机标识摘要（{@code hostId}）；
 * 本类只做策略判定——同一主机上两个及以上插件端落在同一单元即构成连带风险。判定与文案分开：
 * {@link #analyze(List)} 是纯函数（单测不依赖 Spring、不依赖数据库），{@link #message(SharedUnit)}
 * 只负责按当前语言取模板。</p>
 *
 * <p>「没有由 systemd 单元托管」本身不告警：裸进程是文档支持的启动方式，只有与其它插件端共用单元才构成风险，
 * 泛化告警会让所有用户每天看到一条与己无关的提示。</p>
 *
 * @author jpom
 * @since 2.11.15.7
 */
public final class AgentIsolationDiagnostics {

    /**
     * 风险码：与其它插件端共用同一个 systemd 单元
     */
    public static final String CODE_SHARED_UNIT = "shared-unit";

    /**
     * 同单元风险文案（参数：本节点名、对端节点名、单元名）
     */
    public static final String SHARED_UNIT_KEY = "i18n.upgrade_shared_systemd_unit_warning.9c4e";

    private AgentIsolationDiagnostics() {
    }

    /**
     * 单个插件端的托管事实（来自 manifest，均由插件端自己读取）
     */
    public static final class Fact {
        private final String id;
        private final String name;
        private final String hostId;
        private final String serviceUnit;

        public Fact(String id, String name, String hostId, String serviceUnit) {
            this.id = id;
            this.name = name;
            this.hostId = hostId;
            this.serviceUnit = serviceUnit;
        }

        public String getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public String getHostId() {
            return hostId;
        }

        public String getServiceUnit() {
            return serviceUnit;
        }
    }

    /**
     * 一条诊断结论
     */
    public static final class SharedUnit {
        private final String id;
        private final String name;
        private final String unit;
        private final List<String> peerNames;

        public SharedUnit(String id, String name, String unit, List<String> peerNames) {
            this.id = id;
            this.name = name;
            this.unit = unit;
            this.peerNames = peerNames;
        }

        public String getCode() {
            return CODE_SHARED_UNIT;
        }

        public String getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public String getUnit() {
            return unit;
        }

        /**
         * @return 同单元的对端节点名（按名称排序，保证同一状态的输出稳定）
         */
        public List<String> getPeers() {
            return peerNames;
        }
    }

    /**
     * 判定同单元风险（纯函数）
     *
     * @param facts 全部插件端的托管事实
     * @return 命中的风险：机器 id -> 结论（没有命中返回空 Map，调用方据此保持老界面不变）
     */
    public static Map<String, SharedUnit> analyze(List<Fact> facts) {
        Map<String, SharedUnit> result = new LinkedHashMap<>();
        if (CollUtil.isEmpty(facts)) {
            return result;
        }
        // 主机标识与单元名都缺失时无法比对：老版本插件端不上报、Windows/受限容器读不到 machine-id
        Map<String, List<Fact>> groups = new LinkedHashMap<>();
        for (Fact fact : facts) {
            if (fact == null || StrUtil.isBlank(fact.getHostId()) || StrUtil.isBlank(fact.getServiceUnit())) {
                continue;
            }
            String key = fact.getHostId() + '|' + fact.getServiceUnit();
            groups.computeIfAbsent(key, k -> new ArrayList<>()).add(fact);
        }
        for (List<Fact> group : groups.values()) {
            if (group.size() < 2) {
                continue;
            }
            for (Fact fact : group) {
                Set<String> peers = new LinkedHashSet<>();
                for (Fact other : group) {
                    if (!StrUtil.equals(fact.getId(), other.getId())) {
                        peers.add(StrUtil.blankToDefault(other.getName(), other.getId()));
                    }
                }
                List<String> peerNames = new ArrayList<>(peers);
                Collections.sort(peerNames);
                result.put(fact.getId(), new SharedUnit(fact.getId(), fact.getName(), fact.getServiceUnit(), peerNames));
            }
        }
        return result;
    }

    /**
     * 组装文案（纯函数，便于单测验证占位替换）
     *
     * @param template 当前语言的模板（含 3 个 {} 占位：本节点名、对端名称、单元名）
     * @param warning  诊断结论
     * @return 文案
     */
    public static String compose(String template, SharedUnit warning) {
        if (warning == null) {
            return StrUtil.EMPTY;
        }
        return StrUtil.format(template,
            StrUtil.nullToEmpty(warning.getName()),
            CollUtil.join(warning.getPeers(), StrUtil.COMMA),
            StrUtil.nullToEmpty(warning.getUnit()));
    }

    /**
     * 运行时入口：按当前语言取模板后组装
     *
     * @param warning 诊断结论
     * @return 文案
     */
    public static String message(SharedUnit warning) {
        return compose(I18nMessageUtil.get(SHARED_UNIT_KEY), warning);
    }
}
