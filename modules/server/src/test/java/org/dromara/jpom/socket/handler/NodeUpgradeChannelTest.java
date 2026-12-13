/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.socket.handler;

import cn.keepbx.jpom.model.JsonMessage;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.common.update.AgentUpgradeVerifier;
import org.dromara.jpom.configuration.NodeConfig;
import org.dromara.jpom.configuration.SystemConfig;
import org.dromara.jpom.func.assets.model.MachineNodeModel;
import org.dromara.jpom.func.assets.server.MachineNodeServer;
import org.dromara.jpom.service.system.AgentPackageService;
import org.dromara.jpom.service.system.SystemParametersServer;
import org.dromara.jpom.transport.IProxyWebSocket;
import org.dromara.jpom.transport.tunnel.ws.TunnelProxyWebSocket;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.function.Consumer;

/**
 * 在线升级通道选择与结果判定回归
 *
 * <p>背景：隧道（反向）通道的数据帧不带类型，服务端 {@code send(String)} 与 {@code send(ByteBuffer)}
 * 写进的是同一种数据帧，二进制升级包体会被插件端当文本丢弃，Go 插件端在默认 WS 通道上升级 100% 失败。
 * 服务端必须按通道能力（{@link IProxyWebSocket#supportsBinaryFrames()}）降级到 HTTP 分片上传，
 * 而不是按实现类型分派；同时升级结果必须以节点 {@code /info} 上报的版本为准，
 * 且成功之后不能再补发一条失败消息。</p>
 *
 * <p>覆盖点：①隧道通道改走 HTTP 分片上传并提示；②{@code supportsBinaryFrames()} 默认值与隧道覆写；
 * ③版本不一致判失败、一致判成功；④成功后刷新版本失败不再发失败消息。</p>
 *
 * @author jpom
 * @since 2.11.16.2
 */
public class NodeUpgradeChannelTest {

    /**
     * 通道降级提示的 key 片段（单测里的 MessageSource 桩会原样返回 key，只断言片段不依赖语言包）
     */
    private static final String CHANNEL_NOTICE_KEY = "upgrade_channel_binary_frame_unsupported";

    @BeforeAll
    static void initI18n() {
        TestI18nSupport.init();
    }

    @Test
    public void tunnelChannelDowngradesToHttpWithNotice() throws Exception {
        NodeUpdateHandler handler = newHandler();
        WebSocketSession session = newSession("channel-tunnel");
        MachineNodeModel node = newMachineNode("m-tunnel", "node-tunnel");
        // 通道自报不支持二进制帧（隧道通道的真实实现见下一个用例）
        IProxyWebSocket client = Mockito.mock(IProxyWebSocket.class);
        Mockito.when(client.supportsBinaryFrames()).thenReturn(false);

        Assertions.assertTrue(handler.selectUpgradeChannel(false, node, client, session),
            "通道不支持二进制帧时必须改走 HTTP 分片上传");

        ArgumentCaptor<WebSocketMessage<?>> captor = ArgumentCaptor.forClass(WebSocketMessage.class);
        Mockito.verify(session, Mockito.times(1)).sendMessage(captor.capture());
        JSONObject payload = JSONObject.parseObject((String) captor.getValue().getPayload());
        Assertions.assertEquals("restart", payload.getString("command"), "提示沿用升级页已有的 restart 消息通道");
        Assertions.assertNotNull(payload.getString("data"));
        Assertions.assertTrue(payload.getString("data").contains(CHANNEL_NOTICE_KEY),
            "前端提示必须说明已改用 HTTP 分片上传，实际：" + payload.getString("data"));
        Mockito.verify(client, Mockito.never()).send(Mockito.any(ByteBuffer.class));
    }

    @Test
    public void tunnelProxyWebSocketReportsNoBinaryFrames() {
        TunnelProxyWebSocket socket = new TunnelProxyWebSocket(null, null, null, 30);
        Assertions.assertFalse(socket.supportsBinaryFrames(),
            "隧道数据帧不带帧类型，二进制包体会被当文本丢弃，必须声明不支持二进制帧");
    }

    @Test
    public void directWebSocketKeepsWebSocketChannel() throws Exception {
        NodeUpdateHandler handler = newHandler();
        WebSocketSession session = newSession("channel-direct");
        MachineNodeModel node = newMachineNode("m-direct", "node-direct");
        IProxyWebSocket client = Mockito.mock(IProxyWebSocket.class);
        Mockito.when(client.supportsBinaryFrames()).thenReturn(true);

        Assertions.assertFalse(handler.selectUpgradeChannel(false, node, client, session),
            "直连 WS 支持二进制帧，必须保持原有 WS 升级通道");
        Mockito.verify(session, Mockito.never()).sendMessage(Mockito.any());
    }

    @Test
    public void httpProtocolUnchanged() throws Exception {
        NodeUpdateHandler handler = newHandler();
        WebSocketSession session = newSession("channel-http");
        MachineNodeModel node = newMachineNode("m-http", "node-http");
        IProxyWebSocket client = Mockito.mock(IProxyWebSocket.class);
        Mockito.when(client.supportsBinaryFrames()).thenReturn(false);

        Assertions.assertTrue(handler.selectUpgradeChannel(true, node, client, session),
            "前端已选 HTTP 通道时行为不变");
        Mockito.verify(session, Mockito.never()).sendMessage(Mockito.any());
    }

    @Test
    public void supportsBinaryFramesDefaultTrue() {
        IProxyWebSocket socket = new IProxyWebSocket() {
            @Override
            public void close() {
            }

            @Override
            public boolean connect() {
                return true;
            }

            @Override
            public boolean connectBlocking() {
                return true;
            }

            @Override
            public boolean connectBlocking(int seconds) {
                return true;
            }

            @Override
            public void send(String msg) {
            }

            @Override
            public void send(ByteBuffer bytes) {
            }

            @Override
            public void onMessage(Consumer<String> consumer) {
            }

            @Override
            public boolean isConnected() {
                return true;
            }

            @Override
            public String getCloseStatusMsg() {
                return null;
            }
        };
        Assertions.assertTrue(socket.supportsBinaryFrames(), "新增的 default 方法不能改变已有直连实现的行为");
    }

    @Test
    public void upgradeFailsWhenInfoVersionNotChanged() {
        // 节点重启完成、能连上，但 /info 上报的还是旧版本（升级包没落地）
        AgentUpgradeVerifier.Outcome outcome = AgentUpgradeVerifier.verify(infoData("2.11.15", "go"), "2.11.16");
        Assertions.assertFalse(outcome.isSuccess(), "版本没变不能判定升级成功");
        Assertions.assertNotNull(outcome.getMessage());
        Assertions.assertFalse(outcome.getMessage().isEmpty(), "失败必须带原因");
        // 对照：同一份 /info 只要版本对上就是成功，说明判据确实是版本而不是「能连上」
        Assertions.assertTrue(AgentUpgradeVerifier.verify(infoData("2.11.16", "go"), "2.11.16").isSuccess());
    }

    @Test
    public void upgradeSucceedsWhenInfoVersionMatches() {
        AgentUpgradeVerifier.Outcome outcome = AgentUpgradeVerifier.verify(infoData("v2.11.16", "go"), "2.11.16");
        Assertions.assertTrue(outcome.isSuccess(), "版本等于目标版本才算升级成功");
        Assertions.assertEquals("2.11.16", outcome.getVersion(), "版本号需要归一化 v 前缀");
    }

    @Test
    public void upgradeFailsWhenInfoUnavailable() {
        JsonMessage<Object> failed = new JsonMessage<>(500, "connect timed out");
        AgentUpgradeVerifier.Outcome outcome = AgentUpgradeVerifier.verify(failed, "2.11.16");
        Assertions.assertFalse(outcome.isSuccess(), "节点还没起来时不能判定成功");
        Assertions.assertEquals("connect timed out", outcome.getMessage());
    }

    @Test
    public void successThenRefreshVersionFailureSendsNoFailureMessage() throws Exception {
        NodeUpdateHandler handler = newHandler();
        WebSocketSession session = newSession("channel-success");
        IProxyWebSocket client = Mockito.mock(IProxyWebSocket.class);
        // 升级已经成功，但通道刚好断开：刷新版本时会抛错
        Mockito.doThrow(new IOException("tunnel websocket stream is closed")).when(client).send(Mockito.anyString());

        Assertions.assertDoesNotThrow(() -> handler.refreshVersionQuietly(client, "m-1"),
            "升级成功后刷新实时版本失败只能记日志，不能落成升级失败");
        Mockito.verify(client).send(Mockito.anyString());
        Mockito.verify(session, Mockito.never()).sendMessage(Mockito.any());
    }

    @Test
    public void successThenRefreshVersionSendsGetVersion() throws Exception {
        NodeUpdateHandler handler = newHandler();
        IProxyWebSocket client = Mockito.mock(IProxyWebSocket.class);

        handler.refreshVersionQuietly(client, "m-1");

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(client).send(captor.capture());
        Assertions.assertTrue(captor.getValue().contains("getVersion"), "成功后才刷新实时版本");
    }

    private static NodeUpdateHandler newHandler() {
        return new NodeUpdateHandler(Mockito.mock(MachineNodeServer.class),
            Mockito.mock(SystemParametersServer.class),
            Mockito.mock(NodeConfig.class),
            Mockito.mock(AgentPackageService.class),
            Mockito.mock(SystemConfig.class));
    }

    private static WebSocketSession newSession(String prefix) {
        WebSocketSession session = Mockito.mock(WebSocketSession.class);
        Mockito.when(session.getId()).thenReturn(prefix + "-" + System.nanoTime());
        Mockito.when(session.isOpen()).thenReturn(true);
        return session;
    }

    private static MachineNodeModel newMachineNode(String id, String name) {
        MachineNodeModel node = Mockito.mock(MachineNodeModel.class);
        Mockito.when(node.getId()).thenReturn(id);
        Mockito.when(node.getName()).thenReturn(name);
        return node;
    }

    private static JSONObject infoData(String version, String engine) {
        JSONObject manifest = new JSONObject();
        manifest.put("version", version);
        manifest.put("engine", engine);
        JSONObject data = new JSONObject();
        data.put("manifest", manifest);
        return data;
    }
}
