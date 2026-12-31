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

import cn.hutool.db.sql.Order;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.assets.model.MachineNodeStatLogModel;
import org.dromara.jpom.func.assets.server.MachineNodeStatLogServer;
import org.dromara.jpom.model.data.MonitorModel;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.service.node.NodeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 节点监控检查器单测（阈值、无数据、数据过期）
 *
 * @author jpom
 * @since 2026/12/31
 */
public class NodeMonitorCheckerTest {

    private NodeService nodeService;
    private MachineNodeStatLogServer statLogServer;
    private NodeMonitorChecker checker;

    @BeforeEach
    public void setUp() {
        nodeService = Mockito.mock(NodeService.class);
        statLogServer = Mockito.mock(MachineNodeStatLogServer.class);
        checker = new NodeMonitorChecker(nodeService, statLogServer);
    }

    private NodeModel node(String nodeId, String machineId) {
        NodeModel nodeModel = new NodeModel();
        nodeModel.setId(nodeId);
        nodeModel.setName("节点-" + nodeId);
        nodeModel.setMachineId(machineId);
        return nodeModel;
    }

    private MachineNodeStatLogModel stat(double cpu, double memory, double disk, Long monitorTime) {
        MachineNodeStatLogModel statLog = new MachineNodeStatLogModel();
        statLog.setMachineId("machine1");
        statLog.setOccupyCpu(cpu);
        statLog.setOccupyMemory(memory);
        statLog.setOccupyDisk(disk);
        statLog.setMonitorTime(monitorTime);
        return statLog;
    }

    private void mockStat(List<MachineNodeStatLogModel> logs) {
        Mockito.when(statLogServer.queryList(Mockito.any(MachineNodeStatLogModel.class), Mockito.eq(1), Mockito.any(Order.class)))
            .thenReturn(logs);
    }

    private MonitorCheckResult check(String nodeId, Double cpuThreshold, Double memoryThreshold, Double diskThreshold) {
        MonitorModel.MonitorTarget target = new MonitorModel.MonitorTarget();
        target.setNodeId(nodeId);
        target.setCpuThreshold(cpuThreshold);
        target.setMemoryThreshold(memoryThreshold);
        target.setDiskThreshold(diskThreshold);
        MonitorModel model = new MonitorModel();
        model.setWorkspaceId("ws-test");
        model.targets(Collections.singletonList(target));
        List<MonitorCheckResult> results = checker.check(model);
        assertEquals(1, results.size());
        return results.get(0);
    }

    @Test
    public void testNodeMissing() {
        Mockito.when(nodeService.getByKeyAndWorkspace("missing", "ws-test")).thenReturn(null);
        MonitorCheckResult result = check("missing", 80D, 80D, 80D);
        assertFalse(result.isOk());
        assertNotNull(result.getTitle());
        assertNotNull(result.getContent());
        assertTrue(result.getContent().contains("missing") || result.getContent().contains("243b"));
    }

    @Test
    public void testMachineMissing() {
        Mockito.when(nodeService.getByKeyAndWorkspace("node1", "ws-test")).thenReturn(node("node1", ""));
        MonitorCheckResult result = check("node1", 80D, 80D, 80D);
        assertFalse(result.isOk());
        assertNotNull(result.getTitle());
        assertTrue(result.getContent().contains("node1") || result.getContent().contains("4059"));
    }

    @Test
    public void testNoData() {
        Mockito.when(nodeService.getByKeyAndWorkspace("node1", "ws-test")).thenReturn(node("node1", "machine1"));
        mockStat(Collections.emptyList());
        MonitorCheckResult result = check("node1", 80D, 80D, 80D);
        assertFalse(result.isOk());
        assertEquals(I18nMessageUtil.get("i18n.node_monitor_no_data.8708"), result.getContent());
    }

    @Test
    public void testDataExpired() {
        Mockito.when(nodeService.getByKeyAndWorkspace("node1", "ws-test")).thenReturn(node("node1", "machine1"));
        long expiredTime = System.currentTimeMillis() - 6 * 60 * 1000L;
        mockStat(Collections.singletonList(stat(10, 10, 10, expiredTime)));
        MonitorCheckResult result = check("node1", 80D, 80D, 80D);
        assertFalse(result.isOk());
        assertEquals(I18nMessageUtil.get("i18n.node_monitor_data_expired.d268"), result.getContent());
    }

    @Test
    public void testNormalBelowThresholds() {
        Mockito.when(nodeService.getByKeyAndWorkspace("node1", "ws-test")).thenReturn(node("node1", "machine1"));
        mockStat(Collections.singletonList(stat(40, 50, 60, System.currentTimeMillis())));
        MonitorCheckResult result = check("node1", 80D, 85D, 90D);
        assertTrue(result.isOk());
        assertNotNull(result.getMetrics());
        assertEquals(40D, result.getMetrics().getDoubleValue("cpu"), 0.001D);
        assertEquals(50D, result.getMetrics().getDoubleValue("memory"), 0.001D);
        assertEquals(60D, result.getMetrics().getDoubleValue("disk"), 0.001D);
        assertEquals(80D, result.getMetrics().getDoubleValue("cpuThreshold"), 0.001D);
        assertNotNull(result.getContent());
    }

    @Test
    public void testCpuExceeded() {
        Mockito.when(nodeService.getByKeyAndWorkspace("node1", "ws-test")).thenReturn(node("node1", "machine1"));
        mockStat(Collections.singletonList(stat(95, 50, 60, System.currentTimeMillis())));
        MonitorCheckResult result = check("node1", 80D, 85D, 90D);
        assertFalse(result.isOk());
        assertNotNull(result.getTitle());
        assertNotNull(result.getContent());
        assertTrue(result.getContent().contains("CPU") || result.getContent().contains("7d16"));
    }

    @Test
    public void testMemoryAndDiskExceeded() {
        Mockito.when(nodeService.getByKeyAndWorkspace("node1", "ws-test")).thenReturn(node("node1", "machine1"));
        mockStat(Collections.singletonList(stat(40, 95, 96, System.currentTimeMillis())));
        MonitorCheckResult result = check("node1", 80D, 85D, 90D);
        assertFalse(result.isOk());
        assertTrue(result.getContent().contains("；"));
        assertTrue(result.getContent().contains("6641") || result.getContent().contains("内存"));
        assertTrue(result.getContent().contains("35cc") || result.getContent().contains("磁盘"));
    }

    @Test
    public void testDisabledThresholdsNotEffective() {
        Mockito.when(nodeService.getByKeyAndWorkspace("node1", "ws-test")).thenReturn(node("node1", "machine1"));
        mockStat(Collections.singletonList(stat(99, 99, 99, System.currentTimeMillis())));
        assertTrue(check("node1", null, null, null).isOk());
        assertTrue(check("node1", 0D, 0D, 0D).isOk());
    }

    @Test
    public void testValidateCrossWorkspaceNodeRejected() {
        NodeModel otherWorkspaceNode = node("node-other", "machine-other");
        Mockito.when(nodeService.getByKey("node-other")).thenReturn(otherWorkspaceNode);
        Mockito.when(nodeService.getByKeyAndWorkspace("node-other", "ws-a")).thenReturn(null);
        MonitorModel.MonitorTarget target = new MonitorModel.MonitorTarget();
        target.setNodeId("node-other");
        MonitorModel model = new MonitorModel();
        model.setWorkspaceId("ws-a");
        model.targets(Collections.singletonList(target));
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () -> checker.validate(model));
        assertTrue(exception.getMessage().contains("node-other") || exception.getMessage().contains("243b"));
        Mockito.verify(nodeService).getByKeyAndWorkspace("node-other", "ws-a");
        Mockito.verify(nodeService, Mockito.never()).getByKey("node-other");
    }

    @Test
    public void testCheckUsesWorkspaceScopedNode() {
        NodeModel otherWorkspaceNode = node("node1", "machine1");
        Mockito.when(nodeService.getByKey("node1")).thenReturn(otherWorkspaceNode);
        Mockito.when(nodeService.getByKeyAndWorkspace("node1", "ws-test")).thenReturn(null);
        MonitorCheckResult result = check("node1", 80D, 80D, 80D);
        assertFalse(result.isOk());
        assertNotNull(result.getTitle());
        assertNotNull(result.getContent());
        assertTrue(result.getContent().contains("node1") || result.getContent().contains("243b"));
        Mockito.verify(nodeService).getByKeyAndWorkspace("node1", "ws-test");
        Mockito.verify(nodeService, Mockito.never()).getByKey("node1");
    }
}
