/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.ai.tool;

import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.common.ServerConst;
import org.dromara.jpom.model.data.WorkspaceModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.service.system.WorkspaceService;
import org.dromara.jpom.service.user.UserBindWorkspaceService;
import org.dromara.jpom.service.user.UserService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 内置工具公共支撑：用户解析与工作空间权限（与页面同一口径，fail-closed）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class ToolSupport {

    private final UserService userService;
    private final UserBindWorkspaceService userBindWorkspaceService;
    private final WorkspaceService workspaceService;

    public ToolSupport(UserService userService, UserBindWorkspaceService userBindWorkspaceService, WorkspaceService workspaceService) {
        this.userService = userService;
        this.userBindWorkspaceService = userBindWorkspaceService;
        this.workspaceService = workspaceService;
    }

    /**
     * 解析当前登录用户；未知用户返回 null（调用方必须拒绝）
     */
    public UserModel requireUser(ToolCallContext context) {
        if (context == null || StrUtil.isBlank(context.userId())) {
            return null;
        }
        return userService.getByKey(context.userId());
    }

    /**
     * 当前用户可访问的工作空间（超级管理员全部；普通用户按权限组工作空间绑定）
     */
    public List<WorkspaceModel> accessibleWorkspaces(UserModel user) {
        if (user.isSuperSystemUser()) {
            return workspaceService.list();
        }
        try {
            List<WorkspaceModel> list = userBindWorkspaceService.listUserWorkspaceInfo(user);
            return list == null ? Collections.emptyList() : list;
        } catch (Exception e) {
            // 没有任何工作空间绑定：返回空列表（fail-closed）
            return Collections.emptyList();
        }
    }

    /**
     * 判断当前用户是否可访问指定工作空间
     */
    public boolean canAccessWorkspace(UserModel user, String workspaceId) {
        if (user.isSuperSystemUser()) {
            return true;
        }
        return userBindWorkspaceService.exists(user, workspaceId);
    }

    /**
     * 数据归属校验：GLOBAL 数据对所有有工作空间权限的用户可见，其余按工作空间绑定判定
     */
    public boolean canAccessData(UserModel user, String workspaceId) {
        if (user == null) {
            return false;
        }
        if (user.isSuperSystemUser()) {
            return true;
        }
        if (ServerConst.WORKSPACE_GLOBAL.equals(workspaceId)) {
            return !this.accessibleWorkspaceIds(user).isEmpty();
        }
        return this.canAccessWorkspace(user, workspaceId);
    }

    /**
     * 是否具备指定工作空间的目标方法能力（写操作工具校验 EXECUTE 权限，fail-closed）
     */
    public boolean canExecute(UserModel user, String workspaceId) {
        if (user == null || StrUtil.isBlank(workspaceId)) {
            return false;
        }
        if (user.isSuperSystemUser()) {
            return true;
        }
        if (!this.canAccessWorkspace(user, workspaceId)) {
            return false;
        }
        return userBindWorkspaceService.exists(user, workspaceId + StrUtil.DASHED + MethodFeature.EXECUTE.name());
    }

    public List<String> accessibleWorkspaceIds(UserModel user) {
        List<String> ids = new ArrayList<>();
        for (WorkspaceModel model : this.accessibleWorkspaces(user)) {
            ids.add(model.getId());
        }
        return ids;
    }

    /**
     * 是否超级管理员（用户/权限组/操作日志等系统级数据仅超管可查）
     */
    public boolean isSuperAdmin(UserModel user) {
        return user != null && user.isSuperSystemUser();
    }

    /**
     * 解析条数限制（默认值与上限由调用方给出）
     */
    public static int limit(JSONObject arguments, int defaultLimit, int maxLimit) {
        if (arguments == null) {
            return defaultLimit;
        }
        Integer value = arguments.getInteger("limit");
        if (value == null || value <= 0) {
            return defaultLimit;
        }
        return Math.min(value, maxLimit);
    }

    public static String ok(Object data) {
        JSONObject json = new JSONObject();
        json.put("ok", true);
        json.put("data", data);
        return json.toJSONString();
    }

    public static String error(String message) {
        JSONObject json = new JSONObject();
        json.put("ok", false);
        json.put("error", message);
        return json.toJSONString();
    }
}
