/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.sshtunnel;

import org.dromara.jpom.model.data.SshTunnelModel;
import org.dromara.jpom.model.sshtunnel.SshTunnelStatus;
import org.dromara.jpom.model.sshtunnel.SshTunnelType;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * 隧道实体上的派生值（类型/状态解析与展示文本）
 *
 * @author bwcx_jzy
 * @since 2026/11/30
 */
class SshTunnelModelTest {

    @Test
    void typeParseIsCaseInsensitive() {
        SshTunnelModel model = new SshTunnelModel();
        model.setType(" dynamic ");
        Assertions.assertEquals(SshTunnelType.DYNAMIC, model.typeEnum());
        model.setType("SOCKS4");
        Assertions.assertNull(model.typeEnum());
        model.setType(null);
        Assertions.assertNull(model.typeEnum());
    }

    @Test
    void statusDefaultsToStopped() {
        SshTunnelModel model = new SshTunnelModel();
        Assertions.assertEquals(SshTunnelStatus.STOPPED, model.statusEnum());
        model.setLastStatus("error");
        Assertions.assertEquals(SshTunnelStatus.ERROR, model.statusEnum());
        model.setLastStatus("weird");
        Assertions.assertEquals(SshTunnelStatus.STOPPED, model.statusEnum());
    }

    @Test
    void displayTextsFollowType() {
        SshTunnelModel model = new SshTunnelModel();
        model.setType("LOCAL");
        model.setListenAddress(null);
        model.setListenPort(8080);
        model.setTargetHost("10.0.0.1");
        model.setTargetPort(80);
        Assertions.assertEquals("127.0.0.1:8080", model.listenDesc());
        Assertions.assertEquals("10.0.0.1:80", model.targetDesc());
    }

    @Test
    void autoStartFlagOnlyTrueWhenOne() {
        SshTunnelModel model = new SshTunnelModel();
        Assertions.assertFalse(model.autoStartEnabled());
        model.setAutoStart(Boolean.FALSE);
        Assertions.assertFalse(model.autoStartEnabled());
        model.setAutoStart(Boolean.TRUE);
        Assertions.assertTrue(model.autoStartEnabled());
    }
}
