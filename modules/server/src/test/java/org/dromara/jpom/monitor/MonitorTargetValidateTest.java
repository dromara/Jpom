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

import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.func.assets.server.MachineNodeStatLogServer;
import org.dromara.jpom.model.data.MonitorModel;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.node.ProjectInfoCacheService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 监控目标校验单测
 *
 * @author jpom
 * @since 2026/12/31
 */
public class MonitorTargetValidateTest {

    private HttpMonitorChecker httpMonitorChecker;
    private SslMonitorChecker sslMonitorChecker;
    private PortMonitorChecker portMonitorChecker;
    private NodeMonitorChecker nodeMonitorChecker;
    private ProjectMonitorChecker projectMonitorChecker;
    private NodeService nodeService;

    @BeforeEach
    public void setUp() {
        httpMonitorChecker = new HttpMonitorChecker();
        sslMonitorChecker = new SslMonitorChecker();
        portMonitorChecker = new PortMonitorChecker();
        nodeService = Mockito.mock(NodeService.class);
        ProjectInfoCacheService projectInfoCacheService = Mockito.mock(ProjectInfoCacheService.class);
        nodeMonitorChecker = new NodeMonitorChecker(nodeService, Mockito.mock(MachineNodeStatLogServer.class));
        projectMonitorChecker = new ProjectMonitorChecker(nodeService, projectInfoCacheService);
        NodeModel nodeModel = new NodeModel();
        nodeModel.setId("node1");
        nodeModel.setMachineId("machine1");
        Mockito.when(nodeService.getByKeyAndWorkspace("node1", "ws-test")).thenReturn(nodeModel);
        Mockito.when(nodeService.getByKeyAndWorkspace("missing", "ws-test")).thenReturn(null);
    }

    private MonitorModel model(MonitorModel.MonitorTarget... targets) {
        MonitorModel model = new MonitorModel();
        model.setWorkspaceId("ws-test");
        model.targets(targets.length == 0 ? Collections.emptyList() : Arrays.asList(targets));
        return model;
    }

    private void expectInvalid(MonitorChecker checker, MonitorModel model) {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () -> checker.validate(model));
        assertFalse(StrUtil.isBlank(exception.getMessage()));
    }

    private MonitorModel.MonitorTarget httpTarget(String url) {
        MonitorModel.MonitorTarget target = new MonitorModel.MonitorTarget();
        target.setName("t");
        target.setUrl(url);
        return target;
    }

    private MonitorModel.MonitorTarget sslTarget(String host) {
        MonitorModel.MonitorTarget target = new MonitorModel.MonitorTarget();
        target.setName("s");
        target.setHost(host);
        return target;
    }

    private MonitorModel.MonitorTarget portTarget(String host, Integer port) {
        MonitorModel.MonitorTarget target = new MonitorModel.MonitorTarget();
        target.setName("p");
        target.setHost(host);
        target.setPort(port);
        return target;
    }

    private MonitorModel.MonitorTarget nodeTarget(String nodeId) {
        MonitorModel.MonitorTarget target = new MonitorModel.MonitorTarget();
        target.setName("n");
        target.setNodeId(nodeId);
        return target;
    }

    @Test
    public void testTargetsRequired() {
        expectInvalid(httpMonitorChecker, model());
        expectInvalid(sslMonitorChecker, model());
        expectInvalid(portMonitorChecker, model());
        expectInvalid(nodeMonitorChecker, model());
    }

    @Test
    public void testProjectValidateRequiresProjects() {
        MonitorModel model = new MonitorModel();
        model.projects(Collections.emptyList());
        expectInvalid(projectMonitorChecker, model);
    }

    @Test
    public void testHttpValidTarget() {
        MonitorModel.MonitorTarget target = httpTarget("https://example.com/health");
        target.setMethod("GET");
        target.setExpectStatus("200-399");
        target.setKeyword("ok");
        target.setKeywordInverted(Boolean.TRUE);
        target.setTimeoutSeconds(10);
        assertDoesNotThrow(() -> httpMonitorChecker.validate(model(target)));
        assertDoesNotThrow(() -> httpMonitorChecker.validate(model(httpTarget("http://example.com:8080/a?b=1"))));
    }

    @Test
    public void testHttpInvalidUrl() {
        expectInvalid(httpMonitorChecker, model(httpTarget("file:///etc/passwd")));
        expectInvalid(httpMonitorChecker, model(httpTarget("ftp://example.com/file")));
        expectInvalid(httpMonitorChecker, model(httpTarget("http://")));
        // 带 userinfo 的 URL 应被拒绝
        expectInvalid(httpMonitorChecker, model(httpTarget("http://" + "user" + ":" + "pass" + "@example.com/")));
        expectInvalid(httpMonitorChecker, model(httpTarget(null)));
        expectInvalid(httpMonitorChecker, model(httpTarget("example.com")));
    }

    @Test
    public void testHttpInvalidMethodAndStatus() {
        MonitorModel.MonitorTarget target = httpTarget("http://example.com/");
        target.setMethod("POST");
        expectInvalid(httpMonitorChecker, model(target));
        MonitorModel.MonitorTarget expected = httpTarget("http://example.com/");
        expected.setExpectStatus("abc");
        expectInvalid(httpMonitorChecker, model(expected));
        MonitorModel.MonitorTarget reversed = httpTarget("http://example.com/");
        reversed.setExpectStatus("500-200");
        expectInvalid(httpMonitorChecker, model(reversed));
        MonitorModel.MonitorTarget shortCode = httpTarget("http://example.com/");
        shortCode.setExpectStatus("20");
        expectInvalid(httpMonitorChecker, model(shortCode));
        MonitorModel.MonitorTarget single = httpTarget("http://example.com/");
        single.setExpectStatus("204");
        assertDoesNotThrow(() -> httpMonitorChecker.validate(model(single)));
    }

    @Test
    public void testHttpKeywordAndTimeout() {
        MonitorModel.MonitorTarget longKeyword = httpTarget("http://example.com/");
        char[] chars = new char[201];
        Arrays.fill(chars, 'a');
        longKeyword.setKeyword(new String(chars));
        expectInvalid(httpMonitorChecker, model(longKeyword));
        MonitorModel.MonitorTarget headKeyword = httpTarget("http://example.com/");
        headKeyword.setMethod("HEAD");
        headKeyword.setKeyword("ok");
        expectInvalid(httpMonitorChecker, model(headKeyword));
        MonitorModel.MonitorTarget zeroTimeout = httpTarget("http://example.com/");
        zeroTimeout.setTimeoutSeconds(0);
        expectInvalid(httpMonitorChecker, model(zeroTimeout));
        MonitorModel.MonitorTarget tooLongTimeout = httpTarget("http://example.com/");
        tooLongTimeout.setTimeoutSeconds(61);
        expectInvalid(httpMonitorChecker, model(tooLongTimeout));
        MonitorModel.MonitorTarget boundaryTimeout = httpTarget("http://example.com/");
        boundaryTimeout.setTimeoutSeconds(60);
        assertDoesNotThrow(() -> httpMonitorChecker.validate(model(boundaryTimeout)));
    }

    @Test
    public void testHttpDuplicateTarget() {
        expectInvalid(httpMonitorChecker, model(httpTarget("http://example.com/a"), httpTarget("http://example.com/a")));
    }

    @Test
    public void testSslValidAndDefaults() {
        assertDoesNotThrow(() -> sslMonitorChecker.validate(model(sslTarget("example.com"))));
        MonitorModel.MonitorTarget target = sslTarget("example.com");
        target.setPort(8443);
        target.setExpireDays(365);
        target.setTimeoutSeconds(1);
        assertDoesNotThrow(() -> sslMonitorChecker.validate(model(target)));
        MonitorModel.MonitorTarget duplicated = sslTarget("example.com");
        duplicated.setPort(443);
        expectInvalid(sslMonitorChecker, model(sslTarget("example.com"), duplicated));
    }

    @Test
    public void testSslInvalidHostPortDaysTimeout() {
        expectInvalid(sslMonitorChecker, model(sslTarget("")));
        expectInvalid(sslMonitorChecker, model(sslTarget("https://example.com")));
        expectInvalid(sslMonitorChecker, model(sslTarget("example.com/path")));
        MonitorModel.MonitorTarget port0 = sslTarget("example.com");
        port0.setPort(0);
        expectInvalid(sslMonitorChecker, model(port0));
        MonitorModel.MonitorTarget portBig = sslTarget("example.com");
        portBig.setPort(65536);
        expectInvalid(sslMonitorChecker, model(portBig));
        MonitorModel.MonitorTarget days0 = sslTarget("example.com");
        days0.setExpireDays(0);
        expectInvalid(sslMonitorChecker, model(days0));
        MonitorModel.MonitorTarget days366 = sslTarget("example.com");
        days366.setExpireDays(366);
        expectInvalid(sslMonitorChecker, model(days366));
        MonitorModel.MonitorTarget timeout0 = sslTarget("example.com");
        timeout0.setTimeoutSeconds(0);
        expectInvalid(sslMonitorChecker, model(timeout0));
    }

    @Test
    public void testPortValidAndInvalid() {
        assertDoesNotThrow(() -> portMonitorChecker.validate(model(portTarget("127.0.0.1", 3306))));
        MonitorModel.MonitorTarget timeout = portTarget("127.0.0.1", 3306);
        timeout.setTimeoutSeconds(60);
        assertDoesNotThrow(() -> portMonitorChecker.validate(model(timeout)));
        expectInvalid(portMonitorChecker, model(portTarget("127.0.0.1", null)));
        expectInvalid(portMonitorChecker, model(portTarget("127.0.0.1", 0)));
        expectInvalid(portMonitorChecker, model(portTarget("127.0.0.1", 65536)));
        expectInvalid(portMonitorChecker, model(portTarget("", 80)));
        expectInvalid(portMonitorChecker, model(portTarget("http://127.0.0.1", 80)));
        expectInvalid(portMonitorChecker, model(portTarget("127.0.0.1/a", 80)));
        MonitorModel.MonitorTarget timeout0 = portTarget("127.0.0.1", 80);
        timeout0.setTimeoutSeconds(0);
        expectInvalid(portMonitorChecker, model(timeout0));
        expectInvalid(portMonitorChecker, model(portTarget("127.0.0.1", 80), portTarget("127.0.0.1", 80)));
    }

    @Test
    public void testNodeValidAndInvalid() {
        assertDoesNotThrow(() -> nodeMonitorChecker.validate(model(nodeTarget("node1"))));
        MonitorModel.MonitorTarget thresholds = nodeTarget("node1");
        thresholds.setCpuThreshold(100.0);
        thresholds.setMemoryThreshold(80.0);
        thresholds.setDiskThreshold(0.1);
        assertDoesNotThrow(() -> nodeMonitorChecker.validate(model(thresholds)));
        expectInvalid(nodeMonitorChecker, model(nodeTarget("")));
        expectInvalid(nodeMonitorChecker, model(nodeTarget("missing")));
        MonitorModel.MonitorTarget zero = nodeTarget("node1");
        zero.setCpuThreshold(0.0);
        expectInvalid(nodeMonitorChecker, model(zero));
        MonitorModel.MonitorTarget over = nodeTarget("node1");
        over.setMemoryThreshold(100.1);
        expectInvalid(nodeMonitorChecker, model(over));
        MonitorModel.MonitorTarget negative = nodeTarget("node1");
        negative.setDiskThreshold(-1.0);
        expectInvalid(nodeMonitorChecker, model(negative));
        expectInvalid(nodeMonitorChecker, model(nodeTarget("node1"), nodeTarget("node1")));
    }
}
