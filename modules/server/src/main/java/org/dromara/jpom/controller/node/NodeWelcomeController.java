/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.controller.node;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.date.DateTime;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.db.Entity;
import cn.hutool.db.Page;
import cn.hutool.db.sql.Direction;
import cn.hutool.db.sql.Order;
import cn.keepbx.jpom.IJsonMessage;
import cn.keepbx.jpom.model.JsonMessage;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.forward.NodeForward;
import org.dromara.jpom.common.forward.NodeUrl;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.configuration.NodeConfig;
import org.dromara.jpom.func.assets.model.MachineNodeModel;
import org.dromara.jpom.func.assets.model.MachineNodeStatLogModel;
import org.dromara.jpom.func.assets.server.MachineNodeStatLogServer;
import org.dromara.jpom.model.BaseMachineModel;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.permission.SystemPermission;
import org.dromara.jpom.system.ServerConfig;
import org.springframework.http.MediaType;
import org.springframework.util.Assert;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * 节点统计信息
 *
 * @author bwcx_jzy
 */
@RestController
@RequestMapping(value = "/node")
@Feature(cls = ClassFeature.NODE)
public class NodeWelcomeController extends BaseServerController {

    private final MachineNodeStatLogServer machineNodeStatLogServer;
    private final NodeConfig nodeConfig;

    public NodeWelcomeController(MachineNodeStatLogServer machineNodeStatLogServer,
                                 ServerConfig serverConfig) {
        this.machineNodeStatLogServer = machineNodeStatLogServer;
        this.nodeConfig = serverConfig.getNode();
    }

    @PostMapping(value = "node_monitor_data.json", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST, logResponse = false)
    public IJsonMessage<List<MachineNodeStatLogModel>> nodeMonitorJson(String machineId) {
        NodeModel node = tryGetNode();
        // 节点级监控按节点所属工作空间收敛（拦截器 addNode 已校验）；未绑定节点的 machineId 分支读的是机器资产，
        // 属于系统级数据，只允许系统管理员
        Assert.state(machineScopeAllowed(node, getUserModel()), I18nMessageUtil.get("i18n.no_server_management_permission.ee19"));
        List<MachineNodeStatLogModel> list = this.getList(node, machineId);
        return JsonMessage.success("", list);
    }

    /**
     * 机器资产级查询是否放行
     * <p>
     * 带 nodeId 的节点级查询由拦截器按节点所属工作空间校验；未绑定节点（只传 machineId）时读的是整机数据，
     * 与机器资产控制器同一口径，只允许系统管理员。
     * </p>
     *
     * @param node      请求携带的节点（无 nodeId 时为空）
     * @param userModel 当前登录用户
     * @return true 允许
     */
    static boolean machineScopeAllowed(NodeModel node, UserModel userModel) {
        if (node != null) {
            return true;
        }
        return userModel != null && userModel.isSystemUser();
    }

    private List<MachineNodeStatLogModel> getList(NodeModel node, String machineId) {
        // 有节点时只认节点自带的 machineId，不回退到请求参数：避免「自己空间节点 + 他机 machineId」混读
        String useMachineId = node != null ? node.getMachineId() : machineId;
        if (StrUtil.isEmpty(useMachineId)) {
            // 拿不到机器 id 时直接返回空，避免查询退化成无条件（返回全表最近记录）
            return Collections.emptyList();
        }
        String startDateStr = getParameter("startTime");
        String endDateStr = getParameter("endTime");
        if (StrUtil.hasEmpty(startDateStr, endDateStr)) {
            MachineNodeStatLogModel systemMonitorLog = new MachineNodeStatLogModel();
            systemMonitorLog.setMachineId(useMachineId);
            return machineNodeStatLogServer.queryList(systemMonitorLog, 500, new Order("monitorTime", Direction.DESC));
        }
        //  处理时间
        DateTime startDate = DateUtil.parse(startDateStr);
        long startTime = startDate.getTime();
        DateTime endDate = DateUtil.parse(endDateStr);
        if (startDate.equals(endDate)) {
            // 时间相等
            endDate = DateUtil.endOfDay(endDate);
        }
        long endTime = endDate.getTime();
        // 开启了节点信息采集
        Page pageObj = new Page(1, 5000);
        pageObj.addOrder(new Order("monitorTime", Direction.DESC));
        Entity entity = Entity.create();
        entity.set("machineId", useMachineId);
        entity.set(" MONITORTIME", ">= " + startTime);
        entity.set("MONITORTIME", "<= " + endTime);
        return machineNodeStatLogServer.listPageOnlyResult(entity, pageObj);
    }

    @RequestMapping(value = "processList", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @SystemPermission
    @Feature(method = MethodFeature.LIST, logResponse = false)
    public IJsonMessage<List<JSONObject>> getProcessList(HttpServletRequest request, String machineId) {
        NodeModel node = tryGetNode();
        if (node != null) {
            return NodeForward.request(node, request, NodeUrl.ProcessList);
        }
        MachineNodeModel model = machineNodeServer.getByKey(machineId);
        Assert.notNull(model, I18nMessageUtil.get("i18n.no_machine_found.c16c"));
        return NodeForward.request(model, request, NodeUrl.ProcessList);
    }

    @RequestMapping(value = "kill.json", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @SystemPermission
    // 保持原口径：仅系统管理员（不再叠加工作空间 EXECUTE 校验，否则未绑定该空间的系统管理员会被多拒一层）
    @Feature(method = MethodFeature.NULL)
    public IJsonMessage<String> kill(HttpServletRequest request, String machineId) {
        NodeModel node = tryGetNode();
        if (node != null) {
            return NodeForward.request(node, request, NodeUrl.Kill);
        }
        MachineNodeModel model = machineNodeServer.getByKey(machineId);
        Assert.notNull(model, I18nMessageUtil.get("i18n.no_machine_found.c16c"));
        return NodeForward.request(model, request, NodeUrl.Kill);
    }

    @GetMapping(value = "machine-info", produces = MediaType.APPLICATION_JSON_VALUE)
    @SystemPermission
    @Feature(method = MethodFeature.LIST, logResponse = false)
    public IJsonMessage<JSONObject> machineInfo(String machineId) {
        NodeModel nodeModel = tryGetNode();
        String useMachineId = Optional.ofNullable(nodeModel).map(BaseMachineModel::getMachineId).orElse(machineId);
        MachineNodeModel model = machineNodeServer.getByKey(useMachineId);
        Assert.notNull(model, I18nMessageUtil.get("i18n.no_machine_found.c16c"));
        // 机器资产是系统级数据，机器信息页只展示主机/硬件字段：
        // authorizeToken 是插件端通讯凭据（等价口令）、jpomPassword 是登录口令，禁止下发到浏览器。
        // 先复制再脱敏，避免改动服务层返回的实体（同一实例可能被后续逻辑复用）
        MachineNodeModel safeModel = new MachineNodeModel();
        BeanUtil.copyProperties(model, safeModel);
        machineNodeServer.clearSensitive(Collections.singletonList(safeModel));
        JSONObject jsonObject = new JSONObject();
        jsonObject.put("data", safeModel);
        jsonObject.put("heartSecond", nodeConfig.getHeartSecond());
        return JsonMessage.success("", jsonObject);
    }

    @GetMapping(value = "disk-info", produces = MediaType.APPLICATION_JSON_VALUE)
    @SystemPermission
    @Feature(method = MethodFeature.LIST, logResponse = false)
    public IJsonMessage<List<JSONObject>> diskInfo(HttpServletRequest request, String machineId) {
        NodeModel node = tryGetNode();
        if (node != null) {
            return NodeForward.request(node, request, NodeUrl.DiskInfo);
        }
        MachineNodeModel model = machineNodeServer.getByKey(machineId);
        Assert.notNull(model, I18nMessageUtil.get("i18n.no_machine_found.c16c"));
        return NodeForward.request(model, request, NodeUrl.DiskInfo);
    }

    @GetMapping(value = "hw-disk-info", produces = MediaType.APPLICATION_JSON_VALUE)
    @SystemPermission
    @Feature(method = MethodFeature.LIST, logResponse = false)
    public IJsonMessage<List<JSONObject>> hwDiskInfo(HttpServletRequest request, String machineId) {
        NodeModel node = tryGetNode();
        if (node != null) {
            return NodeForward.request(node, request, NodeUrl.HwDiskInfo);
        }
        MachineNodeModel model = machineNodeServer.getByKey(machineId);
        Assert.notNull(model, I18nMessageUtil.get("i18n.no_machine_found.c16c"));
        return NodeForward.request(model, request, NodeUrl.HwDiskInfo);
    }

    @GetMapping(value = "network-interfaces", produces = MediaType.APPLICATION_JSON_VALUE)
    @SystemPermission
    @Feature(method = MethodFeature.LIST, logResponse = false)
    public IJsonMessage<List<JSONObject>> networkInterfaces(HttpServletRequest request, String machineId) {
        NodeModel node = tryGetNode();
        if (node != null) {
            return NodeForward.request(node, request, NodeUrl.NetworkInterfaces);
        }
        MachineNodeModel model = machineNodeServer.getByKey(machineId);
        Assert.notNull(model, I18nMessageUtil.get("i18n.no_machine_found.c16c"));
        return NodeForward.request(model, request, NodeUrl.NetworkInterfaces);
    }
}
