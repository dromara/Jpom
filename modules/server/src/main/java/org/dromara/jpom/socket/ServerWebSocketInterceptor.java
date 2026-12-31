/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.socket;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.jwt.JWT;
import cn.hutool.core.convert.Convert;
import cn.hutool.core.lang.Opt;
import cn.hutool.core.lang.Tuple;
import cn.hutool.core.util.EnumUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.extra.servlet.JakartaServletUtil;
import cn.hutool.extra.spring.SpringUtil;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.dromara.jpom.common.ClientIpUtil;
import org.dromara.jpom.common.Const;
import org.dromara.jpom.common.ServerConst;
import org.dromara.jpom.common.ServerOpenApi;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.common.interceptor.IpInterceptor;
import org.dromara.jpom.common.interceptor.LoginInterceptor;
import org.dromara.jpom.common.interceptor.PermissionInterceptor;
import org.dromara.jpom.configuration.WebConfig;
import org.dromara.jpom.func.assets.model.MachineNodeModel;
import org.dromara.jpom.func.assets.server.MachineNodeServer;
import org.dromara.jpom.model.BaseWorkspaceModel;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.user.UserBindWorkspaceModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.permission.SystemPermission;
import org.dromara.jpom.service.h2db.BaseDbService;
import org.dromara.jpom.service.h2db.BaseWorkspaceService;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.user.UserBindWorkspaceService;
import org.dromara.jpom.service.user.UserService;
import org.dromara.jpom.util.JwtUtil;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.Map;
import java.util.function.Supplier;

/**
 * socket 拦截器、鉴权
 *
 * @author bwcx_jzy
 * @since 2019/4/19
 */
@Slf4j
@Configuration
public class ServerWebSocketInterceptor implements HandshakeInterceptor {

    private final UserService userService;
    private final NodeService nodeService;
    private final UserBindWorkspaceService userBindWorkspaceService;
    private final MachineNodeServer machineNodeServer;
    private final IpInterceptor ipInterceptor;
    private final WebConfig webConfig;

    public ServerWebSocketInterceptor(UserService userService,
                                      NodeService nodeService,
                                      UserBindWorkspaceService userBindWorkspaceService,
                                      MachineNodeServer machineNodeServer,
                                      IpInterceptor ipInterceptor,
                                      WebConfig webConfig) {
        this.userService = userService;
        this.nodeService = nodeService;
        this.userBindWorkspaceService = userBindWorkspaceService;
        this.machineNodeServer = machineNodeServer;
        this.ipInterceptor = ipInterceptor;
        this.webConfig = webConfig;
    }

    /**
     * 校验 WebSocket 握手来源，防止跨站 WebSocket 劫持（会话 Cookie 认证场景）
     *
     * @param request 请求
     * @return true 允许
     */
    private boolean checkOrigin(HttpServletRequest request) {
        String origin = JakartaServletUtil.getHeaderIgnoreCase(request, HttpHeaders.ORIGIN);
        if (StrUtil.isEmpty(origin)) {
            // 非浏览器客户端可能不带 Origin，仍需要会话 Cookie 才能通过后续校验
            return true;
        }
        if (StrUtil.equalsIgnoreCase("null", origin)) {
            return false;
        }
        String host = JakartaServletUtil.getHeaderIgnoreCase(request, HttpHeaders.HOST);
        String forwardedHost = JakartaServletUtil.getHeaderIgnoreCase(request, "X-Forwarded-Host");
        try {
            java.net.URI uri = new java.net.URI(origin);
            String scheme = uri.getScheme();
            if (!StrUtil.equalsIgnoreCase("http", scheme) && !StrUtil.equalsIgnoreCase("https", scheme)) {
                return false;
            }
            String originHost = uri.getHost();
            if (StrUtil.isEmpty(originHost)) {
                return false;
            }
            int port = uri.getPort();
            String originAuthority = port > 0 ? originHost + ":" + port : originHost;
            if (StrUtil.equalsIgnoreCase(originAuthority, host) || StrUtil.equalsIgnoreCase(originAuthority, forwardedHost)) {
                return true;
            }
            // 反向代理改写 Host 且未透传 X-Forwarded-Host 时，允许通过 jpom.web.allowed-origins 显式放行
            if (this.matchAllowedOrigin(origin, originAuthority, originHost)) {
                return true;
            }
            log.warn("websocket origin rejected: origin={}, host={}, x-forwarded-host={}", origin, host, forwardedHost);
            // 本机开发调试（Vite 代理等）允许 loopback -> loopback
            String hostName = StrUtil.subBefore(StrUtil.nullToEmpty(host), ":", false);
            return this.isLoopbackHost(originHost) && this.isLoopbackHost(hostName);
        } catch (Exception e) {
            log.warn("invalid websocket origin: {}", origin);
            return false;
        }
    }

    /**
     * 判断来源是否命中 jpom.web.allowed-origins 白名单（支持完整 origin 或主机名）
     *
     * @param origin          浏览器 Origin 头
     * @param originAuthority origin 的 host[:port]
     * @param originHost      origin 的 host
     * @return true 命中
     */
    private boolean matchAllowedOrigin(String origin, String originAuthority, String originHost) {
        if (this.webConfig == null) {
            return false;
        }
        for (String item : this.webConfig.getAllowedOrigins()) {
            String allowed = StrUtil.trimToEmpty(item);
            if (StrUtil.isEmpty(allowed)) {
                continue;
            }
            if (StrUtil.equalsIgnoreCase(allowed, origin)
                || StrUtil.equalsIgnoreCase(allowed, originAuthority)
                || StrUtil.equalsIgnoreCase(allowed, originHost)) {
                return true;
            }
        }
        return false;
    }

    private boolean isLoopbackHost(String host) {
        return StrUtil.equalsIgnoreCase("localhost", host)
            || StrUtil.equals("127.0.0.1", host)
            || StrUtil.equals("::1", host)
            || StrUtil.equals("0:0:0:0:0:0:0:1", host);
    }

    /**
     * 兼容非浏览器 WebSocket 客户端：使用 Authorization(JWT) 或 JPOM-USER-TOKEN 请求头认证。
     * 注意：不再接受 URL 中的 userId 密码摘要。
     *
     * @param request 请求
     * @return 用户；无效返回 null
     */
    private UserModel checkHeaderUser(HttpServletRequest request) {
        String authorization = request.getHeader(ServerOpenApi.HTTP_HEAD_AUTHORIZATION);
        if (StrUtil.isNotEmpty(authorization)) {
            JWT jwt = JwtUtil.readBody(authorization);
            if (jwt != null && !JwtUtil.expired(jwt, 0)) {
                UserModel userModel = userService.checkUser(JwtUtil.getId(jwt));
                if (userModel != null) {
                    return userModel;
                }
            }
        }
        String header = request.getHeader(ServerOpenApi.USER_TOKEN_HEAD);
        if (StrUtil.isNotEmpty(header)) {
            return userService.checkUser(header);
        }
        return null;
    }

    private boolean checkNode(HttpServletRequest httpServletRequest, Map<String, Object> attributes, UserModel userModel) {
        // 验证 node 权限
        String nodeId = httpServletRequest.getParameter("nodeId");
        if (!Const.SYSTEM_ID.equals(nodeId)) {
            // 系统管理员在系统级入口（插件端日志、自由脚本等）不按工作空间过滤节点：
            // 这些入口的数据不属于任何工作空间，授权交给 checkPermission 按系统管理员判定
            NodeModel nodeModel = userModel.isSystemUser()
                ? nodeService.getByKey(nodeId)
                : nodeService.getByKey(nodeId, userModel);
            if (nodeModel == null) {
                return false;
            }
            //
            attributes.put("nodeInfo", nodeModel);
        }
        // 验证机器权限
        String machineId = httpServletRequest.getParameter("machineId");
        if (StringUtils.isNotEmpty(machineId)) {
            if (!userModel.isSystemUser()) {
                // 没有权限
                return false;
            }
            MachineNodeModel machine = machineNodeServer.getByKey(machineId);
            if (machine == null) {
                return false;
            }
            attributes.put("machine", machine);
        }
        return true;
    }

    private HandlerType fromType(HttpServletRequest httpServletRequest) {
        // 判断拦截类型
        String type = httpServletRequest.getParameter("type");
        HandlerType handlerType = EnumUtil.fromString(HandlerType.class, type, null);
        if (handlerType == null) {
            log.warn(I18nMessageUtil.get("i18n.incorrect_type_passed.d42e"), type);
        }
        return handlerType;
    }

    private boolean checkHandlerType(HandlerType handlerType, UserModel userModel, HttpServletRequest httpServletRequest, Map<String, Object> attributes) {
        switch (handlerType) {
            case console: {
                //控制台
                Object dataItem = this.checkData(handlerType, userModel, httpServletRequest);
                if (dataItem == null) {
                    return false;
                }

                attributes.put("projectId", BeanUtil.getProperty(dataItem, "projectId"));
                attributes.put("dataItem", dataItem);
                break;
            }
            case sshProject: {
                // SSH 项目控制台
                Object dataItem = this.checkData(handlerType, userModel, httpServletRequest);
                if (dataItem == null) {
                    return false;
                }
                attributes.put("dataItem", dataItem);
                attributes.put("projectId", BeanUtil.getProperty(dataItem, "id"));
                break;
            }
            case nodeScript: {
                // 节点脚本模板
                Object dataItem = this.checkData(handlerType, userModel, httpServletRequest);
                if (dataItem == null) {
                    return false;
                }
                attributes.put("dataItem", dataItem);
                attributes.put("scriptId", BeanUtil.getProperty(dataItem, "scriptId"));
                break;
            }
            case script: {
                // 脚本模板
                Object dataItem = this.checkData(handlerType, userModel, httpServletRequest);
                if (dataItem == null) {
                    return false;
                }
                attributes.put("dataItem", dataItem);
                attributes.put("scriptId", BeanUtil.getProperty(dataItem, "id"));
                break;
            }
            case systemLog:
            case agentLog:
                break;
            case dockerLog: {
                Tuple dataItem = this.checkAssetsData(handlerType, userModel, httpServletRequest);
                if (dataItem == null) {
                    return false;
                }
                attributes.put("dataItem", dataItem.get(2));
                attributes.put("isAssetsManager", dataItem.get(1));
                attributes.put("machineDocker", dataItem.get(0));
                break;
            }
            case ssh: {
                Tuple dataItem = this.checkAssetsData(handlerType, userModel, httpServletRequest);
                if (dataItem == null) {
                    return false;
                }
                attributes.put("dataItem", dataItem.get(2));
                attributes.put("isAssetsManager", dataItem.get(1));
                attributes.put("machineSsh", dataItem.get(0));
                break;
            }
            case docker:
                Tuple dataItem = this.checkAssetsData(handlerType, userModel, httpServletRequest);
                if (dataItem == null) {
                    return false;
                }
                attributes.put("dataItem", dataItem.get(2));
                attributes.put("isAssetsManager", dataItem.get(1));
                attributes.put("machineDocker", dataItem.get(0));
                attributes.put("containerId", httpServletRequest.getParameter("containerId"));
                break;
            case nodeUpdate:
                break;
            case freeScript:
                //
                MachineNodeModel machine = (MachineNodeModel) attributes.get("machine");
                if (machine == null) {
                    return false;
                }
                break;
            default:
                return false;
        }
        return true;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler wsHandler, Map<String, Object> attributes) throws Exception {
        if (request instanceof ServletServerHttpRequest) {
            ServletServerHttpRequest serverHttpRequest = (ServletServerHttpRequest) request;
            HttpServletRequest httpServletRequest = serverHttpRequest.getServletRequest();
            // 校验来源（防跨站 WebSocket 劫持）
            if (!this.checkOrigin(httpServletRequest)) {
                attributes.put("permissionMsg", I18nMessageUtil.get("i18n.websocket_origin_rejected.5c7a"));
                return true;
            }
            // 复用 HTTP 侧 IP 访问限制，避免 WebSocket 绕过 IP 白名单
            if (!ipInterceptor.checkAccess(httpServletRequest)) {
                attributes.put("permissionMsg", I18nMessageUtil.get("i18n.no_permission.e343"));
                return true;
            }
            // 认证：浏览器使用登录会话（HttpOnly Cookie）；非浏览器客户端允许 HTTP 请求头
            // 不再使用 URL 中的密码摘要 userId
            HttpSession session = httpServletRequest.getSession(false);
            UserModel sessionUser = session == null ? null : (UserModel) session.getAttribute(LoginInterceptor.SESSION_NAME);
            UserModel userModel = sessionUser == null ? null : userService.getByKey(sessionUser.getId());
            if (userModel == null) {
                userModel = this.checkHeaderUser(httpServletRequest);
            }
            if (userModel == null) {
                attributes.put("permissionMsg", I18nMessageUtil.get("i18n.not_logged_in.c89f"));
                return true;
            }
            String workspaceId = httpServletRequest.getParameter(ServerConst.WORKSPACE_ID_REQ_HEADER);
            attributes.put("workspaceId", workspaceId);
            attributes.put("lang", httpServletRequest.getParameter("lang"));
            if (userModel.getStatus() != null && userModel.getStatus() == 0) {
                attributes.put("permissionMsg", ServerConst.ACCOUNT_LOCKED_TIP.get());
                return true;
            }
            HandlerType handlerType = this.fromType(httpServletRequest);
            if (handlerType == null) {
                String string = I18nMessageUtil.get("i18n.no_matching_process_type.b468");
                attributes.put("permissionMsg", string);
                return true;
            }
            // SSH 项目不依赖插件端节点，没有必要传 nodeId，也不能因为没有 nodeId 就拒绝握手
            boolean checkNode = handlerType == HandlerType.sshProject
                || this.checkNode(httpServletRequest, attributes, userModel);
            if (!checkNode) {
                String string = I18nMessageUtil.get("i18n.no_matching_permission.09cf");
                attributes.put("permissionMsg", string);
                return true;
            }
            if (!this.checkHandlerType(handlerType, userModel, httpServletRequest, attributes)) {
                String string = I18nMessageUtil.get("i18n.no_matching_data_found.fe9d");
                attributes.put("permissionMsg", string);
                return true;
            }
            // 判断权限
            String permissionMsg = this.checkPermission(userModel, attributes, handlerType);
            attributes.put("permissionMsg", permissionMsg);

            //
            String ip = ClientIpUtil.resolve(httpServletRequest);
            attributes.put("ip", ip);
            //
            String userAgent = JakartaServletUtil.getHeaderIgnoreCase(httpServletRequest, HttpHeaders.USER_AGENT);
            attributes.put(HttpHeaders.USER_AGENT, userAgent);
            attributes.put("userInfo", userModel);
            return true;
        }
        return false;
    }

    /**
     * 检查权限
     * <p>
     * 只有工作空间数据（{@link BaseWorkspaceModel}）参与「工作空间功能权限」校验；
     * 资产入口（{@code dataItem} 为空，例如资产页点「终端」）与系统级数据（节点、机器资产）不属于任何工作空间，
     * 它们是系统管理员运维入口，授权口径与 HTTP 侧资产控制器的 {@code @SystemPermission} 一致：
     * 系统管理员即可，不再查工作空间绑定。
     *
     * @param userInfo    用户
     * @param attributes  属性
     * @param handlerType 功能类型
     * @return 错误消息
     */
    private String checkPermission(UserModel userInfo, Map<String, Object> attributes, HandlerType handlerType) {
        Object dataItem = attributes.get("dataItem");
        Object nodeInfo = attributes.get("nodeInfo");
        Object optData = dataItem == null ? nodeInfo : dataItem;
        // 是否属于某个工作空间的数据（决定要不要做工作空间功能权限校验）
        boolean workspaceData = optData instanceof BaseWorkspaceModel;
        // 系统级入口：handler 已声明为系统级（服务端/插件端日志、自由脚本），或数据本身没有工作空间归属。
        // 这两类入口都不做工作空间功能权限校验，授权按系统管理员判定。
        boolean systemLevel = handlerType.isSystemLevel() || !workspaceData;
        String useWorkspaceId = null;
        if (!systemLevel) {
            String workspaceId = BeanUtil.getProperty(optData, "workspaceId");
            String optWorkspaceId = (String) attributes.get("workspaceId");
            if (StrUtil.equals(workspaceId, ServerConst.WORKSPACE_GLOBAL)) {
                // 全局共享数据：按本次操作的工作空间校验
                useWorkspaceId = optWorkspaceId;
            } else {
                // 数据工作空间
                if (!StrUtil.equals(workspaceId, optWorkspaceId)) {
                    return I18nMessageUtil.get("i18n.data_workspace_mismatch.ae1d");
                }
                useWorkspaceId = workspaceId;
            }
            if (StrUtil.isEmpty(useWorkspaceId)) {
                // 取不到工作空间就无法用工作空间权限表达授权，直接拒绝；
                // 不要拼成 "null-执行" 这类永远命中不了的绑定键（提示会把用户引向权限组）
                return I18nMessageUtil.get("i18n.no_workspace_found_for_data.ac0f");
            }
            // 将数据的工作空间设置为当前操作的工作空间
            BeanUtil.setProperty(optData, "workspaceId", useWorkspaceId);
        }
        //
        if (userInfo.isSuperSystemUser()) {
            return StrUtil.EMPTY;
        }
        if (userInfo.isDemoUser()) {
            return PermissionInterceptor.DEMO_TIP.get();
        }
        boolean isAssetsManager = Convert.toBool(attributes.get("isAssetsManager"), false);
        if (isAssetsManager && !userInfo.isSystemUser()) {
            // 判断资产权限
            return I18nMessageUtil.get("i18n.no_asset_management_permission.739e");
        }
        Supplier<String> nodeUpgradeName = ClassFeature.NODE_UPGRADE.getName();
        if (handlerType == HandlerType.nodeUpdate) {
            return StrUtil.format(I18nMessageUtil.get("i18n.no_permission_for_function.b63d"), I18nMessageUtil.get(nodeUpgradeName.get()));
        }
        Class<?> handlerClass = handlerType.getHandlerClass();
        SystemPermission systemPermission = handlerClass.getAnnotation(SystemPermission.class);
        if (systemPermission != null) {
            if (!userInfo.isSuperSystemUser()) {
                return StrUtil.format(I18nMessageUtil.get("i18n.no_permission_for_function.b63d"), I18nMessageUtil.get(nodeUpgradeName.get()));
            }
        }
        if (systemLevel) {
            // 资产页终端、服务端/插件端日志、自由脚本等系统级入口：没有工作空间可用于授权表达，
            // 与 HTTP 侧资产控制器一致，系统管理员即可（普通用户在上面的资产判断/此处被拒绝）
            if (!userInfo.isSystemUser()) {
                return I18nMessageUtil.get("i18n.no_server_management_permission.ee19");
            }
            return StrUtil.EMPTY;
        }
        Feature feature = handlerClass.getAnnotation(Feature.class);
        MethodFeature method = feature.method();
        ClassFeature cls = feature.cls();
        UserBindWorkspaceModel.PermissionResult permissionResult = userBindWorkspaceService.checkPermission(userInfo, useWorkspaceId + StrUtil.DASHED + method.name());
        if (permissionResult.isSuccess()) {
            return StrUtil.EMPTY;
        }
        return permissionResult.errorMsg(StrUtil.format(I18nMessageUtil.get("i18n.corresponding_function.5bb5"), I18nMessageUtil.get(cls.getName().get()), I18nMessageUtil.get(method.getName().get())));
    }

    private BaseWorkspaceModel checkData(HandlerType handlerType, UserModel userModel, HttpServletRequest httpServletRequest) {
        String id = httpServletRequest.getParameter("id");
        BaseWorkspaceService<?> workspaceService = SpringUtil.getBean(handlerType.getServiceClass());
        return workspaceService.getByKey(id, userModel);
    }

    /**
     * 解析参数，获取对应的数据
     *
     * @param handlerType        操作类型
     * @param userModel          用户
     * @param httpServletRequest 请求信息
     * @return 数据
     */
    private Tuple checkAssetsData(HandlerType handlerType, UserModel userModel, HttpServletRequest httpServletRequest) {
        String id = httpServletRequest.getParameter("id");
        return Opt.ofBlankAble(id).map(s -> {
            BaseWorkspaceService<?> workspaceService = SpringUtil.getBean(handlerType.getServiceClass());
            BaseWorkspaceModel workspaceModel = workspaceService.getByKey(s, userModel);
            String assetsLinkDataId = BeanUtil.getProperty(workspaceModel, handlerType.getAssetsLinkDataId());
            BaseDbService<?> assetsServiceClass = SpringUtil.getBean(handlerType.getAssetsServiceClass());
            return new Tuple(assetsServiceClass.getByKey(assetsLinkDataId, false), false, workspaceModel);
        }).orElseGet(() -> {
            String assetsLinkDataId = httpServletRequest.getParameter(handlerType.getAssetsLinkDataId());
            if (StrUtil.isEmpty(assetsLinkDataId)) {
                return null;
            }
            BaseDbService<?> assetsServiceClass = SpringUtil.getBean(handlerType.getAssetsServiceClass());
            return new Tuple(assetsServiceClass.getByKey(assetsLinkDataId, false), true, null);
        });
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler wsHandler, Exception exception) {
        if (exception != null) {
            log.error("afterHandshake", exception);
        }
    }
}
