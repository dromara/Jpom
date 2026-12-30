/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.whitelist.service;

import cn.keepbx.jpom.model.JsonMessage;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.SecureUtil;
import cn.hutool.db.Entity;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.forward.NodeForward;
import org.dromara.jpom.common.forward.NodeUrl;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.assets.model.MachineNodeModel;
import org.dromara.jpom.func.assets.server.MachineNodeServer;
import org.dromara.jpom.func.whitelist.WhitelistConst;
import org.dromara.jpom.func.whitelist.model.WhitelistSnapshotModel;
import org.dromara.jpom.func.whitelist.server.WhitelistSnapshotServer;
import org.dromara.jpom.model.data.AgentWhitelist;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.node.ProjectInfoCacheModel;
import org.dromara.jpom.service.node.ProjectInfoCacheService;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.system.WhitelistDirectoryService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 授权下发与漂移检测。
 * <p>
 * 物理白名单只有一份，内容 = 绑定该机器的**所有工作空间**授权并集（含全局基线）。下发是全量重算：
 * 每次都算完整内容再写，不做增量追加，避免多空间并发写互相覆盖。
 * </p>
 *
 * @author jpom
 * @since 2.11.17
 */
@Service
@Slf4j
public class WhitelistPushService {

    private final WhitelistResolveService whitelistResolveService;
    private final WhitelistSnapshotServer whitelistSnapshotServer;
    private final MachineNodeServer machineNodeServer;
    private final WhitelistDirectoryService whitelistDirectoryService;
    private final NodeService nodeService;
    private final ProjectInfoCacheService projectInfoCacheService;

    public WhitelistPushService(WhitelistResolveService whitelistResolveService,
                                WhitelistSnapshotServer whitelistSnapshotServer,
                                MachineNodeServer machineNodeServer,
                                WhitelistDirectoryService whitelistDirectoryService,
                                NodeService nodeService,
                                ProjectInfoCacheService projectInfoCacheService) {
        this.whitelistResolveService = whitelistResolveService;
        this.whitelistSnapshotServer = whitelistSnapshotServer;
        this.machineNodeServer = machineNodeServer;
        this.whitelistDirectoryService = whitelistDirectoryService;
        this.nodeService = nodeService;
        this.projectInfoCacheService = projectInfoCacheService;
    }

    /**
     * 计算某机器期望的插件端白名单内容（全量并集）
     *
     * @param machineId 机器 id
     * @return 内容
     */
    public AgentWhitelist desired(String machineId) {
        Set<String> projects = new LinkedHashSet<>();
        projects.addAll(whitelistResolveService.machineUnion(machineId, WhitelistConst.USAGE_PROJECT_PATH));
        projects.addAll(whitelistResolveService.machineUnion(machineId, WhitelistConst.USAGE_PROJECT_LOG));
        // 项目派生输入：已有项目正在使用的目录/日志路径必须留在物理文件里。
        // 否则条目一旦收敛，存量项目会因为插件端 checkPath 失配而无法启动（升级即炸）。
        this.addProjectDerived(machineId, projects);
        List<String> suffixes = whitelistResolveService.machineUnion(machineId, WhitelistConst.USAGE_FILE_EDIT_SUFFIX);
        // 规范化顺序：内容等价但顺序不同不该被判成漂移，也不该触发无谓重写
        List<String> sortedProjects = new ArrayList<>(projects);
        Collections.sort(sortedProjects);
        List<String> sortedSuffixes = new ArrayList<>(suffixes);
        Collections.sort(sortedSuffixes);
        AgentWhitelist agentWhitelist = new AgentWhitelist();
        agentWhitelist.setProject(sortedProjects);
        agentWhitelist.setAllowEditSuffix(CollUtil.isEmpty(sortedSuffixes) ? null : sortedSuffixes);
        return agentWhitelist;
    }

    /**
     * 把该机器上已有项目正在用的目录/日志路径并入期望内容（派生输入，不写库）
     *
     * @param machineId 机器 id
     * @param projects  期望的项目路径集合（就地追加）
     */
    private void addProjectDerived(String machineId, Set<String> projects) {
        if (StrUtil.isEmpty(machineId) || projectInfoCacheService == null) {
            return;
        }
        Entity nodeWhere = Entity.create();
        nodeWhere.set("machineId", machineId);
        List<NodeModel> nodes = nodeService.listByEntity(nodeWhere, false);
        for (NodeModel node : CollUtil.emptyIfNull(nodes)) {
            Entity where = Entity.create();
            where.set("nodeId", node.getId());
            for (ProjectInfoCacheModel project : CollUtil.emptyIfNull(projectInfoCacheService.listByEntity(where, false))) {
                if (StrUtil.isNotEmpty(project.getWhitelistDirectory())) {
                    projects.add(project.getWhitelistDirectory());
                }
                if (StrUtil.isNotEmpty(project.getLogPath())) {
                    projects.add(project.getLogPath());
                }
            }
        }
    }

    /**
     * 下发一台机器并记录快照（幂等：内容一致时不重复写插件端）
     *
     * @param machineId 机器 id
     * @param force     是否强制下发
     * @return 快照
     */
    public WhitelistSnapshotModel push(String machineId, boolean force) {
        MachineNodeModel machineNodeModel = machineNodeServer.getByKey(machineId, false);
        if (machineNodeModel == null) {
            throw new IllegalArgumentException(I18nMessageUtil.get("i18n.no_machine.89ed"));
        }
        // 先把各空间尚未配置的历史值落库，避免下发吸收可变文件（独立验收 D1）
        whitelistResolveService.ensureImported(machineId);
        AgentWhitelist desired = this.desired(machineId);
        // 下发前兜底校验：并集里若出现跨工作空间父子目录/同后缀不同编码，拒绝下发并标记冲突（设计 §5.2）
        List<String> conflicts = new ArrayList<>();
        conflicts.addAll(whitelistResolveService.conflictList(machineId, WhitelistConst.USAGE_PROJECT_PATH));
        conflicts.addAll(whitelistResolveService.conflictList(machineId, WhitelistConst.USAGE_PROJECT_LOG));
        conflicts.addAll(whitelistResolveService.conflictList(machineId, WhitelistConst.USAGE_FILE_EDIT_SUFFIX));
        if (CollUtil.isNotEmpty(conflicts)) {
            WhitelistSnapshotModel conflictSnapshot = whitelistSnapshotServer.getByMachine(machineId);
            if (conflictSnapshot == null) {
                conflictSnapshot = new WhitelistSnapshotModel();
                conflictSnapshot.setId(IdUtil.fastSimpleUUID());
                conflictSnapshot.setMachineId(machineId);
            }
            conflictSnapshot.setStatus(WhitelistConst.STATUS_CONFLICT);
            conflictSnapshot.setMessage(StrUtil.maxLength(CollUtil.join(conflicts, "；"), 480));
            conflictSnapshot.setPushTime(System.currentTimeMillis());
            whitelistSnapshotServer.upsert(conflictSnapshot);
            return conflictSnapshot;
        }
        JSONObject content = new JSONObject();
        content.put("project", StrUtil.join(StrUtil.LF, CollUtil.emptyIfNull(desired.getProject())));
        content.put("allowEditSuffix", StrUtil.join(StrUtil.LF, CollUtil.emptyIfNull(desired.getAllowEditSuffix())));
        String contentJson = content.toJSONString();
        String hash = SecureUtil.sha1(contentJson);

        WhitelistSnapshotModel snapshot = whitelistSnapshotServer.getByMachine(machineId);
        // 幂等口径：内容没变**并且**上次是成功态才跳过。只看哈希会漏掉「插件端被人手工改过」的情况
        // （refresh 会把期望值的哈希写进快照，此时哈希相同但实际值已经偏离，必须重推才能收敛）
        boolean needPush = force || snapshot == null
            || !StrUtil.equals(snapshot.getContentHash(), hash)
            || !WhitelistConst.STATUS_OK.equals(snapshot.getStatus());
        if (!needPush) {
            return snapshot;
        }
        if (snapshot == null) {
            snapshot = new WhitelistSnapshotModel();
            snapshot.setId(IdUtil.fastSimpleUUID());
            snapshot.setMachineId(machineId);
        }
        snapshot.setContentHash(hash);
        snapshot.setContentJson(contentJson);
        snapshot.setItemCount(desired.getProject() == null ? 0 : desired.getProject().size());
        snapshot.setStatus(WhitelistConst.STATUS_PENDING);
        snapshot.setMessage(null);
        snapshot.setPushTime(System.currentTimeMillis());
        JSONObject params = new JSONObject();
        params.put("project", content.getString("project"));
        params.put("allowEditSuffix", content.getString("allowEditSuffix"));
        try {
            JsonMessage<String> jsonMessage = NodeForward.request(machineNodeModel, NodeUrl.WhitelistDirectory_Submit, params);
            if (jsonMessage.success()) {
                snapshot.setStatus(WhitelistConst.STATUS_OK);
                snapshot.setReadTime(System.currentTimeMillis());
                snapshot.setActualJson(contentJson);
            } else {
                snapshot.setStatus(WhitelistConst.STATUS_FAIL);
                snapshot.setMessage(StrUtil.maxLength(jsonMessage.getMsg(), 400));
            }
        } catch (Exception e) {
            log.error("push whitelist to machine failed: {}", machineId, e);
            snapshot.setStatus(WhitelistConst.STATUS_OFFLINE);
            snapshot.setMessage(StrUtil.maxLength(e.getMessage(), 400));
        }
        whitelistSnapshotServer.upsert(snapshot);
        return snapshot;
    }

    /**
     * 读取插件端现状并与期望比对，标记漂移（不下发）
     *
     * @param machineId 机器 id
     * @return 快照
     */
    public WhitelistSnapshotModel refresh(String machineId) {
        MachineNodeModel machineNodeModel = machineNodeServer.getByKey(machineId, false);
        if (machineNodeModel == null) {
            throw new IllegalArgumentException(I18nMessageUtil.get("i18n.no_machine.89ed"));
        }
        whitelistResolveService.ensureImported(machineId);
        AgentWhitelist desired = this.desired(machineId);
        JSONObject content = new JSONObject();
        content.put("project", StrUtil.join(StrUtil.LF, CollUtil.emptyIfNull(desired.getProject())));
        content.put("allowEditSuffix", StrUtil.join(StrUtil.LF, CollUtil.emptyIfNull(desired.getAllowEditSuffix())));
        String contentJson = content.toJSONString();

        WhitelistSnapshotModel snapshot = whitelistSnapshotServer.getByMachine(machineId);
        if (snapshot == null) {
            snapshot = new WhitelistSnapshotModel();
            snapshot.setId(IdUtil.fastSimpleUUID());
            snapshot.setMachineId(machineId);
        }
        // 期望值每次都按当前条目重算，否则删除条目后永远停在 DRIFT（独立验收 D6）
        snapshot.setContentHash(SecureUtil.sha1(contentJson));
        snapshot.setContentJson(contentJson);
        snapshot.setItemCount(desired.getProject() == null ? 0 : desired.getProject().size());
        snapshot.setReadTime(System.currentTimeMillis());
        AgentWhitelist actual = whitelistDirectoryService.getData(machineNodeModel);
        if (actual == null) {
            snapshot.setStatus(WhitelistConst.STATUS_OFFLINE);
            snapshot.setMessage(I18nMessageUtil.get("i18n.whitelist_machine_unreachable.2ab7"));
        } else {
            List<String> actualProjects = new ArrayList<>(CollUtil.emptyIfNull(actual.getProject()));
            Collections.sort(actualProjects);
            List<String> actualSuffixes = new ArrayList<>(CollUtil.emptyIfNull(actual.getAllowEditSuffix()));
            Collections.sort(actualSuffixes);
            JSONObject actualJson = new JSONObject();
            actualJson.put("project", StrUtil.join(StrUtil.LF, actualProjects));
            actualJson.put("allowEditSuffix", StrUtil.join(StrUtil.LF, actualSuffixes));
            snapshot.setActualJson(actualJson.toJSONString());
            String actualHash = SecureUtil.sha1(actualJson.toJSONString());
            snapshot.setStatus(StrUtil.equals(actualHash, snapshot.getContentHash()) ? WhitelistConst.STATUS_OK : WhitelistConst.STATUS_DRIFT);
            snapshot.setMessage(StrUtil.equals(actualHash, snapshot.getContentHash()) ? null : I18nMessageUtil.get("i18n.whitelist_drift_detected.9f13"));
        }
        whitelistSnapshotServer.upsert(snapshot);
        return snapshot;
    }

    /**
     * 机器视图：某个工作空间绑定到的机器，各自当前状态与生效条目计数。
     * <p>
     * 只做只读聚合（不写库、不下发）：条目数来自解析器（含历史回退与全局基线），
     * 状态与时间来自下发快照，前端据此渲染「待下发 / 正常 / 不一致 / 冲突 / 离线」。
     * </p>
     *
     * @param workspaceId 工作空间
     * @return 每台机器一行
     */
    public List<Map<String, Object>> matrix(String workspaceId) {
        List<Map<String, Object>> rows = new ArrayList<>();
        if (StrUtil.isEmpty(workspaceId)) {
            return rows;
        }
        Entity where = Entity.create();
        where.set("workspaceId", workspaceId);
        List<NodeModel> nodes = nodeService.listByEntity(where, false);
        Set<String> machineIds = new LinkedHashSet<>();
        for (NodeModel node : CollUtil.emptyIfNull(nodes)) {
            if (StrUtil.isNotEmpty(node.getMachineId())) {
                machineIds.add(node.getMachineId());
            }
        }
        for (String machineId : machineIds) {
            rows.add(this.machineRank(workspaceId, machineId));
        }
        return rows;
    }

    /**
     * 全部机器的视图（资产管理是系统级视角，不绑定单个工作空间）
     * <p>
     * 每台机器的计数按「该机器物理并集」算，即所有绑定空间合并后的结果，
     * 与下发的实际内容一致；绑定空间同时列出，便于看出这台机器被谁共用。
     * </p>
     *
     * @return 每台机器一行
     */
    public List<Map<String, Object>> matrixAll() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (MachineNodeModel machine : CollUtil.emptyIfNull(machineNodeServer.list(false))) {
            String machineId = machine.getId();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("machineId", machineId);
            row.put("machineName", machine.getName());
            row.put("groupName", machine.getGroupName());
            Set<String> unionProjects = new LinkedHashSet<>();
            int suffixCount = 0;
            boolean offline = false;
            String offlineMessage = null;
            try {
                unionProjects.addAll(whitelistResolveService.machineUnion(machineId, WhitelistConst.USAGE_PROJECT_PATH));
                unionProjects.addAll(whitelistResolveService.machineUnion(machineId, WhitelistConst.USAGE_PROJECT_LOG));
                suffixCount = whitelistResolveService.machineUnion(machineId, WhitelistConst.USAGE_FILE_EDIT_SUFFIX).size();
            } catch (Exception e) {
                // 单台离线不应让整个系统级视图失败（历史回退要读插件端）
                offline = true;
                offlineMessage = StrUtil.maxLength(e.getMessage(), 300);
            }
            List<String> boundWorkspaces = whitelistResolveService.bindingWorkspaces(machineId);
            row.put("projectCount", unionProjects.size());
            row.put("suffixCount", suffixCount);
            row.put("boundWorkspaces", boundWorkspaces);
            row.put("spaceCount", boundWorkspaces.size());
            WhitelistSnapshotModel snapshot = whitelistSnapshotServer.getByMachine(machineId);
            row.put("status", offline ? WhitelistConst.STATUS_OFFLINE
                : (snapshot == null ? WhitelistConst.STATUS_PENDING : snapshot.getStatus()));
            row.put("message", offline ? offlineMessage : (snapshot == null ? null : snapshot.getMessage()));
            row.put("lastPushTime", snapshot == null ? null : snapshot.getPushTime());
            row.put("lastReadTime", snapshot == null ? null : snapshot.getReadTime());
            row.put("expectedJson", snapshot == null ? null : snapshot.getContentJson());
            row.put("actualJson", snapshot == null ? null : snapshot.getActualJson());
            rows.add(row);
        }
        return rows;
    }

    /**
     * 单台机器的视图行
     *
     * @param workspaceId 工作空间
     * @param machineId   机器 id
     * @return 视图行
     */
    public Map<String, Object> machineRank(String workspaceId, String machineId) {
        MachineNodeModel machine = machineNodeServer.getByKey(machineId, false);
        WhitelistSnapshotModel snapshot = whitelistSnapshotServer.getByMachine(machineId);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("machineId", machineId);
        row.put("machineName", machine == null ? machineId : machine.getName());
        row.put("groupName", machine == null ? null : machine.getGroupName());
        // 逐台兜底：某台机器离线时它的插件端读不到（历史回退要读插件端），不能因此让整个视图失败
        boolean offline = false;
        String offlineMessage = null;
        int projectCount = 0;
        int suffixCount = 0;
        try {
            projectCount = whitelistResolveService.entries(workspaceId, machineId, WhitelistConst.USAGE_PROJECT_PATH).size();
            suffixCount = whitelistResolveService.entries(workspaceId, machineId, WhitelistConst.USAGE_FILE_EDIT_SUFFIX).size();
        } catch (Exception e) {
            offline = true;
            offlineMessage = StrUtil.maxLength(e.getMessage(), 300);
        }
        List<String> boundWorkspaces = whitelistResolveService.bindingWorkspaces(machineId);
        row.put("projectCount", projectCount);
        row.put("suffixCount", suffixCount);
        row.put("boundWorkspaces", boundWorkspaces);
        row.put("spaceCount", boundWorkspaces.size());
        if (offline) {
            row.put("status", WhitelistConst.STATUS_OFFLINE);
            row.put("message", offlineMessage);
        } else {
            row.put("status", snapshot == null ? WhitelistConst.STATUS_PENDING : snapshot.getStatus());
            row.put("message", snapshot == null ? null : snapshot.getMessage());
        }
        row.put("lastPushTime", snapshot == null ? null : snapshot.getPushTime());
        row.put("lastReadTime", snapshot == null ? null : snapshot.getReadTime());
        row.put("expectedJson", snapshot == null ? null : snapshot.getContentJson());
        row.put("actualJson", snapshot == null ? null : snapshot.getActualJson());
        return row;
    }

    /**
     * 按工作空间下发：反查该空间绑定机器的全部机器并逐台下发。
     * <p>
     * 这是「配了空间级条目却发不出去」的补口：空间级条目本身不指定机器，机器由绑定关系推导。
     * </p>
     *
     * @param workspaceId 工作空间
     * @return 逐台结果
     */
    public List<Map<String, Object>> pushWorkspace(String workspaceId) {
        List<Map<String, Object>> results = new ArrayList<>();
        for (Map<String, Object> row : this.matrix(workspaceId)) {
            String machineId = StrUtil.toString(row.get("machineId"));
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("machineId", machineId);
            one.put("machineName", row.get("machineName"));
            try {
                WhitelistSnapshotModel snapshot = this.push(machineId, false);
                one.put("status", snapshot == null ? WhitelistConst.STATUS_PENDING : snapshot.getStatus());
                one.put("message", snapshot == null ? null : snapshot.getMessage());
            } catch (Exception e) {
                log.error("push whitelist by workspace failed: {} {}", workspaceId, machineId, e);
                one.put("status", WhitelistConst.STATUS_FAIL);
                one.put("message", StrUtil.maxLength(e.getMessage(), 400));
            }
            results.add(one);
        }
        return results;
    }
}
