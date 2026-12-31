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

import org.dromara.jpom.model.data.MonitorModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 端口监控检查器单测（本地 ServerSocket，不访问外部网络）
 *
 * @author jpom
 * @since 2026/12/31
 */
public class PortMonitorCheckerTest {

    private ServerSocket serverSocket;

    @AfterEach
    public void tearDown() throws Exception {
        if (serverSocket != null && !serverSocket.isClosed()) {
            serverSocket.close();
        }
    }

    private MonitorCheckResult check(String host, int port) {
        PortMonitorChecker checker = new PortMonitorChecker();
        MonitorModel.MonitorTarget target = new MonitorModel.MonitorTarget();
        target.setHost(host);
        target.setPort(port);
        target.setTimeoutSeconds(2);
        MonitorModel model = new MonitorModel();
        model.targets(Collections.singletonList(target));
        List<MonitorCheckResult> results = checker.check(model);
        assertEquals(1, results.size());
        return results.get(0);
    }

    @Test
    public void testConnectedAndClosed() throws Exception {
        serverSocket = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        int port = serverSocket.getLocalPort();
        MonitorCheckResult connected = check("127.0.0.1", port);
        assertTrue(connected.isOk());
        assertEquals("127.0.0.1:" + port, connected.getTargetKey());
        assertEquals("127.0.0.1:" + port, connected.getTargetName());
        assertNotNull(connected.getContent());
        assertNotNull(connected.getMetrics());
        assertTrue(connected.getMetrics().getLongValue("connectMs") >= 0);
        serverSocket.close();
        MonitorCheckResult closed = check("127.0.0.1", port);
        assertFalse(closed.isOk());
        assertNotNull(closed.getTitle());
        assertNotNull(closed.getContent());
        assertTrue(closed.getMetrics().getLongValue("connectMs") >= 0);
    }
}
