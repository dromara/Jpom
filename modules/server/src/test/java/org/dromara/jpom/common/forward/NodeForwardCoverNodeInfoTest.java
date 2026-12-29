/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * \t\t\thttp://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.common.forward;

import cn.hutool.crypto.SecureUtil;
import cn.hutool.extra.spring.SpringUtil;
import org.dromara.jpom.func.assets.model.MachineNodeModel;
import org.dromara.jpom.func.assets.server.MachineNodeServer;
import org.dromara.jpom.transport.INodeInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.context.support.GenericApplicationContext;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 机器资产默认读取会脱敏 authorizeToken，内部转发前 coverNodeInfo 必须把它补回。
 * <p>
 * 反向隧道自动注册的机器只有 authorizeToken（HELLO 上报的 sha1(账号@密码)）、没有明文密码：
 * 补不回来时会按 sha1(账号@null) 计算授权摘要，插件端返回 900，机器状态被误报为「授权信息错误」。
 *
 * @author jpom
 * @since 2.11.16.8
 */
public class NodeForwardCoverNodeInfoTest {

    private static final String MACHINE_ID = "m-e2e-1";
    private static final String USERNAME = "jpomAgent";
    private static final String PASSWORD = "e2eAgentPwd";
    private static final String TOKEN = SecureUtil.sha1(USERNAME + "@" + PASSWORD);

    private GenericApplicationContext context;
    private MachineNodeServer machineNodeServer;
    private Object previousContext;
    private Object previousBeanFactory;

    @BeforeEach
    public void setUp() throws Exception {
        previousContext = staticField("applicationContext");
        previousBeanFactory = staticField("beanFactory");
        machineNodeServer = Mockito.mock(MachineNodeServer.class);
        context = new GenericApplicationContext();
        context.registerBean(SpringUtil.class);
        context.registerBean(MachineNodeServer.class, () -> machineNodeServer);
        context.refresh();
    }

    @AfterEach
    public void tearDown() throws Exception {
        context.close();
        // SpringUtil 的 applicationContext/beanFactory 是静态字段：用完还原，避免影响同 JVM 的其它单测
        setStaticField("applicationContext", previousContext);
        setStaticField("beanFactory", previousBeanFactory);
    }

    private static Object staticField(String name) throws Exception {
        Field field = SpringUtil.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(null);
    }

    private static void setStaticField(String name, Object value) throws Exception {
        Field field = SpringUtil.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(null, value);
    }

    private MachineNodeModel dbModel() {
        MachineNodeModel db = new MachineNodeModel();
        db.setId(MACHINE_ID);
        db.setJpomUsername(USERNAME);
        db.setAuthorizeToken(TOKEN);
        return db;
    }

    /**
     * 模拟 listByEntity / getByKey 默认 fill=true 的读取：fillSelectResult 清空凭据字段
     */
    private MachineNodeModel listLoaded() {
        MachineNodeModel incoming = new MachineNodeModel();
        incoming.setId(MACHINE_ID);
        incoming.setJpomUsername(USERNAME);
        incoming.setAuthorizeToken(TOKEN);
        incoming.clearSensitive();
        return incoming;
    }

    @Test
    public void restoresTunnelAuthorizeTokenAfterSensitiveClear() {
        MachineNodeModel incoming = listLoaded();
        assertNull(incoming.getAuthorizeToken(), "前置：脱敏读取后 authorizeToken 必须为空，否则用例无效");
        Mockito.when(machineNodeServer.getByKey(MACHINE_ID, false)).thenReturn(dbModel());

        INodeInfo info = NodeForward.coverNodeInfo(incoming);
        MachineNodeModel out = (MachineNodeModel) info;
        assertEquals(TOKEN, out.getAuthorizeToken(), "coverNodeInfo 必须从库中补回 authorizeToken");
        assertEquals(TOKEN, out.authorize(), "补回后应使用隧道授权摘要");
        assertNotEquals(SecureUtil.sha1(USERNAME + "@null"), out.authorize(), "不能退化成空密码摘要");
    }

    @Test
    public void keepsExistingTokenWhenAlreadyPresent() {
        MachineNodeModel incoming = new MachineNodeModel();
        incoming.setId(MACHINE_ID);
        incoming.setAuthorizeToken("incoming-token");
        Mockito.when(machineNodeServer.getByKey(MACHINE_ID, false)).thenReturn(dbModel());

        NodeForward.coverNodeInfo(incoming);
        assertEquals("incoming-token", incoming.getAuthorizeToken(), "入参已有 authorizeToken 时不得被库值覆盖");
    }
}
