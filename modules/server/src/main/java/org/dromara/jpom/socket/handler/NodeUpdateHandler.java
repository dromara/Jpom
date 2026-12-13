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

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.io.unit.DataSize;
import cn.hutool.core.lang.Tuple;
import cn.hutool.core.map.SafeConcurrentHashMap;
import cn.hutool.core.thread.ThreadUtil;
import cn.hutool.core.util.StrUtil;
import cn.keepbx.jpom.Type;
import cn.keepbx.jpom.model.JsonMessage;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.JpomManifest;
import org.dromara.jpom.common.forward.NodeForward;
import org.dromara.jpom.common.forward.NodeUrl;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.common.i18n.I18nThreadUtil;
import org.dromara.jpom.common.update.AgentEngine;
import org.dromara.jpom.common.update.AgentPackageFormat;
import org.dromara.jpom.common.update.AgentPackageInfo;
import org.dromara.jpom.common.update.AgentPackageResolver;
import org.dromara.jpom.common.update.AgentUpgradeDiagnostics;
import org.dromara.jpom.common.update.AgentUpgradeVerifier;
import org.dromara.jpom.common.update.PackageCheckResult;
import org.dromara.jpom.configuration.NodeConfig;
import org.dromara.jpom.configuration.SystemConfig;
import org.dromara.jpom.func.assets.model.MachineNodeModel;
import org.dromara.jpom.func.assets.server.MachineNodeServer;
import org.dromara.jpom.model.AgentFileModel;
import org.dromara.jpom.model.UploadFileModel;
import org.dromara.jpom.model.WebSocketMessageModel;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.permission.SystemPermission;
import org.dromara.jpom.service.system.AgentPackageService;
import org.dromara.jpom.service.system.SystemParametersServer;
import org.dromara.jpom.socket.BaseProxyHandler;
import org.dromara.jpom.socket.ConsoleCommandOp;
import org.dromara.jpom.transport.*;
import org.springframework.web.socket.WebSocketSession;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentMap;

/**
 * 节点管理控制器
 *
 * <p>在线升级时会先探测节点运行引擎（Agent /info manifest.engine）：Java 节点继续使用
 * 系统参数 AgentFileModel.ID 中上传的 Java 升级包；Go 节点使用 Go 升级容器
 * （agent-go-&lt;version&gt;-upgrade.jar，来源为上传包或下载中心自动下载），
 * 上传链路复用 /system/upload-jar-sharding* 与 /node_update。</p>
 *
 * @author lf
 */
@SystemPermission(superUser = true)
@Feature(cls = ClassFeature.UPGRADE_NODE_LIST, method = MethodFeature.EXECUTE)
@Slf4j
public class NodeUpdateHandler extends BaseProxyHandler {

    /**
     * 浏览器会话 id -> (节点 id -> 节点侧 WS 代理)。
     * <p>必须按会话隔离：代理的回调闭包绑定了建立它时的浏览器 {@link WebSocketSession}，按节点 id 全局缓存会让
     * 刷新/重连后的新会话永远收不到节点回包（回包被投递到已关闭的旧会话，日志表现为
     * “The session has been closed and messages cannot be sent”，在线升级页的实时版本/引擎/平台/打包时间/运行时间
     * 因此长期为空）。</p>
     */
    private final ConcurrentMap<String, ConcurrentMap<String, IProxyWebSocket>> sessionClientMap = new SafeConcurrentHashMap<>();

    private static final int CHECK_COUNT = 120;

    /**
     * 初始等待时间
     */
    private static final int INIT_WAIT = 10 * 1000;

    private final SystemParametersServer systemParametersServer;
    private final MachineNodeServer machineNodeServer;
    private final NodeConfig nodeConfig;
    private final AgentPackageService agentPackageService;
    private final SystemConfig systemConfig;

    public NodeUpdateHandler(MachineNodeServer machineNodeServer,
                             SystemParametersServer systemParametersServer,
                             NodeConfig nodeConfig,
                             AgentPackageService agentPackageService,
                             SystemConfig systemConfig) {
        super(null);
        this.machineNodeServer = machineNodeServer;
        this.systemParametersServer = systemParametersServer;
        this.nodeConfig = nodeConfig;
        this.agentPackageService = agentPackageService;
        this.systemConfig = systemConfig;
    }

    @Override
    protected void init(WebSocketSession session, Map<String, Object> attributes) throws Exception {
        super.init(session, attributes);

    }

    @Override
    protected Object[] getParameters(Map<String, Object> attributes) {
        return new Object[]{};
    }

    @Override
    protected void showHelloMsg(Map<String, Object> attributes, WebSocketSession session) {

    }

    /**
     * 获取当前浏览器会话持有的节点代理容器（按会话隔离，多个标签页互不影响）
     *
     * @param session 浏览器会话
     * @return 节点 id -> 节点代理
     */
    private ConcurrentMap<String, IProxyWebSocket> clientMap(WebSocketSession session) {
        return sessionClientMap.computeIfAbsent(session.getId(), key -> new SafeConcurrentHashMap<>());
    }

    /**
     * 释放一个浏览器会话持有的全部节点代理（只影响当前会话）
     *
     * @param sessionId 浏览器会话 id
     */
    private void releaseSession(String sessionId) {
        ConcurrentMap<String, IProxyWebSocket> proxyMap = sessionClientMap.remove(sessionId);
        if (proxyMap == null) {
            return;
        }
        proxyMap.values().forEach(proxy -> {
            try {
                proxy.close();
            } catch (Exception e) {
                log.error(I18nMessageUtil.get("i18n.close_connection_exception.c855"), e);
            }
        });
    }

    private void pullNodeList(WebSocketSession session, String ids) {
        List<String> split = StrUtil.split(ids, StrUtil.COMMA);
        List<MachineNodeModel> nodeModelList = machineNodeServer.listById(split);
        if (CollUtil.isEmpty(nodeModelList)) {
            this.onError(session, I18nMessageUtil.get("i18n.node_info_not_found.2c8c") + ids);
            return;
        }
        ConcurrentMap<String, IProxyWebSocket> clientMap = this.clientMap(session);
        for (MachineNodeModel model : nodeModelList) {
            // 连接节点（连接可能阻塞，放到线程池；回包通过代理回调投递给当前会话）
            I18nThreadUtil.execute(() -> this.pullVersion(clientMap, session, model));
        }
    }

    /**
     * 建立（或复用）当前会话到节点的 WS 代理，并向节点请求一次实时信息（manifest：引擎/平台/版本/打包时间/运行时间）
     *
     * @param clientMap 当前会话的节点代理容器
     * @param session   浏览器会话
     * @param model     机器节点
     */
    private void pullVersion(ConcurrentMap<String, IProxyWebSocket> clientMap, WebSocketSession session, MachineNodeModel model) {
        IProxyWebSocket nodeClient;
        try {
            nodeClient = clientMap.compute(model.getId(), (key, exist) -> {
                if (exist != null && exist.isConnected()) {
                    return exist;
                }
                if (exist != null) {
                    // 已断开（节点重启/隧道重建）：先关闭再重建，避免把后续消息写进死连接
                    try {
                        exist.close();
                    } catch (Exception e) {
                        log.debug(I18nMessageUtil.get("i18n.close_connection_exception.c855"), e.getMessage());
                    }
                }
                INodeInfo nodeInfo = NodeForward.coverNodeInfo(model);
                IUrlItem urlItem = NodeForward.parseUrlItem(model, StrUtil.EMPTY, NodeUrl.NodeUpdate, DataContentType.FORM_URLENCODED);
                IProxyWebSocket proxySession = TransportServerFactory.get().websocket(nodeInfo, urlItem);
                // 回调闭包绑定当前浏览器会话：容器已按会话隔离，不会串到其它标签页
                proxySession.onMessage(msg -> sendMsg(session, msg));
                return proxySession;
            });
        } catch (Exception e) {
            log.error(I18nMessageUtil.get("i18n.create_plugin_endpoint_connection_failure.30f8"), model.getName(), e.getMessage(), e);
            this.onError(session, StrUtil.format(I18nMessageUtil.get("i18n.node_live_channel_failed.4f1d"), model.getName(), StrUtil.toStringOrNull(e.getMessage())), model.getId());
            return;
        }
        try {
            if (!nodeClient.isConnected() && !nodeClient.connectBlocking()) {
                clientMap.remove(model.getId(), nodeClient);
                String closeStatusMsg = StrUtil.emptyToDefault(nodeClient.getCloseStatusMsg(), I18nMessageUtil.get("i18n.node_connection_lost.b6c7"));
                log.error(I18nMessageUtil.get("i18n.create_plugin_endpoint_connection_failure.30f8"), model.getName(), closeStatusMsg);
                this.onError(session, StrUtil.format(I18nMessageUtil.get("i18n.node_live_channel_failed.4f1d"), model.getName(), closeStatusMsg), model.getId());
                return;
            }
            WebSocketMessageModel command = new WebSocketMessageModel("getVersion", model.getId());
            nodeClient.send(command.toString());
        } catch (Exception e) {
            clientMap.remove(model.getId(), nodeClient);
            log.error(I18nMessageUtil.get("i18n.create_plugin_endpoint_connection_failure.30f8"), model.getName(), e.getMessage(), e);
            this.onError(session, StrUtil.format(I18nMessageUtil.get("i18n.node_live_channel_failed.4f1d"), model.getName(), StrUtil.toStringOrNull(e.getMessage())), model.getId());
        }
    }

    @Override
    public void destroy(WebSocketSession session) {
        // 只清理当前会话的节点代理：清空全部会连带断开其它标签页/页面的实时信息通道
        this.releaseSession(session.getId());
        //
        super.destroy(session);
    }

    @Override
    protected String handleTextMessage(Map<String, Object> attributes, WebSocketSession session, JSONObject json, ConsoleCommandOp consoleCommandOp) throws IOException {
        WebSocketMessageModel model = WebSocketMessageModel.getInstance(json.toString());
        String command = model.getCommand();
        switch (command) {
            case "getAgentVersion":
                model.setData(getAgentVersion());
                break;
            case "updateNode":
                super.logOpt(this.getClass(), attributes, json);
                updateNode(model, session);
                break;
            case "heart":
                ConcurrentMap<String, IProxyWebSocket> heartbeatMap = this.sessionClientMap.get(session.getId());
                if (heartbeatMap != null) {
                    for (Map.Entry<String, IProxyWebSocket> entry : heartbeatMap.entrySet()) {
                        String key = entry.getKey();
                        IProxyWebSocket iProxyWebSocket = entry.getValue();
                        try {
                            iProxyWebSocket.send(model.toString());
                        } catch (Exception e) {
                            // 连接已断开：移除该代理，下一次 getNodeList 会重建，避免心跳一直写死连接
                            heartbeatMap.remove(key, iProxyWebSocket);
                            log.warn(I18nMessageUtil.get("i18n.heartbeat_message_forwarding_failed.89cc"), key, e.getMessage());
                        }
                    }
                }
                break;
            default: {
                if (StrUtil.startWith(command, "getNodeList:")) {
                    String ids = StrUtil.removePrefix(command, "getNodeList:");
                    if (StrUtil.isNotEmpty(ids)) {
                        pullNodeList(session, ids);
                    }
                }
            }
            break;
        }
        if (model.getData() != null) {
            return model.toString();
        }
        return null;
    }

    private void onError(WebSocketSession session, String msg) {
        this.onError(session, msg, StrUtil.EMPTY);
    }

    private void onError(WebSocketSession session, String msg, String nodeId) {
        WebSocketMessageModel error = new WebSocketMessageModel("onError", nodeId);
        error.setData(msg);
        this.sendMsg(error, session);
    }

    /**
     * 更新节点
     *
     * @param model 参数
     */
    private void updateNode(WebSocketMessageModel model, WebSocketSession session) {
        JSONObject params = (JSONObject) model.getParams();
        JSONArray ids = params.getJSONArray("ids");
        if (CollUtil.isEmpty(ids)) {
            return;
        }
        String protocol = params.getString("protocol");
        boolean http = StrUtil.equalsIgnoreCase(protocol, "http");
        try {
            // Java 节点升级包保持原有来源（AgentFileModel.ID），Go 节点使用独立的 Go 升级包
            AgentFileModel javaPackage = agentPackageService.get(AgentEngine.JAVA);
            // 兼容旧数据：早期手工上传的 Go 容器可能仍保存在 AgentFileModel.ID 中
            AgentFileModel legacyGoPackage = null;
            if (javaPackage != null && AgentPackageResolver.isGoContainer(FileUtil.file(javaPackage.getSavePath()))) {
                legacyGoPackage = javaPackage;
                javaPackage = null;
            }
            // Go 升级包在节点维度按平台选择/自动下载，这里不能提前判定为不存在
            final AgentFileModel javaPackageFinal = javaPackage;
            final AgentFileModel legacyGoPackageFinal = legacyGoPackage;
            for (int i = 0; i < ids.size(); i++) {
                String id = ids.getString(i);
                MachineNodeModel node = machineNodeServer.getByKey(id);
                if (node == null) {
                    this.onError(session, I18nMessageUtil.get("i18n.no_node_specified.fa3d") + id);
                    continue;
                }
                I18nThreadUtil.execute(() -> this.updateNodeItem(id, node, session, javaPackageFinal, legacyGoPackageFinal, http));
            }
        } catch (Exception e) {
            log.error(I18nMessageUtil.get("i18n.upgrade_failure.4ae2"), e);
            this.onError(session, I18nMessageUtil.get("i18n.upgrade_failure_with_colon.59f1") + e.getMessage());
        }
    }

    /**
     * 升级后重连失败的提示：等待时长 + 最后错误 + 启停脚本命令（按引擎区分）
     * <p>升级只保证「新二进制装上并重启一次」，插件端进程是否存活、端口是否在听、
     * 部署侧是否有 supervisor 兜底都由节点侧决定，所以这里必须给可执行动作，而不是只回「重连失败」。</p>
     *
     * @param engine    节点引擎
     * @param node      节点
     * @param startAt   开始等待重连的时间戳
     * @param lastError 最后一次连接错误
     * @return 提示文案
     */
    private String reconnectFailureHint(AgentEngine engine, MachineNodeModel node, long startAt, String lastError) {
        long waitedSeconds = Math.max(0L, (System.currentTimeMillis() - startAt) / 1000L);
        log.error(I18nMessageUtil.get("i18n.reconnect_plugin_failure_after_upgrade.73e3") + node.getName() + " waited=" + waitedSeconds + "s", lastError);
        return AgentUpgradeDiagnostics.reconnectFailure(engine, node.getName(), waitedSeconds, lastError);
    }

    /**
     * 选择升级通道：WS 升级包体是二进制帧，通道不支持二进制帧时必须降级到 HTTP 分片上传
     *
     * <p>隧道（反向）通道的数据帧不带类型，服务端 {@code send(String)} 与 {@code send(ByteBuffer)}
     * 写进的是同一种数据帧，二进制包体会被插件端当文本丢弃，WS 升级 100% 失败。这里按通道<b>能力</b>
     * 判定并降级到 HTTP 分片上传，隧道/WS 协议与 HTTP 通道、直连 WS 的行为都不变。</p>
     *
     * @param http    前端是否已选择 HTTP 通道
     * @param node    节点
     * @param client  节点 WS 代理（HTTP 通道下也可能存在，仅用于状态回显）
     * @param session 浏览器会话（降级时给一条可读提示）
     * @return true 走 HTTP 分片上传
     */
    boolean selectUpgradeChannel(boolean http, MachineNodeModel node, IProxyWebSocket client, WebSocketSession session) {
        if (http) {
            return true;
        }
        if (client == null || client.supportsBinaryFrames()) {
            return false;
        }
        String notice = I18nMessageUtil.get("i18n.upgrade_channel_binary_frame_unsupported.6b2f");
        log.warn("{}{}", node == null ? StrUtil.EMPTY : node.getName() + " ", notice);
        WebSocketMessageModel channelMessage = new WebSocketMessageModel("restart", node == null ? null : node.getId());
        channelMessage.setData(notice);
        this.sendMsg(channelMessage, session);
        return true;
    }

    /**
     * 探测升级结果：请求节点 {@code /info}，版本等于目标版本才算成功
     *
     * @param node          节点
     * @param nodeId        节点 id
     * @param expectVersion 目标版本（升级包版本）
     * @return 判定结果；请求异常按「还没起来」处理，由调用方继续重试
     */
    private AgentUpgradeVerifier.Outcome probeUpgradeResult(MachineNodeModel node, String nodeId, String expectVersion) {
        try {
            JsonMessage<Object> infoMessage = NodeForward.request(node, StrUtil.EMPTY, NodeUrl.Info, "nodeId", nodeId);
            return AgentUpgradeVerifier.verify(infoMessage, expectVersion);
        } catch (Exception e) {
            log.debug(I18nMessageUtil.get("i18n.node_connection_failed.8497"), nodeId, e.getMessage());
            return AgentUpgradeVerifier.Outcome.failed(StrUtil.toStringOrNull(e.getMessage()));
        }
    }

    /**
     * 升级成功后刷新节点实时版本（只记日志，不影响已经确认的升级结果）
     *
     * <p>此前这条 {@code getVersion} 写在升级成功分支里，通道刚好断开时 send 抛错会落到外层 catch，
     * 再发一条「升级失败」，页面同时出现成功与失败两条消息。</p>
     *
     * @param client 节点 WS 代理
     * @param nodeId 节点 id
     */
    void refreshVersionQuietly(IProxyWebSocket client, String nodeId) {
        try {
            WebSocketMessageModel command = new WebSocketMessageModel("getVersion", nodeId);
            client.send(command.toString());
        } catch (Exception e) {
            log.warn(I18nMessageUtil.get("i18n.node_live_channel_failed.4f1d"), nodeId, StrUtil.toStringOrNull(e.getMessage()));
        }
    }

    private boolean updateNodeItemHttp(MachineNodeModel machineNodeModel, WebSocketSession session, AgentFileModel agentFileModel, AgentEngine engine) throws IOException {
        File file = FileUtil.file(agentFileModel.getSavePath());

        JsonMessage<String> message = NodeForward.requestSharding(machineNodeModel, NodeUrl.SystemUploadJar, new JSONObject(),
            file,
            jsonObject -> NodeForward.request(machineNodeModel, NodeUrl.SystemUploadJarMerge, jsonObject),
            (total, progressSize) -> {
                UploadFileModel uploadFileModel = new UploadFileModel();
                uploadFileModel.setSize(total);
                uploadFileModel.setCompleteSize(progressSize);
                uploadFileModel.setId(machineNodeModel.getId());
                uploadFileModel.setVersion(agentFileModel.getVersion());
                // 更新进度
                WebSocketMessageModel model = new WebSocketMessageModel("updateNode", machineNodeModel.getId());
                model.setData(uploadFileModel);
                NodeUpdateHandler.this.sendMsg(model, session);
            });
        String id = machineNodeModel.getId();
        WebSocketMessageModel callbackRestartMessage = new WebSocketMessageModel("restart", id);
        callbackRestartMessage.setData(message.getMsg());
        this.sendMsg(callbackRestartMessage, session);
        if (!message.success()) {
            return false;
        }
        // 先等待一会，太快可能还没重启
        long startAt = System.currentTimeMillis();
        String lastError = StrUtil.EMPTY;
        String expectVersion = agentFileModel.getVersion();
        ThreadUtil.sleep(INIT_WAIT);
        int retryCount = 0;
        try {
            while (retryCount <= CHECK_COUNT) {
                ++retryCount;
                // 能连上不等于升级成功：必须等节点 /info 上报的版本变成目标版本
                AgentUpgradeVerifier.Outcome outcome = this.probeUpgradeResult(machineNodeModel, id, expectVersion);
                if (outcome.isSuccess()) {
                    this.sendMsg(callbackRestartMessage.setData(I18nMessageUtil.get("i18n.restart_completed.42b8")), session);
                    return true;
                }
                lastError = outcome.getMessage();
                ThreadUtil.sleep(1000L);
            }
            // 重连超时：给出等待时长、最后错误与可执行的恢复动作（此前只有一句「重连失败」）
            this.sendMsg(callbackRestartMessage.setData(this.reconnectFailureHint(engine, machineNodeModel, startAt, lastError)), session);
        } catch (Exception e) {
            log.error(I18nMessageUtil.get("i18n.reconnect_plugin_failure_after_upgrade.73e3") + id, e);
            this.sendMsg(callbackRestartMessage.setData(this.reconnectFailureHint(engine, machineNodeModel, startAt, e.getMessage())), session);
        }
        return false;
    }

    private boolean updateNodeItemWebSocket(IProxyWebSocket client, MachineNodeModel machineNodeModel, WebSocketSession session, AgentFileModel agentFileModel, AgentEngine engine) throws IOException {
        String id = machineNodeModel.getId();
        // 发送文件信息
        WebSocketMessageModel webSocketMessageModel = new WebSocketMessageModel("upload", id);
        webSocketMessageModel.setNodeId(id);
        webSocketMessageModel.setParams(agentFileModel);
        client.send(webSocketMessageModel.toString());
        //
        try (FileInputStream fis = new FileInputStream(agentFileModel.getSavePath())) {
            // 发送文件内容
            int len;
            int fileSliceSize = nodeConfig.getUploadFileSliceSize();
            byte[] buffer = new byte[(int) DataSize.ofMegabytes(fileSliceSize).toBytes()];
            while ((len = fis.read(buffer)) > 0) {
                client.send(ByteBuffer.wrap(buffer, 0, len));
            }
        }
        WebSocketMessageModel restartMessage = new WebSocketMessageModel("restart", id);
        client.send(restartMessage.toString());
        // 先等待一会，太快可能还没重启
        long startAt = System.currentTimeMillis();
        String lastError = client.getCloseStatusMsg();
        String expectVersion = agentFileModel.getVersion();
        ThreadUtil.sleep(INIT_WAIT);
        // 重启后先重连通道，再用节点 /info 上报的版本确认升级结果（能连上不等于升级成功）
        int retryCount = 0;
        try {
            while (retryCount <= CHECK_COUNT) {
                try {
                    if (client.reconnect()) {
                        AgentUpgradeVerifier.Outcome outcome = this.probeUpgradeResult(machineNodeModel, id, expectVersion);
                        if (outcome.isSuccess()) {
                            this.sendMsg(restartMessage.setData(I18nMessageUtil.get("i18n.restart_completed.42b8")), session);
                            return true;
                        }
                        lastError = outcome.getMessage();
                    } else {
                        lastError = StrUtil.emptyToDefault(client.getCloseStatusMsg(), lastError);
                    }
                } catch (Exception e) {
                    lastError = e.getMessage();
                    log.debug(I18nMessageUtil.get("i18n.node_connection_failed.8497"), id, e.getMessage());
                }
                ThreadUtil.sleep(1000L);
                ++retryCount;
            }
            // 重连超时：给出等待时长、最后错误与可执行的恢复动作（此前只有一句「重连失败」）
            this.sendMsg(restartMessage.setData(this.reconnectFailureHint(engine, machineNodeModel, startAt, lastError)), session);
        } catch (Exception e) {
            log.error(I18nMessageUtil.get("i18n.reconnect_plugin_failure_after_upgrade.73e3") + id, e);
            this.sendMsg(restartMessage.setData(this.reconnectFailureHint(engine, machineNodeModel, startAt, e.getMessage())), session);
        }
        return false;
    }

    private void updateNodeItem(String id, MachineNodeModel node, WebSocketSession session, AgentFileModel javaPackage, AgentFileModel goPackage, boolean http) {
        try {
            IProxyWebSocket client = this.clientMap(session).get(node.getId());
            if (client == null) {
                this.onError(session, I18nMessageUtil.get("i18n.plugin_not_initialized.3ea9"), id);
                return;
            }
            if (!client.isConnected() && !client.reconnectBlocking()) {
                this.onError(session, StrUtil.format(I18nMessageUtil.get("i18n.node_live_channel_failed.4f1d"), node.getName(),
                    StrUtil.emptyToDefault(client.getCloseStatusMsg(), I18nMessageUtil.get("i18n.node_connection_lost.b6c7"))), id);
                return;
            }
            // 探测节点运行引擎、当前版本与运行平台（engine=go 时使用 Go 升级容器）
            AgentEngine engine;
            String nodeVersion;
            String nodeTimeStamp;
            String nodePlatform = null;
            try {
                JsonMessage<Object> infoMessage = NodeForward.request(node, StrUtil.EMPTY, NodeUrl.Info, "nodeId", id);
                if (!infoMessage.success()) {
                    this.onError(session, I18nMessageUtil.get("i18n.node_connection_failure.896d") + infoMessage.getMsg(), id);
                    return;
                }
                JSONObject infoData = JSONObject.from(infoMessage.getData());
                engine = AgentPackageResolver.resolveEngine(infoData);
                nodeVersion = AgentPackageResolver.resolveVersion(infoData);
                nodeTimeStamp = AgentPackageResolver.resolveTimeStamp(infoData);
                if (engine == AgentEngine.GO) {
                    nodePlatform = AgentPackageResolver.resolvePlatform(infoData);
                    if (StrUtil.isBlank(nodePlatform) && AgentPackageResolver.hasPlatformInfo(infoData)) {
                        // 节点上报了平台字段但无法识别（非法 platform/未知 osName）：拒绝自动升级，提示手动上传
                        JSONObject manifest = AgentPackageResolver.manifest(infoData);
                        String osName = manifest == null ? StrUtil.EMPTY : StrUtil.nullToEmpty(manifest.getString("osName"));
                        String arch = manifest == null ? StrUtil.EMPTY : StrUtil.nullToEmpty(manifest.getString("arch"));
                        this.onError(session, StrUtil.format(I18nMessageUtil.get("i18n.agent_package_platform_unknown.37a6"), osName, arch), id);
                        return;
                    }
                }
            } catch (Exception e) {
                log.error(I18nMessageUtil.get("i18n.node_connection_failed.8497"), id, e.getMessage());
                this.onError(session, I18nMessageUtil.get("i18n.node_connection_failure.896d") + e.getMessage(), id);
                return;
            }
            AgentFileModel packageModel;
            try {
                packageModel = this.selectPackageForNode(engine, nodePlatform, nodeVersion, nodeTimeStamp, javaPackage, goPackage);
            } catch (PackageSelectionException e) {
                this.onError(session, e.getMessage(), id);
                return;
            }
            // 旧格式升级容器仍可用，但给一条弃用提示（只记日志，不阻断本次升级）
            this.warnDeprecatedPackage(node, engine, packageModel);
            boolean useHttp = this.selectUpgradeChannel(http, node, client, session);
            boolean result = useHttp
                ? this.updateNodeItemHttp(node, session, packageModel, engine)
                : this.updateNodeItemWebSocket(client, node, session, packageModel, engine);
            if (result) {
                // 升级结果已由 /info 版本比对确认，这里只是刷新页面上的实时版本，失败不能反判成升级失败
                this.refreshVersionQuietly(client, node.getId());
            }
        } catch (Exception e) {
            log.error("{}{}", I18nMessageUtil.get("i18n.upgrade_failure_with_colon.59f1"), id, e);
            this.onError(session, I18nMessageUtil.get("i18n.node_upgrade_failed.4493") + e.getMessage(), id);
        }
    }

    /**
     * 为节点选择升级包
     *
     * <p>Java 节点：保持原有行为，只用 AgentFileModel.ID 中上传的 Java 包（仅额外拦截引擎不匹配）。
     * Go 节点：按节点平台选择本地 Go 升级容器（同版本但不同平台的包不会被误用），本地包不存在/
     * 平台不匹配/版本不适用时从下载中心按平台自动下载官方 Go 容器；旧版节点未上报平台时按
     * linux/amd64 legacy 处理（仅允许 linux/amd64 包，并给出明确提示）。</p>
     *
     * @param engine       节点引擎
     * @param nodePlatform 节点平台（os/arch，null 表示旧版节点未上报）
     * @param nodeVersion  节点当前版本
     * @param nodeTimeStamp 节点当前运行包的打包时间（与 {@code nodeVersion} 一起判断「同版本包」）
     * @param javaPackage  Java 升级包
     * @param goPackage    兼容旧数据：早期保存到 Java 槽位的 Go 升级包
     * @return 选中的升级包
     */
    private AgentFileModel selectPackageForNode(AgentEngine engine, String nodePlatform, String nodeVersion,
                                                String nodeTimeStamp, AgentFileModel javaPackage, AgentFileModel goPackage) {
        if (engine == AgentEngine.JAVA) {
            String error = this.verifyPackage(javaPackage, engine, null, nodeVersion);
            if (error != null) {
                throw new PackageSelectionException(error);
            }
            // 服务端预检：本地 Java 包与节点运行版本/打包时间一致时，插件端会回「新包和正在运行的包一致」，
            // 这里直接给可操作提示（前端也按同一条件禁用更新，但不能只靠前端）
            String sameVersion = this.sameAsRunningPackage(javaPackage, nodeVersion, nodeTimeStamp);
            if (sameVersion != null) {
                throw new PackageSelectionException(sameVersion);
            }
            return javaPackage;
        }
        String effectivePlatform = AgentPackageResolver.normalizePlatform(nodePlatform);
        boolean legacyNode = StrUtil.isBlank(effectivePlatform);
        if (legacyNode) {
            // 旧版 Go 节点未上报平台：仅允许 linux/amd64（legacy）
            effectivePlatform = AgentPackageResolver.DEFAULT_PLATFORM;
            log.warn(I18nMessageUtil.get("i18n.agent_package_platform_legacy.229d"));
        }
        // 本地 Go 升级包优先：按节点平台匹配（多架构缓存按平台区分）
        AgentFileModel localPackage = agentPackageService.get(AgentEngine.GO, effectivePlatform);
        String localError = null;
        if (localPackage != null) {
            localError = this.verifyPackage(localPackage, engine, effectivePlatform, nodeVersion);
            if (localError == null) {
                return localPackage;
            }
        }
        // 兼容旧数据：早期手工上传的 Go 容器可能仍保存在 Java 槽位，按平台校验后使用
        if (goPackage != null) {
            String legacyError = this.verifyPackage(goPackage, engine, effectivePlatform, nodeVersion);
            if (legacyError == null) {
                return goPackage;
            }
            if (localError == null) {
                localError = legacyError;
            }
        }
        // 本地包不存在或版本/平台不适用时，尝试从下载中心按平台下载官方 Go 升级容器
        try {
            AgentFileModel remotePackage = agentPackageService.downloadGoPackage(effectivePlatform);
            String remoteError = this.verifyPackage(remotePackage, engine, effectivePlatform, nodeVersion);
            if (remoteError != null) {
                throw new PackageSelectionException(remoteError);
            }
            return remotePackage;
        } catch (PackageSelectionException e) {
            throw e;
        } catch (Exception e) {
            if (localError != null) {
                throw new PackageSelectionException(localError);
            }
            String message = legacyNode
                ? I18nMessageUtil.get("i18n.agent_package_platform_legacy.229d")
                : StrUtil.format(I18nMessageUtil.get("i18n.go_agent_package_not_found.e47b"), "<version>");
            throw new PackageSelectionException(message + "：" + e.getMessage());
        }
    }

    /**
     * 校验升级包（先按旧逻辑 checkJpomJar，再做引擎/平台/版本兼容校验）
     *
     * @param packageModel 升级包
     * @param engine       节点引擎
     * @param nodePlatform 节点平台（Go 节点使用；Java 节点忽略）
     * @param nodeVersion  节点当前版本
     * @return null 表示通过，否则为错误文案
     */
    private String verifyPackage(AgentFileModel packageModel, AgentEngine engine, String nodePlatform, String nodeVersion) {
        if (packageModel == null || StrUtil.isBlank(packageModel.getSavePath()) || !FileUtil.exist(packageModel.getSavePath())) {
            return I18nMessageUtil.get("i18n.agent_jar_not_exist.28ac");
        }
        File file = FileUtil.file(packageModel.getSavePath());
        AgentPackageInfo packageInfo;
        try {
            packageInfo = AgentPackageResolver.inspectPackage(file);
        } catch (IOException e) {
            return I18nMessageUtil.get("i18n.agent_jar_damaged.74a8") + e.getMessage();
        }
        if (engine == AgentEngine.GO) {
            // Go 节点：升级包必须是 Go 插件端包。两种载体都接受——tar.gz 发布包（新格式，元信息在
            // 可执行文件 trailer）与旧格式升级容器（容器内 go-agent/agent.json，2.x 可用、3.0 移除）
            if (!packageInfo.isGoAgentPackage()) {
                return this.buildCheckMessage(PackageCheckResult.ENGINE_MISMATCH, packageInfo, engine, nodePlatform, nodeVersion);
            }
            PackageCheckResult result = AgentPackageResolver.verify(packageInfo, engine, nodePlatform, nodeVersion, systemConfig.isAllowedDowngrade());
            if (result != PackageCheckResult.OK) {
                return this.buildCheckMessage(result, packageInfo, engine, nodePlatform, nodeVersion);
            }
            if (packageInfo.isGoPackage()) {
                // tar.gz：布局与 trailer 已在解析阶段校验，这里再确认包内平台与节点平台一致
                String packageError = AgentPackageResolver.validateGoPackage(file, nodePlatform);
                if (packageError != null) {
                    return StrUtil.format(I18nMessageUtil.get("i18n.invalid_go_agent_upgrade_package.9c3e"), packageError);
                }
                return null;
            }
            // 旧格式容器：平台已匹配时要求容器内存在该平台的可执行文件；legacy 容器（未声明 platform）保持旧结构校验
            String containerError = StrUtil.isBlank(AgentPackageResolver.normalizePlatform(packageInfo.getPlatform()))
                ? AgentPackageResolver.validateGoContainer(file)
                : AgentPackageResolver.validateGoContainer(file, nodePlatform);
            if (containerError != null) {
                return StrUtil.format(I18nMessageUtil.get("i18n.invalid_go_agent_upgrade_container.0755"), containerError);
            }
            return null;
        }
        // Java 节点保持原有行为；额外拦截误上传的 Go 包（tar.gz 或旧容器），避免 Java Agent 安装成坏包
        if (packageInfo.isGoAgentPackage()) {
            return this.buildCheckMessage(PackageCheckResult.ENGINE_MISMATCH, packageInfo, engine, nodePlatform, nodeVersion);
        }
        JsonMessage<Tuple> error = JpomManifest.checkJpomJar(file.getAbsolutePath(), Type.Agent, false);
        if (!error.success()) {
            return I18nMessageUtil.get("i18n.agent_jar_damaged.74a8") + error.getMsg();
        }
        return null;
    }


    /**
     * 选到旧格式升级容器时写一条弃用提示（不阻断升级）
     *
     * <p>2.x 继续支持 {@code agent-go-<version>-upgrade-<os>-<arch>.jar}，但新包已经改为
     * tar.gz 发布包兼升级包（元信息在二进制 trailer）。这里只提示，避免用户在不知情的情况下
     * 继续复用旧容器；3.0 会移除该分支（DEPRECATED-REMOVAL-3.0）。</p>
     *
     * @param node         机器节点
     * @param engine       节点引擎
     * @param packageModel 选中的升级包
     */
    private void warnDeprecatedPackage(MachineNodeModel node, AgentEngine engine, AgentFileModel packageModel) {
        if (engine != AgentEngine.GO || packageModel == null || StrUtil.isBlank(packageModel.getSavePath())) {
            return;
        }
        // 载体按文件头判定（不看后缀）：zip 即旧格式升级容器
        if (AgentPackageFormat.detect(FileUtil.file(packageModel.getSavePath())) != AgentPackageFormat.ZIP) {
            return;
        }
        log.warn("{}", StrUtil.format(I18nMessageUtil.get("i18n.agent_package_legacy_container_deprecated.6a1f"),
            node.getName(), packageModel.getName()));
    }

    /**
     * 校验本地升级包是否与节点运行中的包完全一致（版本 + 打包时间）
     *
     * <p>Java 节点此前把「同版本包」原样推给插件端，由插件端回「新包和正在运行的包一致」，
     * 页面只看到这一句、不知道要先换包。这里在服务端给出可操作提示（前端也按同一条件禁用，但不能只靠前端）。</p>
     *
     * @param packageModel  本地升级包
     * @param nodeVersion   节点当前版本
     * @param nodeTimeStamp 节点当前运行包的打包时间
     * @return null 表示可以升级，否则为可操作提示
     */
    private String sameAsRunningPackage(AgentFileModel packageModel, String nodeVersion, String nodeTimeStamp) {
        if (packageModel == null || StrUtil.isBlank(packageModel.getSavePath())) {
            return null;
        }
        try {
            AgentPackageInfo packageInfo = AgentPackageResolver.inspectPackage(FileUtil.file(packageModel.getSavePath()));
            String packageVersion = AgentPackageResolver.normalizeVersion(packageInfo.getVersion());
            String runningVersion = AgentPackageResolver.normalizeVersion(nodeVersion);
            if (StrUtil.isBlank(packageVersion) || StrUtil.isBlank(runningVersion)) {
                return null;
            }
            boolean sameVersion = StrUtil.equals(runningVersion, packageVersion);
            // 旧版插件端未上报打包时间时只按版本判断（与插件端 checkJpomJar 的语义保持一致）
            boolean sameTimeStamp = StrUtil.isBlank(nodeTimeStamp) || StrUtil.equals(packageInfo.getTimeStamp(), nodeTimeStamp);
            if (sameVersion && sameTimeStamp) {
                return StrUtil.format(I18nMessageUtil.get("i18n.agent_package_java_same_as_running.e5c8"), packageVersion);
            }
        } catch (Exception e) {
            log.warn("{} {}", I18nMessageUtil.get("i18n.parse_jar.a26e"), e.getMessage());
        }
        return null;
    }

    private String buildCheckMessage(PackageCheckResult result, AgentPackageInfo packageInfo, AgentEngine engine, String nodePlatform, String nodeVersion) {
        switch (result) {
            case OK:
                return null;
            case ENGINE_MISMATCH:
                return StrUtil.format(I18nMessageUtil.get("i18n.agent_package_engine_mismatch.6325"),
                    engine.getDisplay(), packageInfo.getEngine().getDisplay());
            case PLATFORM_MISMATCH: {
                String nodePlatformDisplay = StrUtil.blankToDefault(AgentPackageResolver.normalizePlatform(nodePlatform),
                    AgentPackageResolver.DEFAULT_PLATFORM);
                String packagePlatformDisplay = StrUtil.blankToDefault(AgentPackageResolver.normalizePlatform(packageInfo.getPlatform()), "legacy");
                String message = StrUtil.format(I18nMessageUtil.get("i18n.agent_package_platform_mismatch.a42e"),
                    nodePlatformDisplay, packagePlatformDisplay);
                if (StrUtil.isBlank(nodePlatform)) {
                    // 旧版节点未上报平台：补充 legacy 限制提示
                    message = I18nMessageUtil.get("i18n.agent_package_platform_legacy.229d") + "；" + message;
                }
                return message;
            }
            case SAME_VERSION:
                return I18nMessageUtil.get("i18n.new_package_same_as_running_package.e25a");
            case MIN_VERSION:
                return StrUtil.format(I18nMessageUtil.get("i18n.incompatible_program_versions.5291"),
                    nodeVersion, packageInfo.getMinVersion());
            case DOWNGRADE:
                return I18nMessageUtil.get("i18n.online_upgrade_cannot_downgrade.d419");
            case INVALID_PACKAGE:
            default:
                return StrUtil.format(I18nMessageUtil.get("i18n.invalid_go_agent_upgrade_container.0755"),
                    packageInfo.getFileName());
        }
    }

    private void sendMsg(WebSocketMessageModel model, WebSocketSession session) {
        super.sendMsg(session, model.toString());
    }

    /**
     * 获取当前系统缓存的Agent
     *
     * @return json
     */
    private String getAgentVersion() {
        AgentFileModel agentFileModel = agentPackageService.get(AgentEngine.JAVA);
        AgentEngine engine = AgentEngine.JAVA;
        if (agentFileModel == null) {
            // 没有 Java 包时展示 Go 升级包版本（混合集群/纯 Go 集群的界面提示）
            agentFileModel = agentPackageService.get(AgentEngine.GO);
            engine = AgentEngine.GO;
        }
        if (agentFileModel == null) {
            return null;
        }
        JSONObject jsonObject = JSONObject.from(agentFileModel);
        // 升级页需要展示引擎/平台/包类型（AgentFileModel 本身没有 engine 字段，这里补充；
        // format/deprecated 为新增字段，旧前端忽略即可）
        jsonObject.put("engine", engine.getName());
        if (engine == AgentEngine.GO && StrUtil.isNotBlank(agentFileModel.getSavePath())) {
            // 只读文件头判定载体（不重新解包校验，避免每次打开升级页都解压一遍安装包）
            AgentPackageFormat format = AgentPackageFormat.detect(FileUtil.file(agentFileModel.getSavePath()));
            jsonObject.put("format", format == AgentPackageFormat.TAR_GZ ? "tar.gz" : "jar");
            jsonObject.put("deprecated", format == AgentPackageFormat.ZIP);
        }
        return jsonObject.toJSONString();
    }

    /**
     * 升级包选择失败（错误文案已经国际化）
     */
    private static class PackageSelectionException extends RuntimeException {
        PackageSelectionException(String message) {
            super(message);
        }
    }
}
