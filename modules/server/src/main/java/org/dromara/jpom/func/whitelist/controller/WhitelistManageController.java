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
import cn.hutool.extra.servlet.JakartaServletUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.keepbx.jpom.IJsonMessage;
import cn.keepbx.jpom.model.JsonMessage;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.ServerConst;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.assets.model.MachineNodeModel;
import org.dromara.jpom.func.whitelist.WhitelistConst;
import org.dromara.jpom.func.whitelist.WhitelistEntry;
import org.dromara.jpom.func.whitelist.model.WhitelistGrantModel;
import org.dromara.jpom.func.whitelist.model.WhitelistSnapshotModel;
import org.dromara.jpom.func.whitelist.server.WhitelistGrantServer;
import org.dromara.jpom.func.whitelist.server.WhitelistSnapshotServer;
import org.dromara.jpom.func.whitelist.service.WhitelistChannelService;
import org.dromara.jpom.func.whitelist.service.WhitelistPushService;
import org.dromara.jpom.func.whitelist.service.WhitelistResolveService;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.permission.SystemPermission;
import org.dromara.jpom.common.interceptor.PermissionInterceptor;
import org.dromara.jpom.util.StringUtil;
import org.dromara.jpom.model.user.UserModel;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.http.MediaType;
import org.springframework.util.Assert;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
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

    /**
     * 列表/聚合接口的特殊工作空间值：全部空间（仅系统管理员）
     */
    private static final String ALL_WORKSPACE = "__ALL__";

    private final WhitelistGrantServer whitelistGrantServer;
    private final WhitelistSnapshotServer whitelistSnapshotServer;
    private final WhitelistResolveService whitelistResolveService;
    private final WhitelistPushService whitelistPushService;
    private final WhitelistChannelService whitelistChannelService;

    public WhitelistManageController(WhitelistGrantServer whitelistGrantServer,
                                     WhitelistSnapshotServer whitelistSnapshotServer,
                                     WhitelistResolveService whitelistResolveService,
                                     WhitelistPushService whitelistPushService,
                                     WhitelistChannelService whitelistChannelService) {
        this.whitelistGrantServer = whitelistGrantServer;
        this.whitelistSnapshotServer = whitelistSnapshotServer;
        this.whitelistResolveService = whitelistResolveService;
        this.whitelistPushService = whitelistPushService;
        this.whitelistChannelService = whitelistChannelService;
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
        Map<String, String> paramMap = JakartaServletUtil.getParamMap(request);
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
        List<WhitelistGrantModel> all;
        if (StrUtil.equals(workspaceId, ALL_WORKSPACE)) {
            // 资产管理是系统级视角：管理员不绑定「当前工作空间」，这里列出全部空间的条目，
            // 「工作空间」作为条目属性展示（而不是页面上下文过滤）
            UserModel user = getUserModel();
            Assert.state(user != null && user.isSystemUser(), I18nMessageUtil.get("i18n.no_server_management_permission.ee19"));
            all = whitelistGrantServer.list(false);
        } else {
            String space = StrUtil.emptyToDefault(workspaceId, whitelistGrantServer.getCheckUserWorkspace(request));
            whitelistGrantServer.checkUserWorkspace(space);
            all = whitelistGrantServer.listAll(space);
        }
        Map<String, Map<String, Object>> grouped = new LinkedHashMap<>();
        for (WhitelistGrantModel item : all) {
            String key = StrUtil.format("{}-{}-{}-{}-{}", StrUtil.nullToEmpty(item.getWorkspaceId()), item.getUsage(), item.getScopeType(), StrUtil.nullToEmpty(item.getScopeId()), StrUtil.emptyToDefault(item.getMode(), WhitelistConst.MODE_ADD));
            Map<String, Object> row = grouped.computeIfAbsent(key, k -> {
                Map<String, Object> map = new LinkedHashMap<>();
                map.put("key", k);
                map.put("workspaceId", StrUtil.nullToEmpty(item.getWorkspaceId()));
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
        // usage 为空表示「这台机器当前生效的全部条目」：机器抽屉的「当前生效条目」就是这么用的
        List<WhitelistEntry> entries = new ArrayList<>();
        if (StrUtil.isEmpty(usage)) {
            for (String usageItem : WhitelistConst.MACHINE_DIMENSION_USAGES) {
                // 逐用途容错：机器离线时只有该用途取不到历史值，不能整块打空
                entries.addAll(whitelistResolveService.entriesLenient(space, machineId, usageItem));
            }
        } else if (StrUtil.isNotEmpty(machineId)
            && (WhitelistConst.serverUsage(usage) || WhitelistConst.channelUsage(usage))) {
            // 显式按机器查「服务端校验型 / 通道用途」没有意义：这批条目与具体机器无关，返回空避免误导
            entries.clear();
        } else {
            entries.addAll(whitelistResolveService.entries(space, machineId, usage));
        }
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
        if (StrUtil.isEmpty(usage)) {
            boolean configured = false;
            for (String usageItem : WhitelistConst.MACHINE_DIMENSION_USAGES) {
                if (whitelistResolveService.configured(space, usageItem)) {
                    configured = true;
                    break;
                }
            }
            data.put("configured", configured);
        } else {
            data.put("configured", whitelistResolveService.configured(space, usage));
        }
        if (StrUtil.isNotEmpty(machineId)) {
            data.put("bindingWorkspaces", whitelistResolveService.bindingWorkspaces(machineId));
            data.put("snapshot", whitelistSnapshotServer.getByMachine(machineId));
        }
        return JsonMessage.success("", data);
    }

    /**
     * 机器视图：当前空间绑定到的机器 + 状态 + 生效条目计数（只读聚合，供页面「机器视图」表）
     *
     * @param workspaceId 工作空间（空则取当前请求空间）
     * @param request     请求
     * @return 每台机器一行
     */
    @PostMapping(value = "matrix", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<List<Map<String, Object>>> matrix(String workspaceId, HttpServletRequest request) {
        if (StrUtil.equals(workspaceId, ALL_WORKSPACE)) {
            // 资产管理视角：全部机器（不受「当前工作空间」影响）
            UserModel user = getUserModel();
            Assert.state(user != null && user.isSystemUser(), I18nMessageUtil.get("i18n.no_server_management_permission.ee19"));
            return JsonMessage.success("", whitelistPushService.matrixAll());
        }
        String space = StrUtil.emptyToDefault(workspaceId, whitelistGrantServer.getCheckUserWorkspace(request));
        if (StrUtil.equals(space, ServerConst.WORKSPACE_GLOBAL)) {
            // 全局基线不是真正的空间，机器视图按「当前请求空间」的绑定关系展示
            space = whitelistGrantServer.getCheckUserWorkspace(request);
        }
        whitelistGrantServer.checkUserWorkspace(space);
        return JsonMessage.success("", whitelistPushService.matrix(space));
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
        // 归属工作空间必须由调用方显式给出：资产管理是系统级页面，服务器不能替用户「猜」一个空间落库
        //（只靠前端必填不算校验）
        Assert.hasText(workspaceId, I18nMessageUtil.get("i18n.workspace_required.b3bd"));
        UserModel currentUser = getUserModel();
        // 演示账号不允许改授权（与旧入口口径一致，前端隐藏不算校验）
        Assert.state(currentUser == null || !currentUser.isDemoUser(), PermissionInterceptor.DEMO_TIP);
        String space = workspaceId;
        if (StrUtil.equals(space, ServerConst.WORKSPACE_GLOBAL)) {
            // 全局基线是资产级默认值，只允许系统管理员维护
            Assert.state(currentUser != null && currentUser.isSystemUser(), I18nMessageUtil.get("i18n.no_server_management_permission.ee19"));
        } else {
            whitelistGrantServer.checkUserWorkspace(space);
        }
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
        // 通道用途只能落在通道作用域上，否则条目永远不会被通道读取到
        if (WhitelistConst.channelUsage(usage)) {
            Assert.state(StrUtil.equals(finalScopeType, WhitelistConst.SCOPE_ASSET), I18nMessageUtil.get("i18n.whitelist_value_illegal.4e30"));
            Assert.hasText(scopeId, I18nMessageUtil.get("i18n.whitelist_value_illegal.4e30"));
        } else {
            // 反过来也要拦：通道作用域 + 非通道用途的条目永远不会被任何读取点消费
            Assert.state(!StrUtil.equals(finalScopeType, WhitelistConst.SCOPE_ASSET), I18nMessageUtil.get("i18n.whitelist_value_illegal.4e30"));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        List<Map<String, String>> failures = new ArrayList<>();
        int success = 0;
        List<String> targets = StrUtil.isEmpty(machineIds) ? Collections.singletonList(StrUtil.nullToEmpty(scopeId)) : StrUtil.splitTrim(machineIds, StrUtil.COMMA);
        String user = getUserModel() == null ? null : getUserModel().getId();
        for (String machineId : targets) {
            String finalScopeId = StrUtil.equals(finalScopeType, WhitelistConst.SCOPE_SPACE) ? StrUtil.EMPTY : machineId;
            // 逐值做冲突预检查：任一「新增值」冲突就整组不写，避免半组生效；已存在的值放行，
            // 否则存量部署里既有的跨空间父子会让「改个备注重新保存」直接失败
            List<String> suggestions = whitelistResolveService.newConflicts(space, usage, finalScopeType, finalScopeId, normalizedValues);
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
        String current = whitelistGrantServer.getCheckUserWorkspace(request);
        UserModel user = getUserModel();
        boolean systemUser = user != null && user.isSystemUser();
        for (String item : idList) {
            WhitelistGrantModel model = whitelistGrantServer.getByKey(item, false);
            Assert.notNull(model, I18nMessageUtil.get("i18n.no_corresponding_data_or_permission.1291"));
            // 系统管理员可在「全部空间」视图里维护任意空间条目；其它情况只允许当前空间或全局基线
            String owner = StrUtil.emptyToDefault(model.getWorkspaceId(), current);
            Assert.state(systemUser || StrUtil.equals(owner, current) || StrUtil.equals(owner, ServerConst.WORKSPACE_GLOBAL),
                I18nMessageUtil.get("i18n.no_corresponding_data_or_permission.1291"));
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
    public IJsonMessage<List<Map<String, Object>>> push(String machineIds, String workspaceId, Boolean force, HttpServletRequest request) {
        List<String> idList = StrUtil.splitTrim(machineIds, StrUtil.COMMA);
        if (CollUtil.isEmpty(idList) && StrUtil.isNotEmpty(workspaceId)) {
            // 按工作空间下发：机器由「该空间绑定的节点」反查，解决空间级条目无机器可选的问题
            String space = StrUtil.equals(workspaceId, ServerConst.WORKSPACE_GLOBAL)
                ? whitelistGrantServer.getCheckUserWorkspace(request)
                : workspaceId;
            whitelistGrantServer.checkUserWorkspace(space);
            return JsonMessage.success("", whitelistPushService.pushWorkspace(space));
        }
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
    /**
     * 当前空间内的 SSH/FTP 通道及其生效授权（「SSH/FTP 通道」页签数据源）
     *
     * @param workspaceId 工作空间（空则取当前请求空间）
     * @param request     请求
     * @return 通道行
     */
    @PostMapping(value = "channels", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<List<Map<String, Object>>> channels(String workspaceId, HttpServletRequest request) {
        if (StrUtil.isEmpty(workspaceId)) {
            // 资产管理是系统级页面：系统管理员可看全部空间的通道；其他用户只看自己当前空间
            UserModel user = getUserModel();
            if (user != null && user.isSystemUser()) {
                return JsonMessage.success("", whitelistChannelService.channels(null));
            }
            workspaceId = whitelistGrantServer.getCheckUserWorkspace(request);
        }
        whitelistGrantServer.checkUserWorkspace(workspaceId);
        return JsonMessage.success("", whitelistChannelService.channels(workspaceId));
    }

    @GetMapping(value = "options", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<Map<String, Object>> options() {
        Map<String, Object> data = new HashMap<>(4);
        List<Map<String, String>> usages = new ArrayList<>();
        usages.add(this.option(WhitelistConst.USAGE_PROJECT_PATH, "项目路径（下发插件端）", "i18n_wl_usage_project_path"));
        usages.add(this.option(WhitelistConst.USAGE_PROJECT_LOG, "项目日志路径（下发插件端）", "i18n_wl_usage_project_log"));
        usages.add(this.option(WhitelistConst.USAGE_FILE_EDIT_SUFFIX, "可编辑文件后缀（下发插件端）", "i18n_wl_usage_suffix"));
        usages.add(this.option(WhitelistConst.USAGE_OUTGIVING, "分发授权路径", "i18n_wl_usage_outgiving"));
        usages.add(this.option(WhitelistConst.USAGE_STATIC_DIR, "静态目录", "i18n_wl_usage_static_dir"));
        usages.add(this.option(WhitelistConst.USAGE_REMOTE_DOWNLOAD, "远程下载安全 HOST", "i18n_wl_usage_remote_download"));
        usages.add(this.option(WhitelistConst.USAGE_RELEASE_PATH, "发布目标路径", "i18n_wl_usage_release_path"));
        usages.add(this.option(WhitelistConst.USAGE_SSH_FILE_DIR, "SSH 可用目录", "i18n_wl_usage_ssh_file_dir"));
        usages.add(this.option(WhitelistConst.USAGE_SSH_EDIT_SUFFIX, "SSH 可编辑后缀", "i18n_wl_usage_ssh_edit_suffix"));
        usages.add(this.option(WhitelistConst.USAGE_SSH_CMD_DENY, "SSH 禁止命令", "i18n_wl_usage_ssh_cmd_deny"));
        usages.add(this.option(WhitelistConst.USAGE_FTP_FILE_DIR, "FTP 可用目录", "i18n_wl_usage_ftp_file_dir"));
        usages.add(this.option(WhitelistConst.USAGE_FTP_EDIT_SUFFIX, "FTP 可编辑后缀", "i18n_wl_usage_ftp_edit_suffix"));
        data.put("usages", usages);
        List<Map<String, String>> scopes = new ArrayList<>();
        scopes.add(this.option(WhitelistConst.SCOPE_SPACE, "整个工作空间", "i18n_wl_scope_space"));
        scopes.add(this.option(WhitelistConst.SCOPE_GROUP, "机器分组", "i18n_wl_scope_group"));
        scopes.add(this.option(WhitelistConst.SCOPE_MACHINE, "单台机器", "i18n_wl_scope_machine"));
        scopes.add(this.option(WhitelistConst.SCOPE_ASSET, "连接通道", "i18n_wl_scope_asset"));
        data.put("scopes", scopes);
        return JsonMessage.success("", data);
    }

    private Map<String, String> option(String value, String label, String labelKey) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("value", value);
        map.put("label", label);
        // 前端按 labelKey 渲染当前语言，label 只作为没有对应语言包时的回退文案
        map.put("labelKey", labelKey);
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
        if (WhitelistConst.USAGE_SSH_CMD_DENY.equals(usage)) {
            return WhitelistConst.ITEM_COMMAND;
        }
        if (WhitelistConst.USAGE_FILE_EDIT_SUFFIX.equals(usage) || WhitelistConst.USAGE_SSH_EDIT_SUFFIX.equals(usage)
            || WhitelistConst.USAGE_FTP_EDIT_SUFFIX.equals(usage)) {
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
