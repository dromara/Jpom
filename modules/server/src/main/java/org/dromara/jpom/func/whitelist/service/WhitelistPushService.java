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
import org.dromara.jpom.service.system.WhitelistDirectoryService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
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

    public WhitelistPushService(WhitelistResolveService whitelistResolveService,
                                WhitelistSnapshotServer whitelistSnapshotServer,
                                MachineNodeServer machineNodeServer,
                                WhitelistDirectoryService whitelistDirectoryService) {
        this.whitelistResolveService = whitelistResolveService;
        this.whitelistSnapshotServer = whitelistSnapshotServer;
        this.machineNodeServer = machineNodeServer;
        this.whitelistDirectoryService = whitelistDirectoryService;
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
        List<String> suffixes = whitelistResolveService.machineUnion(machineId, WhitelistConst.USAGE_FILE_EDIT_SUFFIX);
        AgentWhitelist agentWhitelist = new AgentWhitelist();
        agentWhitelist.setProject(new ArrayList<>(projects));
        agentWhitelist.setAllowEditSuffix(CollUtil.isEmpty(suffixes) ? null : new ArrayList<>(suffixes));
        return agentWhitelist;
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
        boolean needPush = force || snapshot == null || !StrUtil.equals(snapshot.getContentHash(), hash);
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
            JSONObject actualJson = new JSONObject();
            actualJson.put("project", StrUtil.join(StrUtil.LF, CollUtil.emptyIfNull(actual.getProject())));
            actualJson.put("allowEditSuffix", StrUtil.join(StrUtil.LF, CollUtil.emptyIfNull(actual.getAllowEditSuffix())));
            snapshot.setActualJson(actualJson.toJSONString());
            String actualHash = SecureUtil.sha1(actualJson.toJSONString());
            snapshot.setStatus(StrUtil.equals(actualHash, snapshot.getContentHash()) ? WhitelistConst.STATUS_OK : WhitelistConst.STATUS_DRIFT);
            snapshot.setMessage(StrUtil.equals(actualHash, snapshot.getContentHash()) ? null : I18nMessageUtil.get("i18n.whitelist_drift_detected.9f13"));
        }
        whitelistSnapshotServer.upsert(snapshot);
        return snapshot;
    }
}
