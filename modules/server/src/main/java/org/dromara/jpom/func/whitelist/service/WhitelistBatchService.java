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

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.db.Entity;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.assets.model.MachineNodeModel;
import org.dromara.jpom.func.assets.server.MachineNodeServer;
import org.dromara.jpom.func.whitelist.WhitelistConst;
import org.dromara.jpom.func.whitelist.model.WhitelistGrantModel;
import org.dromara.jpom.func.whitelist.model.WhitelistSnapshotModel;
import org.dromara.jpom.func.whitelist.server.WhitelistGrantServer;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 授权批量操作：把「一份目录/后缀清单」套用到多台机器，逐台返回结果。
 * <p>
 * 与历史批量入口的差别：①每台机器独立判定冲突，冲突的那台只报它自己的问题，不影响其它机器；
 * ②返回逐台明细，不再出现「整批报失败但前面几台已经生效」；③写完立即下发并记录快照。
 * </p>
 *
 * @author jpom
 * @since 2.11.17
 */
@Service
@Slf4j
public class WhitelistBatchService {

    private final WhitelistGrantServer whitelistGrantServer;
    private final WhitelistResolveService whitelistResolveService;
    private final WhitelistPushService whitelistPushService;
    private final MachineNodeServer machineNodeServer;

    public WhitelistBatchService(WhitelistGrantServer whitelistGrantServer,
                                 WhitelistResolveService whitelistResolveService,
                                 WhitelistPushService whitelistPushService,
                                 MachineNodeServer machineNodeServer) {
        this.whitelistGrantServer = whitelistGrantServer;
        this.whitelistResolveService = whitelistResolveService;
        this.whitelistPushService = whitelistPushService;
        this.machineNodeServer = machineNodeServer;
    }

    /**
     * 把目录/后缀清单套用到指定机器（机器级条目）
     *
     * @param workspaceId 工作空间
     * @param machineIds  机器 id
     * @param project     项目路径（换行分隔，可为空表示不改）
     * @param suffix      文件后缀（换行分隔，可为空表示不改）
     * @param user        操作人
     * @return 逐台结果
     */
    public List<Map<String, Object>> applyToMachines(String workspaceId, List<String> machineIds, String project, String suffix, String user) {
        List<String> projects = StrUtil.isEmpty(project) ? null : CollUtil.newArrayList(StrUtil.splitTrim(project, StrUtil.LF));
        List<String> suffixes = StrUtil.isEmpty(suffix) ? null : CollUtil.newArrayList(StrUtil.splitTrim(suffix, StrUtil.LF));
        List<Map<String, Object>> results = new ArrayList<>();
        for (String machineId : machineIds) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("machineId", machineId);
            MachineNodeModel machineNodeModel = machineNodeServer.getByKey(machineId, false);
            row.put("machineName", machineNodeModel == null ? machineId : machineNodeModel.getName());
            if (machineNodeModel == null) {
                row.put("status", WhitelistConst.STATUS_FAIL);
                row.put("message", I18nMessageUtil.get("i18n.no_machine.89ed"));
                results.add(row);
                continue;
            }
            // 冲突检测：逐条 value 与「该机器上所有空间并集」比对
            List<String> conflicts = new ArrayList<>();
            if (projects != null) {
                for (String value : projects) {
                    String suggestion = whitelistResolveService.conflictSuggestion(workspaceId, machineId, WhitelistConst.USAGE_PROJECT_PATH, value);
                    if (StrUtil.isNotEmpty(suggestion)) {
                        conflicts.add(suggestion);
                    }
                }
            }
            if (suffixes != null) {
                for (String value : suffixes) {
                    String suggestion = whitelistResolveService.conflictSuggestion(workspaceId, machineId, WhitelistConst.USAGE_FILE_EDIT_SUFFIX, value);
                    if (StrUtil.isNotEmpty(suggestion)) {
                        conflicts.add(suggestion);
                    }
                }
            }
            if (CollUtil.isNotEmpty(conflicts)) {
                row.put("status", WhitelistConst.STATUS_CONFLICT);
                row.put("message", CollUtil.join(conflicts, "；"));
                results.add(row);
                continue;
            }
            if (projects != null) {
                this.replaceMachine(workspaceId, machineId, WhitelistConst.USAGE_PROJECT_PATH, WhitelistConst.ITEM_PATH, projects, user);
            }
            if (suffixes != null) {
                this.replaceMachine(workspaceId, machineId, WhitelistConst.USAGE_FILE_EDIT_SUFFIX, WhitelistConst.ITEM_SUFFIX, suffixes, user);
            }
            try {
                WhitelistSnapshotModel snapshot = whitelistPushService.push(machineId, true);
                row.put("status", snapshot == null ? WhitelistConst.STATUS_PENDING : snapshot.getStatus());
                row.put("message", snapshot == null ? null : snapshot.getMessage());
            } catch (Exception e) {
                log.error("apply whitelist to machine failed: {}", machineId, e);
                row.put("status", WhitelistConst.STATUS_FAIL);
                row.put("message", StrUtil.maxLength(e.getMessage(), 400));
            }
            results.add(row);
        }
        return results;
    }

    /**
     * 替换某机器某用途的机器级条目
     *
     * @param workspaceId 工作空间
     * @param machineId   机器
     * @param usage       用途
     * @param itemType    类型
     * @param values      值
     * @param user        操作人
     */
    public void replaceMachine(String workspaceId, String machineId, String usage, String itemType, List<String> values, String user) {
        this.whitelistGrantServer.delByKey(null, (Entity entity) -> {
            entity.set("workspaceId", workspaceId);
            entity.set("usage", usage);
            entity.set("scopeType", WhitelistConst.SCOPE_MACHINE);
            entity.set("scopeId", machineId);
        });
        if (CollUtil.isEmpty(values)) {
            return;
        }
        for (String value : values) {
            WhitelistGrantModel model = new WhitelistGrantModel();
            model.setId(IdUtil.fastSimpleUUID());
            model.setWorkspaceId(workspaceId);
            model.setScopeType(WhitelistConst.SCOPE_MACHINE);
            model.setScopeId(machineId);
            model.setUsage(usage);
            model.setItemType(itemType);
            model.setValue(value);
            model.setMode(WhitelistConst.MODE_ADD);
            model.setEnabled(1);
            model.setSource(WhitelistConst.SOURCE_MANUAL);
            if (StrUtil.isNotEmpty(user)) {
                model.setCreateUser(user);
            }
            this.whitelistGrantServer.insert(model);
        }
    }
}
