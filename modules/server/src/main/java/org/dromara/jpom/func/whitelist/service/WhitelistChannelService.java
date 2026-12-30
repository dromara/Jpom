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
import cn.hutool.core.util.StrUtil;
import cn.hutool.db.Entity;
import cn.hutool.json.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.ServerConst;
import org.dromara.jpom.func.assets.model.MachineFtpModel;
import org.dromara.jpom.func.assets.model.MachineSshModel;
import org.dromara.jpom.func.assets.server.MachineFtpServer;
import org.dromara.jpom.func.assets.server.MachineSshServer;
import org.dromara.jpom.func.whitelist.WhitelistChannelMigration;
import org.dromara.jpom.func.whitelist.WhitelistConst;
import org.dromara.jpom.func.whitelist.WhitelistEntry;
import org.dromara.jpom.func.whitelist.WhitelistRules;
import org.dromara.jpom.func.whitelist.model.WhitelistGrantModel;
import org.dromara.jpom.func.whitelist.server.WhitelistGrantServer;
import org.dromara.jpom.model.data.FtpModel;
import org.dromara.jpom.model.data.SshModel;
import org.dromara.jpom.service.node.ftp.FtpService;
import org.dromara.jpom.service.node.ssh.SshService;
import org.dromara.jpom.service.system.SystemParametersServer;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.util.StringUtil;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 通道授权（SSH / FTP）读取与历史迁移。
 * <p>
 * SSH/FTP 的目录、后缀、禁止命令统一存放在授权条目表（`scopeType=ASSET`，`scopeId` 为通道资产 id），
 * 资产级默认值用 `workspaceId=GLOBAL` 表达，空间内同用途条目按作用域优先级合并。历史字段只用于
 * 首次迁移与迁移未完成时的兜底读取，任何写路径都不再写历史字段。
 * </p>
 *
 * @author jpom
 * @since 2.11.18
 */
@Service
@Slf4j
public class WhitelistChannelService {

    /**
     * 历史字段迁移完成标记
     */
    private static final String MIGRATE_MARKER = "WHITELIST_CHANNEL_MIGRATE_V2";

    private final WhitelistGrantServer whitelistGrantServer;
    private final SystemParametersServer systemParametersServer;
    private final SshService sshService;
    private final FtpService ftpService;
    private final MachineSshServer machineSshServer;
    private final MachineFtpServer machineFtpServer;

    private volatile boolean migrated;

    public WhitelistChannelService(WhitelistGrantServer whitelistGrantServer,
                                   SystemParametersServer systemParametersServer,
                                   SshService sshService,
                                   FtpService ftpService,
                                   MachineSshServer machineSshServer,
                                   MachineFtpServer machineFtpServer) {
        this.whitelistGrantServer = whitelistGrantServer;
        this.systemParametersServer = systemParametersServer;
        this.sshService = sshService;
        this.ftpService = ftpService;
        this.machineSshServer = machineSshServer;
        this.machineFtpServer = machineFtpServer;
    }

    /**
     * 是否已完成历史字段迁移
     *
     * @return true 已迁移
     */
    public boolean migrated() {
        if (migrated) {
            return true;
        }
        JSONObject marker = systemParametersServer.getConfig(MIGRATE_MARKER, JSONObject.class);
        migrated = marker != null;
        return migrated;
    }

    /**
     * 把历史 SSH/FTP 字段迁移成授权条目（幂等：有标记即跳过）
     *
     * @return 写入的条目数
     */
    public int migrateIfNeeded() {
        if (this.migrated()) {
            return 0;
        }
        synchronized (this) {
            if (this.migrated()) {
                return 0;
            }
            int count = this.doMigrate();
            JSONObject marker = new JSONObject();
            marker.set("count", count);
            marker.set("time", System.currentTimeMillis());
            systemParametersServer.upsert(MIGRATE_MARKER, marker, "SSH/FTP 通道授权迁移到授权条目（一次性）");
            migrated = true;
            log.info("whitelist channel grant migrated, entries: {}", count);
            return count;
        }
    }

    private int doMigrate() {
        int count = 0;
        // 空间通道记录：目录 / 后缀 / 禁止命令
        for (SshModel sshModel : sshService.listByEntity(Entity.create(), false)) {
            String assetId = sshModel.getMachineSshId();
            String workspaceId = sshModel.getWorkspaceId();
            if (StrUtil.hasEmpty(assetId, workspaceId)) {
                continue;
            }
            count += this.insert(WhitelistChannelMigration.entries(workspaceId, assetId, WhitelistConst.USAGE_SSH_FILE_DIR,
                WhitelistConst.ITEM_PATH, sshModel.fileDirs(), WhitelistConst.SOURCE_LEGACY, null));
            count += this.insert(WhitelistChannelMigration.entries(workspaceId, assetId, WhitelistConst.USAGE_SSH_EDIT_SUFFIX,
                WhitelistConst.ITEM_SUFFIX, sshModel.allowEditSuffix(), WhitelistConst.SOURCE_LEGACY, null));
            count += this.insert(WhitelistChannelMigration.entries(workspaceId, assetId, WhitelistConst.USAGE_SSH_CMD_DENY,
                WhitelistConst.ITEM_COMMAND, WhitelistChannelMigration.splitCommands(sshModel.getNotAllowedCommand()),
                WhitelistConst.SOURCE_LEGACY, null));
        }
        for (FtpModel ftpModel : ftpService.listByEntity(Entity.create(), false)) {
            String assetId = ftpModel.getMachineFtpId();
            String workspaceId = ftpModel.getWorkspaceId();
            if (StrUtil.hasEmpty(assetId, workspaceId)) {
                continue;
            }
            count += this.insert(WhitelistChannelMigration.entries(workspaceId, assetId, WhitelistConst.USAGE_FTP_FILE_DIR,
                WhitelistConst.ITEM_PATH, ftpModel.fileDirs(), WhitelistConst.SOURCE_LEGACY, null));
            count += this.insert(WhitelistChannelMigration.entries(workspaceId, assetId, WhitelistConst.USAGE_FTP_EDIT_SUFFIX,
                WhitelistConst.ITEM_SUFFIX, ftpModel.allowEditSuffix(), WhitelistConst.SOURCE_LEGACY, null));
        }
        // 资产级后缀作为全局默认值
        for (MachineSshModel machineSshModel : machineSshServer.listByEntity(Entity.create(), false)) {
            List<String> suffixes = StringUtil.jsonConvertArray(machineSshModel.getAllowEditSuffix(), String.class);
            count += this.insert(WhitelistChannelMigration.entries(ServerConst.WORKSPACE_GLOBAL, machineSshModel.getId(),
                WhitelistConst.USAGE_SSH_EDIT_SUFFIX, WhitelistConst.ITEM_SUFFIX, suffixes, WhitelistConst.SOURCE_LEGACY, null));
        }
        for (MachineFtpModel machineFtpModel : machineFtpServer.listByEntity(Entity.create(), false)) {
            List<String> suffixes = StringUtil.jsonConvertArray(machineFtpModel.getAllowEditSuffix(), String.class);
            count += this.insert(WhitelistChannelMigration.entries(ServerConst.WORKSPACE_GLOBAL, machineFtpModel.getId(),
                WhitelistConst.USAGE_FTP_EDIT_SUFFIX, WhitelistConst.ITEM_SUFFIX, suffixes, WhitelistConst.SOURCE_LEGACY, null));
        }
        return count;
    }

    private int insert(List<WhitelistGrantModel> models) {
        for (WhitelistGrantModel model : models) {
            // 迁移发生在启动阶段，没有登录用户；按系统身份落库，避免「没有对应的用户」
            if (StrUtil.isEmpty(model.getCreateUser())) {
                model.setCreateUser(UserModel.SYSTEM_ADMIN);
            }
            model.setModifyUser(UserModel.SYSTEM_ADMIN);
            whitelistGrantServer.insert(model);
        }
        return models.size();
    }

    /**
     * 通道某用途的生效值（GLOBAL 默认值 + 本空间条目，按作用域优先级合并）
     *
     * @param workspaceId 工作空间
     * @param assetId     通道资产 id
     * @param usage       用途
     * @return 生效值
     */
    public List<String> values(String workspaceId, String assetId, String usage) {
        return this.values(workspaceId, assetId, usage, null);
    }

    /**
     * 通道某用途的生效值，迁移未完成时回落到历史字段
     *
     * @param workspaceId 工作空间
     * @param assetId     通道资产 id
     * @param usage       用途
     * @param legacy      历史字段兜底值（迁移完成前使用）
     * @return 生效值
     */
    public List<String> values(String workspaceId, String assetId, String usage, Supplier<List<String>> legacy) {
        if (!this.migrated()) {
            // 启动迁移失败（或首次访问早于迁移）时补一次，仍然失败则回落到历史字段
            try {
                this.migrateIfNeeded();
            } catch (Exception e) {
                log.warn("whitelist channel grant migrate retry failed: {}", e.getMessage());
            }
        }
        if (StrUtil.isEmpty(assetId)) {
            return legacy == null ? new ArrayList<>() : CollUtil.emptyIfNull(legacy.get());
        }
        List<WhitelistGrantModel> rows = this.rows(workspaceId, assetId, usage);
        String itemType = this.itemTypeOf(usage);
        if (CollUtil.isEmpty(rows)) {
            // 迁移尚未完成（插入失败或首次启动）时保持升级前行为，避免通道授权突然全空
            if (!this.migrated() && legacy != null) {
                List<String> values = new ArrayList<>();
                for (String raw : CollUtil.emptyIfNull(legacy.get())) {
                    String value = WhitelistChannelMigration.normalize(itemType, raw);
                    if (StrUtil.isNotEmpty(value) && !values.contains(value)) {
                        values.add(value);
                    }
                }
                // 历史字段的顺序在不同数据库/记录里不一致，统一排序后返回，避免同一份配置在 H2 与 MySQL 上展示顺序不同
                Collections.sort(values);
                return values;
            }
            return new ArrayList<>();
        }
        List<WhitelistEntry> entries = new ArrayList<>();
        for (WhitelistGrantModel row : rows) {
            entries.add(new WhitelistEntry(WhitelistChannelMigration.normalize(itemType, row.getValue()), row.getUsage(), row.getScopeType(), row.getScopeId(),
                row.getWorkspaceId(), row.getMode(), row.getSource()));
        }
        List<WhitelistEntry> effective = WhitelistRules.applyPriority(entries);
        List<String> values = new ArrayList<>();
        for (WhitelistEntry entry : effective) {
            if (StrUtil.isNotEmpty(entry.getValue()) && !values.contains(entry.getValue())) {
                values.add(entry.getValue());
            }
        }
        // 条目读取顺序依赖数据库返回顺序（H2/MySQL/PG 各不相同），这里统一排序：展示与比较都更稳定
        Collections.sort(values);
        return values;
    }

    /**
     * 某通道某用途的原始条目（GLOBAL + 本空间）
     *
     * @param workspaceId 工作空间
     * @param assetId     通道资产 id
     * @param usage       用途
     * @return 条目
     */
    public List<WhitelistGrantModel> rows(String workspaceId, String assetId, String usage) {
        List<WhitelistGrantModel> rows = new ArrayList<>(this.rowsOf(workspaceId, assetId, usage));
        if (!StrUtil.equals(workspaceId, ServerConst.WORKSPACE_GLOBAL)) {
            rows.addAll(this.rowsOf(ServerConst.WORKSPACE_GLOBAL, assetId, usage));
        }
        return rows;
    }

    private String itemTypeOf(String usage) {
        if (WhitelistConst.USAGE_SSH_CMD_DENY.equals(usage)) {
            return WhitelistConst.ITEM_COMMAND;
        }
        if (WhitelistConst.USAGE_SSH_EDIT_SUFFIX.equals(usage) || WhitelistConst.USAGE_FTP_EDIT_SUFFIX.equals(usage)) {
            return WhitelistConst.ITEM_SUFFIX;
        }
        return WhitelistConst.ITEM_PATH;
    }

    private List<WhitelistGrantModel> rowsOf(String workspaceId, String assetId, String usage) {
        if (StrUtil.hasEmpty(workspaceId, assetId, usage)) {
            return new ArrayList<>();
        }
        Entity where = Entity.create();
        where.set("workspaceId", workspaceId);
        where.set("usage", usage);
        where.set("scopeType", WhitelistConst.SCOPE_ASSET);
        where.set("scopeId", assetId);
        return whitelistGrantServer.listByEntity(where, false);
    }

    /**
     * 通道目录（SSH）
     *
     * @param workspaceId 工作空间
     * @param assetId     资产 id
     * @param legacy      历史字段
     * @return 目录
     */
    public List<String> sshDirs(String workspaceId, String assetId, Supplier<List<String>> legacy) {
        return this.values(workspaceId, assetId, WhitelistConst.USAGE_SSH_FILE_DIR, legacy);
    }

    /**
     * 通道可编辑后缀（SSH）
     *
     * @param workspaceId 工作空间
     * @param assetId     资产 id
     * @param legacy      历史字段
     * @return 后缀
     */
    public List<String> sshSuffix(String workspaceId, String assetId, Supplier<List<String>> legacy) {
        return this.values(workspaceId, assetId, WhitelistConst.USAGE_SSH_EDIT_SUFFIX, legacy);
    }

    /**
     * 通道禁止命令
     *
     * @param workspaceId 工作空间
     * @param assetId     资产 id
     * @param legacy      历史字段
     * @return 命令片段
     */
    public List<String> sshDenyCommands(String workspaceId, String assetId, Supplier<List<String>> legacy) {
        return this.values(workspaceId, assetId, WhitelistConst.USAGE_SSH_CMD_DENY, legacy);
    }

    /**
     * 通道目录（FTP）
     *
     * @param workspaceId 工作空间
     * @param assetId     资产 id
     * @param legacy      历史字段
     * @return 目录
     */
    public List<String> ftpDirs(String workspaceId, String assetId, Supplier<List<String>> legacy) {
        return this.values(workspaceId, assetId, WhitelistConst.USAGE_FTP_FILE_DIR, legacy);
    }

    /**
     * 通道可编辑后缀（FTP）
     *
     * @param workspaceId 工作空间
     * @param assetId     资产 id
     * @param legacy      历史字段
     * @return 后缀
     */
    public List<String> ftpSuffix(String workspaceId, String assetId, Supplier<List<String>> legacy) {
        return this.values(workspaceId, assetId, WhitelistConst.USAGE_FTP_EDIT_SUFFIX, legacy);
    }

    /**
     * 当前空间内的 SSH/FTP 通道及其生效授权（授权管理「SSH/FTP 通道」页签数据源）
     *
     * @param workspaceId 工作空间
     * @return 通道行
     */
    public List<Map<String, Object>> channels(String workspaceId) {
        List<Map<String, Object>> rows = new ArrayList<>();
        Entity where = Entity.create();
        if (StrUtil.isNotEmpty(workspaceId)) {
            where.set("workspaceId", workspaceId);
        }
        for (SshModel sshModel : sshService.listByEntity(where, false)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("kind", "ssh");
            row.put("workspaceId", sshModel.getWorkspaceId());
            row.put("assetId", sshModel.getMachineSshId());
            row.put("recordId", sshModel.getId());
            row.put("name", sshModel.getName());
            row.put("assetName", this.assetName(sshModel.getMachineSshId(), true));
            row.put("fileDirs", this.sshDirs(sshModel.getWorkspaceId(), sshModel.getMachineSshId(), sshModel::fileDirs));
            row.put("allowEditSuffix", this.sshSuffix(sshModel.getWorkspaceId(), sshModel.getMachineSshId(), sshModel::allowEditSuffix));
            row.put("denyCommands", this.sshDenyCommands(sshModel.getWorkspaceId(), sshModel.getMachineSshId(),
                () -> WhitelistChannelMigration.splitCommands(sshModel.getNotAllowedCommand())));
            rows.add(row);
        }
        for (FtpModel ftpModel : ftpService.listByEntity(where, false)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("kind", "ftp");
            row.put("workspaceId", ftpModel.getWorkspaceId());
            row.put("assetId", ftpModel.getMachineFtpId());
            row.put("recordId", ftpModel.getId());
            row.put("name", ftpModel.getName());
            row.put("assetName", this.assetName(ftpModel.getMachineFtpId(), false));
            row.put("fileDirs", this.ftpDirs(ftpModel.getWorkspaceId(), ftpModel.getMachineFtpId(), ftpModel::fileDirs));
            row.put("allowEditSuffix", this.ftpSuffix(ftpModel.getWorkspaceId(), ftpModel.getMachineFtpId(), ftpModel::allowEditSuffix));
            row.put("denyCommands", new ArrayList<String>());
            rows.add(row);
        }
        return rows;
    }

    private String assetName(String assetId, boolean ssh) {
        if (StrUtil.isEmpty(assetId)) {
            return StrUtil.EMPTY;
        }
        if (ssh) {
            MachineSshModel model = machineSshServer.getByKey(assetId, false);
            return model == null ? StrUtil.EMPTY : model.getName();
        }
        MachineFtpModel model = machineFtpServer.getByKey(assetId, false);
        return model == null ? StrUtil.EMPTY : model.getName();
    }
}
