/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.common.interceptor;

import cn.hutool.core.util.ArrayUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.extra.servlet.JakartaServletUtil;
import cn.hutool.extra.spring.SpringUtil;
import cn.keepbx.jpom.model.JsonMessage;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.exception.AgentException;
import org.dromara.jpom.exception.PermissionException;
import org.dromara.jpom.model.BaseNodeModel;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.user.UserBindWorkspaceModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.permission.*;
import org.dromara.jpom.service.h2db.BaseNodeService;
import org.dromara.jpom.service.h2db.BaseWorkspaceService;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.user.UserBindWorkspaceService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.web.method.HandlerMethod;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.function.Supplier;

/**
 * 权限拦截器
 *
 * @author bwcx_jzy
 * @since 2019/03/16.
 */
@Configuration
@Slf4j
public class PermissionInterceptor implements HandlerMethodInterceptor {

    @Resource
    private NodeService nodeService;
    @Resource
    private UserBindWorkspaceService userBindWorkspaceService;
    public static final Supplier<String> DEMO_TIP = () -> I18nMessageUtil.get("i18n.demo_account_cannot_use_feature.a1a1");
    /**
     * demo 账号不能使用的功能
     */
    private static final MethodFeature[] DEMO = new MethodFeature[]{
        MethodFeature.DEL,
        MethodFeature.UPLOAD,
        MethodFeature.REMOTE_DOWNLOAD,
        MethodFeature.EXECUTE};


    private SystemPermission getSystemPermission(HandlerMethod handlerMethod) {
        SystemPermission systemPermission = handlerMethod.getMethodAnnotation(SystemPermission.class);
        if (systemPermission == null) {
            systemPermission = handlerMethod.getBeanType().getAnnotation(SystemPermission.class);
        }
        return systemPermission;
    }

    private NodeDataPermission getNodeDataPermission(HandlerMethod handlerMethod) {
        NodeDataPermission nodeDataPermission = handlerMethod.getMethodAnnotation(NodeDataPermission.class);
        if (nodeDataPermission == null) {
            nodeDataPermission = handlerMethod.getBeanType().getAnnotation(NodeDataPermission.class);
        }
        return nodeDataPermission;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, HandlerMethod handlerMethod) throws Exception {
        if (!this.addNode(request, response)) {
            return false;
        }
        UserModel userModel = BaseServerController.getUserModel();
        if (userModel == null || userModel.isSuperSystemUser()) {
            // 没有登录、或者超级管理直接放过
            return true;
        }
        //
        boolean permission = this.checkSystemPermission(userModel, request, response, handlerMethod);
        if (!permission) {
            return false;
        }
        permission = this.checkNodeDataPermission(userModel, request, response, handlerMethod);
        if (!permission) {
            return false;
        }
        Feature feature = handlerMethod.getMethodAnnotation(Feature.class);
        if (feature == null) {
            // 公开接口（@NotLogin）直接放行
            boolean notLogin = handlerMethod.hasMethodAnnotation(NotLogin.class)
                || handlerMethod.getBeanType().isAnnotationPresent(NotLogin.class);
            if (notLogin) {
                return true;
            }
            // 权限拦截 fail-closed：属于权限管理模块（类级 @Feature 且 cls 非 NULL）的控制器，
            // 方法缺少 @Feature 时不再静默放行；未声明类级 @Feature 的控制器属于“登录即可”的公共/自助接口，保持原行为。
            Feature classFeatureAnnotation = handlerMethod.getBeanType().getAnnotation(Feature.class);
            if (classFeatureAnnotation == null || classFeatureAnnotation.cls() == ClassFeature.NULL) {
                return true;
            }
            log.warn("handler {}#{} 未声明方法级 @Feature，按无权限拒绝（fail-closed）",
                handlerMethod.getBeanType().getName(), handlerMethod.getMethod().getName());
            this.errorMsg(response, I18nMessageUtil.get("i18n.no_permission.e343"));
            return false;
        }
        MethodFeature method = feature.method();
        if (method == MethodFeature.NULL) {
            // 显式声明“无需功能权限”：仍受登录、@SystemPermission、@NodeDataPermission 等约束
            return true;
        }
        if (ArrayUtil.contains(DEMO, method) && userModel.isDemoUser()) {
            this.errorMsg(response, DEMO_TIP.get());
            return false;
        }
        ClassFeature classFeature = feature.cls();
        if (classFeature == ClassFeature.NULL) {
            Feature feature1 = handlerMethod.getBeanType().getAnnotation(Feature.class);
            if (feature1 != null && feature1.cls() != ClassFeature.NULL) {
                classFeature = feature1.cls();
            }
        }
        // 判断功能权限
        if (method != MethodFeature.LIST) {
            String workspaceId = BaseWorkspaceService.getWorkspaceId(request);
            UserBindWorkspaceModel.PermissionResult permissionResult = userBindWorkspaceService.checkPermission(userModel, workspaceId + StrUtil.DASHED + method.name());
            if (!permissionResult.isSuccess()) {
                this.errorMsg(response, permissionResult.errorMsg(StrUtil.format(I18nMessageUtil.get("i18n.corresponding_function.5bb5"), I18nMessageUtil.get(classFeature.getName().get()), I18nMessageUtil.get(method.getName().get()))));
                return false;
            }
        }
        return true;
    }

    /**
     * 检查管理员权限
     *
     * @param userModel     用户
     * @param response      响应
     * @param handlerMethod 拦截到到方法
     * @return true 有权限
     */
    private boolean checkNodeDataPermission(UserModel userModel, HttpServletRequest request, HttpServletResponse response, HandlerMethod handlerMethod) {
        NodeDataPermission nodeDataPermission = this.getNodeDataPermission(handlerMethod);
        if (nodeDataPermission == null || userModel.isSuperSystemUser()) {
            return true;
        }
        NodeModel node = (NodeModel) request.getAttribute("node");
        if (node != null) {
            String parameterName = nodeDataPermission.parameterName();
            BaseNodeService<?> baseNodeService = SpringUtil.getBean(nodeDataPermission.cls());
            String dataId = request.getParameter(parameterName);
            if (StrUtil.isNotEmpty(dataId)) {
                BaseNodeModel data = baseNodeService.getData(node.getId(), dataId);
                UserBindWorkspaceModel.PermissionResult permissionResult = data == null ? null
                    : userBindWorkspaceService.checkPermission(userModel, data.getWorkspaceId());
                if (!isNodeDataPermissionAllowed(data, permissionResult, nodeDataPermission.allowMissingData())) {
                    if (permissionResult == null) {
                        // fail-closed：缓存未命中（节点数据未同步/已删除）无法确定数据所属工作空间，按无权限拒绝
                        log.warn("node data not found for permission check, deny (fail-closed): nodeId={}, dataId={}", node.getId(), dataId);
                        this.errorMsg(response, I18nMessageUtil.get("i18n.no_current_data_permission.17d7"));
                    } else {
                        this.errorMsg(response, permissionResult.errorMsg());
                    }
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * 节点数据权限判定（fail-closed）。
     * <p>
     * 历史实现只在缓存命中时才校验数据所属工作空间，缓存未命中（节点数据未同步/已删除）会直接放行，
     * 形成“无法确认数据归属即放行”的 fail-open（2026-11-08 审计 P3-4）。现在未命中同样拒绝：
     * 无法确定数据所属工作空间时按无权限处理，避免借缓存空窗期跨工作空间操作节点数据。
     *
     * @param data             节点缓存数据（未命中为 null）
     * @param permissionResult 数据所属工作空间的权限校验结果（未命中为 null）
     * @return true 允许执行
     */
    static boolean isNodeDataPermissionAllowed(BaseNodeModel data, UserBindWorkspaceModel.PermissionResult permissionResult) {
        return isNodeDataPermissionAllowed(data, permissionResult, false);
    }

    /**
     * 节点数据权限判定（含「新增」语义）。
     *
     * @param data              节点缓存数据（未命中为 null）
     * @param permissionResult  数据所属工作空间的权限校验结果（未命中为 null）
     * @param allowMissingData  方法是否显式声明允许「数据尚未入库」（新增场景）
     * @return true 允许执行
     */
    static boolean isNodeDataPermissionAllowed(BaseNodeModel data, UserBindWorkspaceModel.PermissionResult permissionResult, boolean allowMissingData) {
        if (data == null && permissionResult == null) {
            // 新增语义：数据本来就还不存在（如新增项目时必填的项目 ID），
            // 放行到方法内部继续校验工作空间（@Feature）与数据归属
            return allowMissingData;
        }
        return data != null && permissionResult != null && permissionResult.isSuccess();
    }

    /**
     * 检查管理员权限
     *
     * @param userModel     用户
     * @param response      响应
     * @param handlerMethod 拦截到到方法
     * @return true 有权限
     */
    private boolean checkSystemPermission(UserModel userModel, HttpServletRequest request, HttpServletResponse response, HandlerMethod handlerMethod) {
        SystemPermission systemPermission = this.getSystemPermission(handlerMethod);
        if (systemPermission == null) {
            return true;
        }
        if (systemPermission.superUser() && !userModel.isSuperSystemUser()) {
            this.errorMsg(response, I18nMessageUtil.get("i18n.not_super_admin.962e"));
            return false;
        }
        if (!userModel.isSystemUser()) {
            this.errorMsg(response, I18nMessageUtil.get("i18n.no_server_management_permission.ee19"));
            return false;
        }
        return true;
    }

    /**
     * 解析请求携带的节点并写入 request 属性
     * <p>
     * 节点属于工作空间：普通用户只能携带自己绑定工作空间的节点 id，否则后续任何 node 级接口都会变成
     * 「拿别的空间的 nodeId 转发到别人的节点」。这里是全部 node 级接口的唯一收口点；系统管理员与超级管理员
     * 保留跨节点能力（与其系统管理/资产权限一致）。
     * </p>
     *
     * @param request  请求
     * @param response 响应
     * @return false 表示节点归属校验失败，请求终止
     */
    boolean addNode(HttpServletRequest request, HttpServletResponse response) {
        String nodeId = request.getParameter("nodeId");
        if (StrUtil.isBlankOrUndefined(nodeId)) {
            return true;
        }
        // 节点信息
        NodeModel nodeModel = nodeService.getByKey(nodeId);
        if (nodeModel != null) {
            if (needNodeWorkspaceCheck(BaseServerController.getUserModel())) {
                try {
                    nodeService.checkUserWorkspace(nodeModel.getWorkspaceId());
                } catch (PermissionException e) {
                    this.errorMsg(response, e.getMessage());
                    return false;
                }
            }
            if (!nodeModel.isOpenStatus()) {
                throw new AgentException(nodeModel.getName() + I18nMessageUtil.get("i18n.node_not_enabled.a14d"));
            }
        }
        request.setAttribute("node", nodeModel);
        return true;
    }

    /**
     * 是否需要校验节点所属工作空间
     * <p>
     * 超级管理员与系统管理员保留跨节点能力（系统管理/资产页需要按机器维度运维）；普通用户必须绑定节点所属工作空间。
     * </p>
     *
     * @param userModel 当前用户
     * @return true 需要校验
     */
    static boolean needNodeWorkspaceCheck(UserModel userModel) {
        return userModel != null && !userModel.isSuperSystemUser() && !userModel.isSystemUser();
    }

    private void errorMsg(HttpServletResponse response, String msg) {
        JsonMessage<String> jsonMessage = new JsonMessage<>(302, msg);
        JakartaServletUtil.write(response, jsonMessage.toString(), MediaType.APPLICATION_JSON_VALUE);
    }
}
