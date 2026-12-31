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

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.NumberUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.db.sql.Direction;
import cn.hutool.db.sql.Order;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.assets.model.MachineNodeStatLogModel;
import org.dromara.jpom.func.assets.server.MachineNodeStatLogServer;
import org.dromara.jpom.model.data.MonitorModel;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.service.node.NodeService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 节点系统资源阈值监控检查器
 *
 * @author bwcx_jzy
 * @since 2026/12/31
 */
@Component
public class NodeMonitorChecker implements MonitorChecker {

    private static final long DATA_EXPIRE_MILLIS = 5 * 60 * 1000L;

    private final NodeService nodeService;
    private final MachineNodeStatLogServer machineNodeStatLogServer;

    public NodeMonitorChecker(NodeService nodeService, MachineNodeStatLogServer machineNodeStatLogServer) {
        this.nodeService = nodeService;
        this.machineNodeStatLogServer = machineNodeStatLogServer;
    }

    @Override
    public MonitorModel.MonitorType type() {
        return MonitorModel.MonitorType.node;
    }

    @Override
    public void validate(MonitorModel model) {
        List<MonitorModel.MonitorTarget> targets = model.targets();
        if (targets == null || targets.isEmpty()) {
            throw new IllegalArgumentException(I18nMessageUtil.get("i18n.monitor_targets_required.82c9"));
        }
        Set<String> keys = new HashSet<>();
        String workspaceId = model.getWorkspaceId();
        for (MonitorModel.MonitorTarget target : targets) {
            if (target == null) {
                throw new IllegalArgumentException(I18nMessageUtil.get("i18n.monitor_targets_required.82c9"));
            }
            String nodeId = target.getNodeId();
            if (StrUtil.isBlank(nodeId)) {
                throw new IllegalArgumentException(I18nMessageUtil.get("i18n.monitor_node_required.2619"));
            }
            NodeModel nodeModel = nodeService.getByKeyAndWorkspace(nodeId, workspaceId);
            if (nodeModel == null) {
                throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_node_not_found.243b"), nodeId));
            }
            this.validateThreshold(target.getCpuThreshold());
            this.validateThreshold(target.getMemoryThreshold());
            this.validateThreshold(target.getDiskThreshold());
            if (!keys.add(nodeId)) {
                throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_target_duplicate.fef6"), nodeId));
            }
        }
    }

    @Override
    public List<MonitorCheckResult> check(MonitorModel model) {
        List<MonitorCheckResult> results = new ArrayList<>();
        List<MonitorModel.MonitorTarget> targets = model.targets();
        if (targets == null) {
            return results;
        }
        String workspaceId = model.getWorkspaceId();
        for (MonitorModel.MonitorTarget target : targets) {
            if (target != null) {
                results.add(this.checkTarget(target, workspaceId));
            }
        }
        return results;
    }

    private MonitorCheckResult checkTarget(MonitorModel.MonitorTarget target, String workspaceId) {
        String nodeId = StrUtil.trim(target.getNodeId());
        MonitorCheckResult result = new MonitorCheckResult();
        result.setTargetKey(nodeId);
        result.setTargetName(StrUtil.blankToDefault(target.getName(), nodeId));
        result.setOk(false);
        try {
            NodeModel nodeModel = StrUtil.isEmpty(nodeId) ? null : nodeService.getByKeyAndWorkspace(nodeId, workspaceId);
            if (nodeModel == null) {
                result.setTitle(I18nMessageUtil.get("i18n.node_monitor_abnormal_title.a182"));
                result.setContent(StrUtil.format(I18nMessageUtil.get("i18n.monitor_node_not_found.243b"), StrUtil.nullToEmpty(nodeId)));
                return result;
            }
            if (StrUtil.isBlank(target.getName())) {
                result.setTargetName(StrUtil.blankToDefault(nodeModel.getName(), nodeId));
            }
            String machineId = nodeModel.getMachineId();
            if (StrUtil.isBlank(machineId)) {
                result.setTitle(I18nMessageUtil.get("i18n.node_monitor_abnormal_title.a182"));
                result.setContent(StrUtil.format(I18nMessageUtil.get("i18n.node_monitor_machine_missing.4059"), nodeId));
                return result;
            }
            MachineNodeStatLogModel where = new MachineNodeStatLogModel();
            where.setMachineId(machineId);
            List<MachineNodeStatLogModel> logs = machineNodeStatLogServer.queryList(where, 1, new Order("monitorTime", Direction.DESC));
            MachineNodeStatLogModel statLog = CollUtil.isEmpty(logs) ? null : logs.get(0);
            if (statLog == null) {
                result.setTitle(I18nMessageUtil.get("i18n.node_monitor_abnormal_title.a182"));
                result.setContent(I18nMessageUtil.get("i18n.node_monitor_no_data.8708"));
                return result;
            }
            JSONObject metrics = new JSONObject();
            metrics.put("cpu", statLog.getOccupyCpu());
            metrics.put("memory", statLog.getOccupyMemory());
            metrics.put("disk", statLog.getOccupyDisk());
            metrics.put("cpuThreshold", target.getCpuThreshold());
            metrics.put("memoryThreshold", target.getMemoryThreshold());
            metrics.put("diskThreshold", target.getDiskThreshold());
            result.setMetrics(metrics);
            Long monitorTime = statLog.getMonitorTime();
            long now = System.currentTimeMillis();
            if (monitorTime == null || now - monitorTime > DATA_EXPIRE_MILLIS) {
                result.setTitle(I18nMessageUtil.get("i18n.node_monitor_abnormal_title.a182"));
                result.setContent(I18nMessageUtil.get("i18n.node_monitor_data_expired.d268"));
                return result;
            }
            List<String> exceeded = new ArrayList<>();
            this.checkThreshold(exceeded, statLog.getOccupyCpu(), target.getCpuThreshold(), I18nMessageUtil.get("i18n.node_monitor_cpu_exceeded.7d16"));
            this.checkThreshold(exceeded, statLog.getOccupyMemory(), target.getMemoryThreshold(), I18nMessageUtil.get("i18n.node_monitor_memory_exceeded.6641"));
            this.checkThreshold(exceeded, statLog.getOccupyDisk(), target.getDiskThreshold(), I18nMessageUtil.get("i18n.node_monitor_disk_exceeded.35cc"));
            if (!exceeded.isEmpty()) {
                result.setTitle(I18nMessageUtil.get("i18n.node_monitor_abnormal_title.a182"));
                result.setContent(String.join("；", exceeded));
                return result;
            }
            result.setOk(true);
            result.setContent(StrUtil.format(I18nMessageUtil.get("i18n.node_monitor_ok_summary.c898"),
                NumberUtil.round(ObjectUtil.defaultIfNull(statLog.getOccupyCpu(), 0D), 2),
                NumberUtil.round(ObjectUtil.defaultIfNull(statLog.getOccupyMemory(), 0D), 2),
                NumberUtil.round(ObjectUtil.defaultIfNull(statLog.getOccupyDisk(), 0D), 2)));
            return result;
        } catch (Exception e) {
            result.setOk(false);
            result.setTitle(I18nMessageUtil.get("i18n.node_monitor_abnormal_title.a182"));
            result.setContent(StrUtil.format(I18nMessageUtil.get("i18n.node_monitor_check_failed.37e6"), this.shortErrorMessage(e)));
            return result;
        }
    }

    private void validateThreshold(Double threshold) {
        if (threshold != null && (Double.isNaN(threshold) || threshold <= 0 || threshold > 100)) {
            throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_threshold_invalid.dceb"), threshold));
        }
    }

    private void checkThreshold(List<String> exceeded, Double value, Double threshold, String message) {
        if (threshold == null || threshold <= 0 || value == null) {
            return;
        }
        if (value > threshold) {
            exceeded.add(StrUtil.format(message, NumberUtil.round(value, 2), NumberUtil.round(threshold, 2)));
        }
    }

    private String shortErrorMessage(Exception e) {
        String message = e.getMessage();
        if (StrUtil.isBlank(message)) {
            message = e.getClass().getSimpleName();
        }
        message = message.replace('\r', ' ').replace('\n', ' ');
        return message.length() > 200 ? message.substring(0, 200) : message;
    }
}
