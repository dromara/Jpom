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
import org.dromara.jpom.common.Const;
import org.dromara.jpom.common.ServerConst;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.assets.model.MachineNodeModel;
import org.dromara.jpom.func.assets.server.MachineNodeServer;
import org.dromara.jpom.func.whitelist.WhitelistConst;
import org.dromara.jpom.func.whitelist.WhitelistEntry;
import org.dromara.jpom.func.whitelist.WhitelistRules;
import org.dromara.jpom.func.whitelist.model.WhitelistGrantModel;
import org.dromara.jpom.func.whitelist.server.WhitelistGrantServer;
import org.dromara.jpom.model.data.AgentWhitelist;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.data.ServerWhitelist;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.system.WhitelistDirectoryService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 授权解析服务：把「按工作空间配置的条目」解析成「某个空间在某台机器上实际可用的授权」。
 * <p>
 * 兼容底线：某个用途在该空间**尚未配置任何集中管理条目**时，读取历史来源（工作空间的
 * `OUTGIVING_WHITELIST-<ws>` / 插件端 `whitelistDirectory.json`），保证存量部署升级后行为不变。
 * 一旦开始配置条目，就以条目为准（历史值不再参与解析）。
 * </p>
 *
 * @author jpom
 * @since 2.11.17
 */
@Service
@Slf4j
public class WhitelistResolveService {

    private final WhitelistGrantServer whitelistGrantServer;
    private final NodeService nodeService;
    private final MachineNodeServer machineNodeServer;
    private final WhitelistLegacyService whitelistLegacyService;
    private final WhitelistDirectoryService whitelistDirectoryService;

    public WhitelistResolveService(WhitelistGrantServer whitelistGrantServer,
                                   NodeService nodeService,
                                   MachineNodeServer machineNodeServer,
                                   WhitelistLegacyService whitelistLegacyService,
                                   WhitelistDirectoryService whitelistDirectoryService) {
        this.whitelistGrantServer = whitelistGrantServer;
        this.nodeService = nodeService;
        this.machineNodeServer = machineNodeServer;
        this.whitelistLegacyService = whitelistLegacyService;
        this.whitelistDirectoryService = whitelistDirectoryService;
    }

    /**
     * 某空间在某台机器上、某个用途的生效条目
     *
     * @param workspaceId 工作空间
     * @param machineId   机器 id（可为空，表示只看空间级/分组级）
     * @param usage       用途
     * @return 生效条目
     */
    public List<WhitelistEntry> entries(String workspaceId, String machineId, String usage) {
        if (StrUtil.hasEmpty(workspaceId, usage)) {
            return new ArrayList<>();
        }
        if (WhitelistConst.channelUsage(usage)) {
            // 通道授权只按「空间 + 通道资产」解析（见 WhitelistChannelService），机器/空间维度不存在这类条目
            return new ArrayList<>();
        }
        String groupName = this.groupName(machineId);
        List<WhitelistGrantModel> effective = whitelistGrantServer.listEffective(workspaceId, machineId, groupName, usage);
        List<WhitelistEntry> entries = effective.stream()
            .filter(WhitelistGrantModel::enabled)
            .map(this::toEntry)
            .collect(Collectors.toList());
        // 跨空间基线：所有空间都生效
        List<WhitelistGrantModel> globalList = whitelistGrantServer.listEffective(ServerConst.WORKSPACE_GLOBAL, machineId, groupName, usage);
        globalList.stream()
            .filter(WhitelistGrantModel::enabled)
            .map(this::toEntry)
            .forEach(entries::add);
        if (CollUtil.isNotEmpty(entries)) {
            return WhitelistRules.applyPriority(entries);
        }
        // 读路径不做写库（独立验收 R3）：历史值由 push/refresh 前的 ensureImported 一次性落库
        return WhitelistRules.applyPriority(this.legacyEntries(workspaceId, machineId, usage));
    }

    /**
     * 同 {@link #entries}，但单用途失败不影响其它用途。
     * <p>
     * 「当前生效条目」会一次解析全部用途；机器离线时读取该机器的历史配置会抛连接异常，
     * 这时只跳过该用途，不能把整块列表打空。
     * </p>
     *
     * @param workspaceId 工作空间
     * @param machineId   机器
     * @param usage       用途
     * @return 生效条目（失败返回空列表）
     */
    public List<WhitelistEntry> entriesLenient(String workspaceId, String machineId, String usage) {
        try {
            return this.entries(workspaceId, machineId, usage);
        } catch (Exception e) {
            log.warn("resolve whitelist entries failed, workspace={} machine={} usage={}: {}", workspaceId, machineId, usage, e.getMessage());
            return new ArrayList<>();
        }
    }

    /**
     * 历史来源解析（未配置集中管理条目时的兼容路径）
     *
     * @param workspaceId 工作空间
     * @param machineId   机器
     * @param usage       用途
     * @return 条目
     */
    public List<WhitelistEntry> legacyEntries(String workspaceId, String machineId, String usage) {
        List<WhitelistEntry> entries = new ArrayList<>();
        if (WhitelistConst.channelUsage(usage)) {
            // 通道用途的历史值由 SSH/FTP 记录迁移写入，不在服务端参数里
            return entries;
        }
        if (WhitelistConst.serverUsage(usage)) {
            ServerWhitelist serverWhitelist = whitelistLegacyService.getLegacy(workspaceId);
            if (WhitelistConst.USAGE_OUTGIVING.equals(usage) || WhitelistConst.USAGE_RELEASE_PATH.equals(usage)) {
                CollUtil.emptyIfNull(serverWhitelist.getOutGiving()).forEach(value ->
                    entries.add(new WhitelistEntry(value, usage, WhitelistConst.SCOPE_SPACE, StrUtil.EMPTY, workspaceId, WhitelistConst.MODE_ADD, WhitelistConst.SOURCE_LEGACY)));
            } else if (WhitelistConst.USAGE_STATIC_DIR.equals(usage)) {
                CollUtil.emptyIfNull(serverWhitelist.staticDir()).forEach(value ->
                    entries.add(new WhitelistEntry(value, usage, WhitelistConst.SCOPE_SPACE, StrUtil.EMPTY, workspaceId, WhitelistConst.MODE_ADD, WhitelistConst.SOURCE_LEGACY)));
            } else if (WhitelistConst.USAGE_REMOTE_DOWNLOAD.equals(usage)) {
                CollUtil.emptyIfNull(serverWhitelist.getAllowRemoteDownloadHost()).forEach(value ->
                    entries.add(new WhitelistEntry(value, usage, WhitelistConst.SCOPE_SPACE, StrUtil.EMPTY, workspaceId, WhitelistConst.MODE_ADD, WhitelistConst.SOURCE_LEGACY)));
            }
            return entries;
        }
        // 机器级：读取插件端现状
        if (StrUtil.isEmpty(machineId)) {
            return entries;
        }
        MachineNodeModel machineNodeModel = machineNodeServer.getByKey(machineId);
        if (machineNodeModel == null) {
            return entries;
        }
        AgentWhitelist agentWhitelist = whitelistDirectoryService.getData(machineNodeModel);
        if (agentWhitelist == null) {
            return entries;
        }
        if (WhitelistConst.USAGE_FILE_EDIT_SUFFIX.equals(usage)) {
            CollUtil.emptyIfNull(agentWhitelist.getAllowEditSuffix()).forEach(value ->
                entries.add(new WhitelistEntry(value, usage, WhitelistConst.SCOPE_MACHINE, machineId, workspaceId, WhitelistConst.MODE_ADD, WhitelistConst.SOURCE_LEGACY)));
        } else {
            CollUtil.emptyIfNull(agentWhitelist.getProject()).forEach(value ->
                entries.add(new WhitelistEntry(value, usage, WhitelistConst.SCOPE_MACHINE, machineId, workspaceId, WhitelistConst.MODE_ADD, WhitelistConst.SOURCE_LEGACY)));
        }
        return entries;
    }

    /**
     * 该用途是否已启用集中管理（用于「未配置不改变历史行为」）
     *
     * @param workspaceId 工作空间
     * @param usage       用途
     * @return true 已配置
     */
    public boolean configured(String workspaceId, String usage) {
        if (whitelistGrantServer.configured(workspaceId, usage)) {
            return true;
        }
        // 全局基线也算已配置：否则只配了 GLOBAL 时二次校验会被整体跳过
        return whitelistGrantServer.configured(ServerConst.WORKSPACE_GLOBAL, usage);
    }

    /**
     * 把历史（插件端现状）一次性落成机器级条目，避免回退路径读可变文件导致的自我污染
     *
     * @param workspaceId 工作空间
     * @param machineId   机器
     * @param usage       用途
     * @param legacy      历史条目
     */
    private void importLegacy(String workspaceId, String machineId, String usage, List<WhitelistEntry> legacy) {
        String itemType = WhitelistConst.USAGE_FILE_EDIT_SUFFIX.equals(usage) ? WhitelistConst.ITEM_SUFFIX : WhitelistConst.ITEM_PATH;
        for (WhitelistEntry entry : legacy) {
            if (StrUtil.isEmpty(entry.getValue())) {
                continue;
            }
            WhitelistGrantModel model = new WhitelistGrantModel();
            model.setId(IdUtil.fastSimpleUUID());
            model.setWorkspaceId(workspaceId);
            model.setScopeType(WhitelistConst.SCOPE_MACHINE);
            model.setScopeId(machineId);
            model.setUsage(usage);
            model.setItemType(itemType);
            model.setValue(entry.getValue());
            model.setCharset(entry.getCharset());
            model.setMode(WhitelistConst.MODE_ADD);
            model.setEnabled(1);
            model.setSource(WhitelistConst.SOURCE_LEGACY);
            whitelistGrantServer.insert(model);
        }
    }

    /**
     * 判断值是否在授权内（目录按相等判定）
     *
     * @param workspaceId 工作空间
     * @param machineId   机器
     * @param usage       用途
     * @param value       待校验值
     * @return true 已授权
     */
    public boolean allowed(String workspaceId, String machineId, String usage, String value) {
        List<WhitelistEntry> entries = this.entries(workspaceId, machineId, usage);
        if (WhitelistConst.ITEM_HOST.equals(this.itemType(usage))) {
            return entries.stream().anyMatch(entry -> matchHost(value, entry.getValue()));
        }
        if (WhitelistConst.USAGE_FILE_EDIT_SUFFIX.equals(usage)) {
            return entries.stream().anyMatch(entry -> entry.getValue() != null && value != null && (value.equalsIgnoreCase(entry.getValue())
                || value.toLowerCase().endsWith("." + entry.getValue().toLowerCase())));
        }
        return WhitelistRules.containsPath(entries, value);
    }

    /**
     * 服务端二次校验入口（只在已配置集中管理时强制）
     *
     * @param workspaceId 工作空间
     * @param machineId   机器
     * @param usage       用途
     * @param value       待校验值
     */
    public void assertAllowed(String workspaceId, String machineId, String usage, String value) {
        if (!this.configured(workspaceId, usage)) {
            return;
        }
        if (this.allowed(workspaceId, machineId, usage, value)) {
            return;
        }
        throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.whitelist_not_authorized.7d2e"), value));
    }

    /**
     * 计算冲突建议：同一台机器上所有工作空间并集里，与新值存在父子关系的条目
     *
     * @param workspaceId 当前工作空间
     * @param machineId   机器
     * @param usage       用途
     * @param value       新值
     * @return 建议文案，无冲突返回 null
     */
    public String conflictSuggestion(String workspaceId, String machineId, String usage, String value) {
        if (StrUtil.isEmpty(machineId) || WhitelistConst.serverUsage(usage) || WhitelistConst.channelUsage(usage)) {
            return null;
        }
        List<WhitelistEntry> union = new ArrayList<>();
        for (String space : this.bindingWorkspaces(machineId)) {
            union.addAll(this.entries(space, machineId, usage));
        }
        // 同值跨空间合法，只拦父子包含 / 同后缀不同编码（与下发口径一致，独立验收 S1）
        List<WhitelistEntry> conflicts = WhitelistConst.USAGE_FILE_EDIT_SUFFIX.equals(usage)
            ? suffixConflicts(union, new WhitelistEntry(value, usage, null, null, workspaceId, null, null))
            : WhitelistRules.findContainmentConflicts(union, value);
        return WhitelistRules.suggestion(value, usage, conflicts, entry -> this.workspaceLabel(entry.getWorkspaceId(), machineId));
    }

    /**
     * 机器上某用途并集里的冲突（跨工作空间父子目录）
     *
     * @param machineId 机器
     * @param usage     用途
     * @return 冲突说明，空表示无冲突
     */
    public List<String> conflictList(String machineId, String usage) {
        List<String> result = new ArrayList<>();
        List<WhitelistEntry> union = new ArrayList<>();
        for (String space : this.bindingWorkspaces(machineId)) {
            union.addAll(this.entries(space, machineId, usage));
        }
        for (WhitelistEntry entry : union) {
            List<WhitelistEntry> others = new ArrayList<>(union);
            others.remove(entry);
            // 同值跨空间是合法的，只拦父子包含（独立验收 R1）
            List<WhitelistEntry> conflicts = StrUtil.equals(usage, WhitelistConst.USAGE_FILE_EDIT_SUFFIX)
                ? suffixConflicts(others, entry)
                : WhitelistRules.findContainmentConflicts(others, entry.getValue());
            if (CollUtil.isNotEmpty(conflicts)) {
                String suggestion = WhitelistRules.suggestion(entry.getValue(), usage, conflicts, e -> this.workspaceLabel(e.getWorkspaceId(), machineId));
                if (StrUtil.isNotEmpty(suggestion) && !result.contains(suggestion)) {
                    result.add(suggestion);
                }
            }
        }
        return result;
    }

    /**
     * 后缀冲突：同一后缀配了不同编码才算冲突
     *
     * @param others 其它条目
     * @param entry  当前条目
     * @return 冲突条目
     */
    public static List<WhitelistEntry> suffixConflicts(List<WhitelistEntry> others, WhitelistEntry entry) {
        List<WhitelistEntry> result = new ArrayList<>();
        String suffix = suffixOf(entry.getValue());
        String charset = charsetOf(entry.getValue());
        for (WhitelistEntry other : others) {
            if (!StrUtil.equalsIgnoreCase(suffixOf(other.getValue()), suffix)) {
                continue;
            }
            if (!StrUtil.equalsIgnoreCase(charsetOf(other.getValue()), charset)) {
                result.add(other);
            }
        }
        return result;
    }

    static String suffixOf(String value) {
        if (StrUtil.isEmpty(value)) {
            return StrUtil.EMPTY;
        }
        return StrUtil.subBefore(value, StrUtil.AT, false);
    }

    static String charsetOf(String value) {
        if (StrUtil.isEmpty(value) || !StrUtil.contains(value, StrUtil.AT)) {
            return StrUtil.EMPTY;
        }
        return StrUtil.subAfter(value, StrUtil.AT, true);
    }

    /**
     * 空间级保存前的冲突预检查：把该空间绑定机器的其它空间条目与候选值比对
     *
     * @param workspaceId 工作空间
     * @param usage       用途
     * @param value       候选值
     * @return 建议文案，无冲突返回 null
     */
    public String spaceConflictSuggestion(String workspaceId, String usage, String value) {
        if (StrUtil.isEmpty(value) || WhitelistConst.serverUsage(usage) || WhitelistConst.channelUsage(usage)) {
            return null;
        }
        Entity where = Entity.create();
        where.set("workspaceId", workspaceId);
        List<NodeModel> nodes = nodeService.listByEntity(where, false);
        for (NodeModel node : nodes) {
            String machineId = node.getMachineId();
            if (StrUtil.isEmpty(machineId)) {
                continue;
            }
            List<WhitelistEntry> others = new ArrayList<>();
            for (String space : this.bindingWorkspaces(machineId)) {
                if (StrUtil.equals(space, workspaceId)) {
                    continue;
                }
                others.addAll(this.entries(space, machineId, usage));
            }
            List<WhitelistEntry> conflicts = WhitelistConst.USAGE_FILE_EDIT_SUFFIX.equals(usage)
                ? suffixConflicts(others, new WhitelistEntry(value, usage, null, null, workspaceId, null, null))
                : WhitelistRules.findContainmentConflicts(others, value);
            if (CollUtil.isNotEmpty(conflicts)) {
                return WhitelistRules.suggestion(value, usage, conflicts, e -> this.workspaceLabel(e.getWorkspaceId(), machineId));
            }
        }
        return null;
    }

    /**
     * 分组级保存前的冲突预检查：把该分组内每台机器的其它空间条目与候选值比对
     *
     * @param workspaceId 当前工作空间
     * @param groupName   机器分组名
     * @param usage       用途
     * @param value       候选值
     * @return 建议文案，无冲突返回 null
     */
    public String groupConflictSuggestion(String workspaceId, String groupName, String usage, String value) {
        if (StrUtil.isEmpty(groupName) || StrUtil.isEmpty(value) || WhitelistConst.serverUsage(usage) || WhitelistConst.channelUsage(usage)) {
            return null;
        }
        Entity where = Entity.create();
        where.set("groupName", groupName);
        List<MachineNodeModel> machines = machineNodeServer.listByEntity(where, false);
        for (MachineNodeModel machine : CollUtil.emptyIfNull(machines)) {
            String machineId = machine.getId();
            List<WhitelistEntry> others = new ArrayList<>();
            for (String space : this.bindingWorkspaces(machineId)) {
                if (StrUtil.equals(space, workspaceId)) {
                    continue;
                }
                others.addAll(this.entries(space, machineId, usage));
            }
            List<WhitelistEntry> conflicts = WhitelistConst.USAGE_FILE_EDIT_SUFFIX.equals(usage)
                ? suffixConflicts(others, new WhitelistEntry(value, usage, null, null, workspaceId, null, null))
                : WhitelistRules.findContainmentConflicts(others, value);
            if (CollUtil.isNotEmpty(conflicts)) {
                return WhitelistRules.suggestion(value, usage, conflicts, e -> this.workspaceLabel(e.getWorkspaceId(), machineId));
            }
        }
        return null;
    }

    /**
     * 某个「作用域 + 用途」当前已经存在的值（用于「存量值重复保存不拦」）
     * <p>
     * 尚未配置任何条目时把历史来源也算作已存在：存量部署里已经生效的值，用户再次保存时不能被冲突检查挡住，
     * 否则「改个备注 / 原样再提交一次」就会失败。
     * </p>
     *
     * @param workspaceId 工作空间
     * @param usage       用途
     * @param scopeType   作用域
     * @param scopeId     作用域 id
     * @return 已存在的值
     */
    public List<String> existingValues(String workspaceId, String usage, String scopeType, String scopeId) {
        List<String> values = new ArrayList<>();
        if (StrUtil.hasEmpty(workspaceId, usage)) {
            return values;
        }
        List<WhitelistGrantModel> grants = whitelistGrantServer.listByUsage(workspaceId, usage);
        for (WhitelistGrantModel grant : grants) {
            if (!StrUtil.equals(grant.getScopeType(), scopeType)) {
                continue;
            }
            if (!StrUtil.equals(StrUtil.nullToEmpty(grant.getScopeId()), StrUtil.nullToEmpty(scopeId))) {
                continue;
            }
            if (StrUtil.isNotEmpty(grant.getValue())) {
                values.add(grant.getValue());
            }
        }
        if (grants.isEmpty()) {
            for (WhitelistEntry entry : this.legacyEntries(workspaceId, null, usage)) {
                if (StrUtil.isNotEmpty(entry.getValue())) {
                    values.add(entry.getValue());
                }
            }
        }
        return values;
    }

    /**
     * 只对「本次新增的值」做跨空间冲突预检查（已存在的值放行）
     *
     * @param workspaceId 工作空间
     * @param usage       用途
     * @param scopeType   作用域
     * @param scopeId     作用域 id（机器 id / 分组名，空间级为空）
     * @param values      本次提交的值
     * @return 冲突建议列表（空表示无冲突）
     */
    public List<String> newConflicts(String workspaceId, String usage, String scopeType, String scopeId, List<String> values) {
        List<String> result = new ArrayList<>();
        if (CollUtil.isEmpty(values) || WhitelistConst.serverUsage(usage) || WhitelistConst.channelUsage(usage)) {
            return result;
        }
        List<String> existing = this.existingValues(workspaceId, usage, scopeType, scopeId);
        for (String value : WhitelistRules.newValues(values, existing)) {
            String suggestion;
            if (WhitelistConst.SCOPE_SPACE.equals(scopeType)) {
                suggestion = this.spaceConflictSuggestion(workspaceId, usage, value);
            } else if (WhitelistConst.SCOPE_GROUP.equals(scopeType)) {
                suggestion = this.groupConflictSuggestion(workspaceId, scopeId, usage, value);
            } else {
                suggestion = this.conflictSuggestion(workspaceId, scopeId, usage, value);
            }
            if (StrUtil.isNotEmpty(suggestion) && !result.contains(suggestion)) {
                result.add(suggestion);
            }
        }
        return result;
    }

    /**
     * 下发/刷新前，把「该机器各绑定空间仍无条目」的历史值一次性落库（写操作，只在写路径调用）
     *
     * @param machineId 机器
     */
    public void ensureImported(String machineId) {
        if (StrUtil.isEmpty(machineId)) {
            return;
        }
        for (String space : this.bindingWorkspaces(machineId)) {
            for (String usage : new String[]{WhitelistConst.USAGE_PROJECT_PATH, WhitelistConst.USAGE_PROJECT_LOG, WhitelistConst.USAGE_FILE_EDIT_SUFFIX}) {
                if (whitelistGrantServer.configured(space, usage)) {
                    continue;
                }
                List<WhitelistEntry> legacy = this.legacyEntries(space, machineId, usage);
                if (CollUtil.isNotEmpty(legacy)) {
                    this.importLegacy(space, machineId, usage, legacy);
                }
            }
        }
    }

    /**
     * 机器上 M 类用途的并集（跨全部绑定工作空间 + 全局基线），用于下发
     *
     * @param machineId 机器
     * @param usage     用途
     * @return 值列表（去重）
     */
    public List<String> machineUnion(String machineId, String usage) {
        Set<String> values = new LinkedHashSet<>();
        for (String space : this.bindingWorkspaces(machineId)) {
            for (WhitelistEntry entry : this.entries(space, machineId, usage)) {
                if (StrUtil.isNotEmpty(entry.getValue())) {
                    values.add(entry.getValue());
                }
            }
        }
        return new ArrayList<>(values);
    }

    /**
     * 机器被哪些工作空间的节点绑定
     *
     * @param machineId 机器
     * @return 工作空间 id
     */
    public List<String> bindingWorkspaces(String machineId) {
        if (StrUtil.isEmpty(machineId)) {
            return new ArrayList<>();
        }
        Entity where = Entity.create();
        where.set("machineId", machineId);
        List<NodeModel> nodes = nodeService.listByEntity(where, false);
        Set<String> spaces = new LinkedHashSet<>();
        for (NodeModel node : nodes) {
            if (StrUtil.isNotEmpty(node.getWorkspaceId())) {
                spaces.add(node.getWorkspaceId());
            }
        }
        if (spaces.isEmpty()) {
            spaces.add(Const.WORKSPACE_DEFAULT_ID);
        }
        return new ArrayList<>(spaces);
    }

    private String groupName(String machineId) {
        if (StrUtil.isEmpty(machineId)) {
            return null;
        }
        MachineNodeModel machineNodeModel = machineNodeServer.getByKey(machineId, false);
        return machineNodeModel == null ? null : machineNodeModel.getGroupName();
    }

    private String workspaceLabel(String workspaceId, String machineId) {
        if (StrUtil.equals(workspaceId, ServerConst.WORKSPACE_GLOBAL)) {
            return "全局基线";
        }
        return StrUtil.emptyToDefault(workspaceId, "未知空间");
    }

    /**
     * 下载地址是否命中一条 HOST 白名单（边界匹配，防 userinfo / 子域后缀绕过）
     *
     * @param url   下载地址
     * @param allow 白名单条目
     * @return true 命中
     */
    static boolean matchHost(String url, String allow) {
        String target = StrUtil.trimToEmpty(url);
        String prefix = StrUtil.trimToEmpty(allow);
        if (StrUtil.isEmpty(target) || StrUtil.isEmpty(prefix)) {
            return false;
        }
        if (!StrUtil.startWithIgnoreCase(target, prefix)) {
            return false;
        }
        if (StrUtil.endWith(prefix, StrUtil.SLASH)) {
            return true;
        }
        String rest = StrUtil.subSuf(target, prefix.length());
        if (StrUtil.isEmpty(rest)) {
            return true;
        }
        char first = rest.charAt(0);
        return first == '/' || first == '?' || first == '#';
    }

    private String itemType(String usage) {
        if (WhitelistConst.USAGE_REMOTE_DOWNLOAD.equals(usage)) {
            return WhitelistConst.ITEM_HOST;
        }
        if (WhitelistConst.USAGE_FILE_EDIT_SUFFIX.equals(usage)) {
            return WhitelistConst.ITEM_SUFFIX;
        }
        return WhitelistConst.ITEM_PATH;
    }

    private WhitelistEntry toEntry(WhitelistGrantModel model) {
        WhitelistEntry entry = new WhitelistEntry(model.getValue(), model.getUsage(), model.getScopeType(), model.getScopeId(),
            model.getWorkspaceId(), model.getMode(), model.getSource());
        entry.setCharset(model.getCharset());
        return entry;
    }
}
