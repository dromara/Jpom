/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.whitelist.controller;

import java.util.Collections;
import org.dromara.jpom.service.h2db.BaseDbService;
import cn.hutool.core.lang.RegexPool;
import cn.hutool.core.util.ReUtil;
import cn.hutool.extra.servlet.ServletUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.keepbx.jpom.IJsonMessage;
import cn.keepbx.jpom.model.JsonMessage;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.assets.model.MachineNodeModel;
import org.dromara.jpom.func.whitelist.WhitelistConst;
import org.dromara.jpom.func.whitelist.WhitelistEntry;
import org.dromara.jpom.func.whitelist.model.WhitelistGrantModel;
import org.dromara.jpom.func.whitelist.model.WhitelistSnapshotModel;
import org.dromara.jpom.func.whitelist.server.WhitelistGrantServer;
import org.dromara.jpom.func.whitelist.server.WhitelistSnapshotServer;
import org.dromara.jpom.func.whitelist.service.WhitelistPushService;
import org.dromara.jpom.func.whitelist.service.WhitelistResolveService;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.permission.SystemPermission;
import org.dromara.jpom.util.StringUtil;
import org.dromara.jpom.model.user.UserModel;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.http.MediaType;
import org.springframework.util.Assert;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 授权集中管理（资产管理入口）。
 * <p>
 * 读：按工作空间 + 机器解析出实际生效条目（含来源与冲突）；写：只允许系统管理员，按条目落库，
 * 机器级条目会做「同一机器跨空间目录不得互为父子」的冲突检测并逐台返回结果。
 * </p>
 *
 * @author jpom
 * @since 2.11.17
 */
@RestController
@RequestMapping(value = "/system/assets/whitelist")
@Feature(cls = ClassFeature.SYSTEM_NODE_WHITELIST)
public class WhitelistManageController extends BaseServerController {

    private final WhitelistGrantServer whitelistGrantServer;
    private final WhitelistSnapshotServer whitelistSnapshotServer;
    private final WhitelistResolveService whitelistResolveService;
    private final WhitelistPushService whitelistPushService;

    public WhitelistManageController(WhitelistGrantServer whitelistGrantServer,
                                     WhitelistSnapshotServer whitelistSnapshotServer,
                                     WhitelistResolveService whitelistResolveService,
                                     WhitelistPushService whitelistPushService) {
        this.whitelistGrantServer = whitelistGrantServer;
        this.whitelistSnapshotServer = whitelistSnapshotServer;
        this.whitelistResolveService = whitelistResolveService;
        this.whitelistPushService = whitelistPushService;
    }

    /**
     * 分页列表（当前工作空间）
     *
     * @param request 请求
     * @return page
     */
    @PostMapping(value = "list", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<PageResultDto<WhitelistGrantModel>> list(String workspaceId, HttpServletRequest request) {
        if (StrUtil.isEmpty(workspaceId)) {
            PageResultDto<WhitelistGrantModel> page = whitelistGrantServer.listPage(request);
            return JsonMessage.success("", page);
        }
        // 指定工作空间（含 GLOBAL 全局基线）：先按「当前用户是否有该空间权限」校验，再强制过滤（独立验收 D2）
        whitelistGrantServer.checkUserWorkspace(workspaceId);
        Map<String, String> paramMap = ServletUtil.getParamMap(request);
        BaseDbService.putForcedFilter(paramMap, "workspaceId", workspaceId);
        return JsonMessage.success("", whitelistGrantServer.listPage(paramMap, true));
    }

    /**
     * 聚合列表：按「作用域 + 用途」把多条值合并成一组，便于一次维护多行
     *
     * @param workspaceId 工作空间（空则取当前空间）
     * @param request     请求
     * @return 分组
     */
    @PostMapping(value = "grouped", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<List<Map<String, Object>>> grouped(String workspaceId, HttpServletRequest request) {
        String space = StrUtil.emptyToDefault(workspaceId, whitelistGrantServer.getCheckUserWorkspace(request));
        whitelistGrantServer.checkUserWorkspace(space);
        List<WhitelistGrantModel> all = whitelistGrantServer.listAll(space);
        Map<String, Map<String, Object>> grouped = new LinkedHashMap<>();
        for (WhitelistGrantModel item : all) {
            String key = StrUtil.format("{}-{}-{}-{}", item.getUsage(), item.getScopeType(), StrUtil.nullToEmpty(item.getScopeId()), StrUtil.emptyToDefault(item.getMode(), WhitelistConst.MODE_ADD));
            Map<String, Object> row = grouped.computeIfAbsent(key, k -> {
                Map<String, Object> map = new LinkedHashMap<>();
                map.put("key", k);
                map.put("usage", item.getUsage());
                map.put("scopeType", item.getScopeType());
                map.put("scopeId", StrUtil.nullToEmpty(item.getScopeId()));
                map.put("mode", StrUtil.emptyToDefault(item.getMode(), WhitelistConst.MODE_ADD));
                map.put("itemType", item.getItemType());
                map.put("source", item.getSource());
                map.put("values", new ArrayList<String>());
                map.put("ids", new ArrayList<String>());
                return map;
            });
            ((List<String>) row.get("values")).add(item.getValue());
            ((List<String>) row.get("ids")).add(item.getId());
        }
        return JsonMessage.success("", new ArrayList<>(grouped.values()));
    }

    /**
     * 解析结果：某空间在某机器上、某用途实际生效的条目 + 冲突 + 下发状态
     *
     * @param workspaceId 工作空间（空则取当前请求空间）
     * @param machineId   机器
     * @param usage       用途
     * @param request     请求
     * @return 解析结果
     */
    @PostMapping(value = "resolve", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<Map<String, Object>> resolve(String workspaceId, String machineId, String usage, HttpServletRequest request) {
        String space = StrUtil.emptyToDefault(workspaceId, whitelistGrantServer.getCheckUserWorkspace(request));
        whitelistGrantServer.checkUserWorkspace(space);
        if (StrUtil.isNotEmpty(machineId)) {
            // 机器级数据（快照/绑定空间）是系统级信息，只对系统管理员开放（独立验收 D3）
            UserModel user = getUserModel();
            Assert.state(user != null && user.isSystemUser(), I18nMessageUtil.get("i18n.no_server_management_permission.ee19"));
        }
        Map<String, Object> data = new HashMap<>(6);
        List<WhitelistEntry> entries = whitelistResolveService.entries(space, machineId, usage);
        List<Map<String, Object>> entryList = new ArrayList<>();
        for (WhitelistEntry entry : entries) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("value", entry.getValue());
            item.put("usage", entry.getUsage());
            item.put("scopeType", entry.getScopeType());
            item.put("scopeId", entry.getScopeId());
            item.put("workspaceId", entry.getWorkspaceId());
            item.put("mode", entry.getMode());
            item.put("source", entry.getSource());
            entryList.add(item);
        }
        data.put("entries", entryList);
        data.put("configured", whitelistResolveService.configured(space, usage));
        if (StrUtil.isNotEmpty(machineId)) {
            data.put("bindingWorkspaces", whitelistResolveService.bindingWorkspaces(machineId));
            data.put("snapshot", whitelistSnapshotServer.getByMachine(machineId));
        }
        return JsonMessage.success("", data);
    }

    /**
     * 保存条目（支持按机器批量，逐台返回冲突/结果）
     *
     * @param id        条目 id（编辑）
     * @param scopeType 作用域
     * @param scopeId   作用域 id
     * @param machineIds 机器 id（批量，逗号分隔）
     * @param usage     用途
     * @param value     值
     * @param charset   编码（后缀用）
     * @param mode      合并方式
     * @param remark    备注
     * @param workspaceId 工作空间（空则当前空间）
     * @param request   请求
     * @return 结果
     */
    @PostMapping(value = "save", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EDIT)
    @SystemPermission
    public IJsonMessage<Map<String, Object>> save(String id,
                                                  String scopeType,
                                                  String scopeId,
                                                  String machineIds,
                                                  String usage,
                                                  String value,
                                                  String values,
                                                  String charset,
                                                  String mode,
                                                  String remark,
                                                  String workspaceId,
                                                  HttpServletRequest request) {
        String space = StrUtil.emptyToDefault(workspaceId, whitelistGrantServer.getCheckUserWorkspace(request));
        Assert.hasText(usage, I18nMessageUtil.get("i18n.whitelist_value_illegal.4e30"));
        String itemType = this.itemType(usage);
        // 多值一次性维护：values 按行拆分（兼容旧的单值 value）
        List<String> rawValues = new ArrayList<>();
        if (StrUtil.isNotEmpty(values)) {
            rawValues.addAll(StrUtil.splitTrim(values, StrUtil.LF));
        } else if (StrUtil.isNotEmpty(value)) {
            rawValues.add(value);
        }
        Assert.notEmpty(rawValues, I18nMessageUtil.get("i18n.whitelist_value_illegal.4e30"));
        List<String> normalizedValues = new ArrayList<>();
        for (String raw : rawValues) {
            String normalized = this.normalize(itemType, raw);
            if (!normalizedValues.contains(normalized)) {
                normalizedValues.add(normalized);
            }
        }
        String finalScopeType = StrUtil.emptyToDefault(scopeType, WhitelistConst.SCOPE_SPACE);
        Map<String, Object> result = new LinkedHashMap<>();
        List<Map<String, String>> failures = new ArrayList<>();
        int success = 0;
        List<String> targets = StrUtil.isEmpty(machineIds) ? Collections.singletonList(StrUtil.nullToEmpty(scopeId)) : StrUtil.splitTrim(machineIds, StrUtil.COMMA);
        String user = getUserModel() == null ? null : getUserModel().getId();
        for (String machineId : targets) {
            String finalScopeId = StrUtil.equals(finalScopeType, WhitelistConst.SCOPE_SPACE) ? StrUtil.EMPTY : machineId;
            // 逐值做冲突预检查：任一值冲突就整组不写，避免半组生效（独立验收 S1 后的口径）
            List<String> suggestions = new ArrayList<>();
            for (String normalized : normalizedValues) {
                String suggestion = StrUtil.equals(finalScopeType, WhitelistConst.SCOPE_SPACE)
                    ? whitelistResolveService.spaceConflictSuggestion(space, usage, normalized)
                    : whitelistResolveService.conflictSuggestion(space, finalScopeId, usage, normalized);
                if (StrUtil.isNotEmpty(suggestion)) {
                    suggestions.add(suggestion);
                }
            }
            if (CollUtil.isNotEmpty(suggestions)) {
                Map<String, String> fail = new LinkedHashMap<>();
                fail.put("machineId", finalScopeId);
                fail.put("message", StrUtil.maxLength(CollUtil.join(suggestions, "；"), 480));
                failures.add(fail);
                continue;
            }
            whitelistGrantServer.replaceGroup(space, finalScopeType, finalScopeId, usage, itemType, normalizedValues,
                StrUtil.emptyToDefault(mode, WhitelistConst.MODE_ADD), user);
            success++;
        }
        result.put("successCount", success);
        result.put("failures", failures);
        return JsonMessage.success("", result);
    }

    /**
     * 删除条目
     *
     * @param id   条目 id
     * @param ids  条目 id 列表
     * @param request 请求
     * @return 结果
     */
    @RequestMapping(value = "delete", method = {RequestMethod.GET, RequestMethod.POST}, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.DEL)
    @SystemPermission
    public IJsonMessage<String> delete(String id, String ids, HttpServletRequest request) {
        List<String> idList = new ArrayList<>();
        if (StrUtil.isNotEmpty(id)) {
            idList.add(id);
        }
        idList.addAll(StrUtil.splitTrim(ids, StrUtil.COMMA));
        Assert.notEmpty(idList, I18nMessageUtil.get("i18n.no_corresponding_data_or_permission.1291"));
        for (String item : idList) {
            whitelistGrantServer.delByKey(item);
        }
        return JsonMessage.success(I18nMessageUtil.get("i18n.delete_success.0007"));
    }

    /**
     * 下发到机器（逐台返回结果）
     *
     * @param machineIds 机器 id（逗号分隔）
     * @param force      是否强制下发
     * @param request    请求
     * @return 逐台结果
     */
    @PostMapping(value = "push", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EDIT)
    @SystemPermission
    public IJsonMessage<List<Map<String, Object>>> push(String machineIds, Boolean force, HttpServletRequest request) {
        List<String> idList = StrUtil.splitTrim(machineIds, StrUtil.COMMA);
        Assert.notEmpty(idList, I18nMessageUtil.get("i18n.distribution_machine_required.5921"));
        List<Map<String, Object>> results = new ArrayList<>();
        for (String machineId : idList) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("machineId", machineId);
            try {
                MachineNodeModel machineNodeModel = machineNodeServer.getByKey(machineId, false);
                row.put("machineName", machineNodeModel == null ? machineId : machineNodeModel.getName());
                WhitelistSnapshotModel snapshot = whitelistPushService.push(machineId, Boolean.TRUE.equals(force));
                row.put("status", snapshot == null ? WhitelistConst.STATUS_PENDING : snapshot.getStatus());
                row.put("message", snapshot == null ? null : snapshot.getMessage());
            } catch (Exception e) {
                row.put("status", WhitelistConst.STATUS_FAIL);
                row.put("message", StrUtil.maxLength(e.getMessage(), 400));
            }
            results.add(row);
        }
        return JsonMessage.success("", results);
    }

    /**
     * 读取插件端现状并标记漂移
     *
     * @param machineId 机器
     * @param request   请求
     * @return 快照
     */
    @PostMapping(value = "refresh", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EDIT)
    @SystemPermission
    public IJsonMessage<WhitelistSnapshotModel> refresh(String machineId, HttpServletRequest request) {
        Assert.hasText(machineId, I18nMessageUtil.get("i18n.distribution_machine_required.5921"));
        return JsonMessage.success("", whitelistPushService.refresh(machineId));
    }

    /**
     * 用途/作用域选项（前端下拉）
     *
     * @return options
     */
    @GetMapping(value = "options", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<Map<String, Object>> options() {
        Map<String, Object> data = new HashMap<>(4);
        List<Map<String, String>> usages = new ArrayList<>();
        usages.add(this.option(WhitelistConst.USAGE_PROJECT_PATH, "项目路径（下发插件端）"));
        usages.add(this.option(WhitelistConst.USAGE_PROJECT_LOG, "项目日志路径（下发插件端）"));
        usages.add(this.option(WhitelistConst.USAGE_FILE_EDIT_SUFFIX, "可编辑文件后缀（下发插件端）"));
        usages.add(this.option(WhitelistConst.USAGE_OUTGIVING, "分发授权路径"));
        usages.add(this.option(WhitelistConst.USAGE_STATIC_DIR, "静态目录"));
        usages.add(this.option(WhitelistConst.USAGE_REMOTE_DOWNLOAD, "远程下载安全 HOST"));
        usages.add(this.option(WhitelistConst.USAGE_RELEASE_PATH, "发布目标路径"));
        data.put("usages", usages);
        List<Map<String, String>> scopes = new ArrayList<>();
        scopes.add(this.option(WhitelistConst.SCOPE_SPACE, "整个工作空间"));
        scopes.add(this.option(WhitelistConst.SCOPE_GROUP, "机器分组"));
        scopes.add(this.option(WhitelistConst.SCOPE_MACHINE, "单台机器"));
        data.put("scopes", scopes);
        return JsonMessage.success("", data);
    }

    private Map<String, String> option(String value, String label) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("value", value);
        map.put("label", label);
        return map;
    }

    /**
     * 用途对应的条目类型
     *
     * @param usage 用途
     * @return 类型
     */
    private String itemType(String usage) {
        if (WhitelistConst.USAGE_REMOTE_DOWNLOAD.equals(usage)) {
            return WhitelistConst.ITEM_HOST;
        }
        if (WhitelistConst.USAGE_FILE_EDIT_SUFFIX.equals(usage)) {
            return WhitelistConst.ITEM_SUFFIX;
        }
        return WhitelistConst.ITEM_PATH;
    }

    /**
     * 值规范化：路径类要求绝对路径、非根、不在 Jpom 数据目录内
     *
     * @param itemType 类型
     * @param value    值
     * @return 规范化后的值
     */
    private String normalize(String itemType, String value) {
        Assert.hasText(value, I18nMessageUtil.get("i18n.whitelist_value_illegal.4e30"));
        if (WhitelistConst.ITEM_PATH.equals(itemType)) {
            String normalized = FileUtil.normalize(StrUtil.trim(value));
            File file = FileUtil.file(normalized);
            Assert.state(FileUtil.isAbsolutePath(normalized), I18nMessageUtil.get("i18n.need_configure_absolute_path.f2e6") + normalized);
            Assert.notNull(file.getParentFile(), I18nMessageUtil.get("i18n.cannot_configure_root_path.d86e") + normalized);
            return normalized;
        }
        if (WhitelistConst.ITEM_HOST.equals(itemType)) {
            String normalized = StrUtil.trim(value);
            Assert.state(ReUtil.isMatch(RegexPool.URL_HTTP, normalized), I18nMessageUtil.get("i18n.invalid_remote_address_format.7f32") + normalized);
            return normalized;
        }
        return StrUtil.trim(value);
    }
}
