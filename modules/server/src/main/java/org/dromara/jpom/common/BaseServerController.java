/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.common;

import cn.hutool.cache.Cache;
import cn.hutool.cache.CacheUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.extra.spring.SpringUtil;
import cn.keepbx.jpom.model.JsonMessage;
import org.dromara.jpom.common.forward.NodeForward;
import org.dromara.jpom.common.forward.NodeUrl;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.common.interceptor.LoginInterceptor;
import org.dromara.jpom.common.interceptor.PermissionInterceptor;
import org.dromara.jpom.func.assets.model.MachineNodeModel;
import org.dromara.jpom.func.assets.server.MachineNodeServer;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.user.UserBindWorkspaceModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.service.h2db.BaseWorkspaceService;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.user.UserBindWorkspaceService;
import org.dromara.jpom.util.StringUtil;
import org.springframework.util.Assert;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Jpom server 端
 *
 * @author bwcx_jzy
 * @since 2019/4/16
 */
public abstract class BaseServerController extends BaseJpomController {
    private static final ThreadLocal<UserModel> USER_MODEL_THREAD_LOCAL = new ThreadLocal<>();
    public static final Cache<String, String> SHARDING_IDS = CacheUtil.newLRUCache(10, TimeUnit.DAYS.toMillis(1));
    public static final String NODE_ID = "nodeId";

    @Resource
    protected NodeService nodeService;
    @Resource
    protected MachineNodeServer machineNodeServer;

    protected NodeModel getNode() {
        NodeModel nodeModel = tryGetNode();
        Assert.notNull(nodeModel, I18nMessageUtil.get("i18n.incorrect_node_info_node_does_not_exist.2fd8"));
        return nodeModel;
    }

    protected NodeModel tryGetNode() {
        HttpServletRequest request = getRequest();
        return (NodeModel) request.getAttribute("node");
    }

    /**
     * 判断是否传入机器 id
     *
     * @param machineId 机器id
     * @param request   请求
     * @param nodeUrl   节点 url
     * @param pars      参数
     * @param <T>       泛型
     * @return data
     */
    protected <T> JsonMessage<T> tryRequestMachine(String machineId, HttpServletRequest request, NodeUrl nodeUrl, String... pars) {
        if (StrUtil.isNotEmpty(machineId)) {
            MachineNodeModel model = machineNodeServer.getByKey(machineId);
            Assert.notNull(model, I18nMessageUtil.get("i18n.no_machine_found.c16c"));
            return NodeForward.request(model, request, nodeUrl, new String[]{}, pars);
        }
        return null;
    }

    /**
     * 判断是否传入机器 id 或者节点id
     *
     * @param machineId 机器id
     * @param request   请求
     * @param nodeUrl   节点 url
     * @param pars      参数
     * @param <T>       泛型
     * @return data
     */
    protected <T> JsonMessage<T> tryRequestNode(String machineId, HttpServletRequest request, NodeUrl nodeUrl, String... pars) {
        NodeModel nodeModel = tryGetNode();
        if (nodeModel != null) {
            return NodeForward.request(nodeModel, request, nodeUrl, new String[]{}, pars);
        }
        if (StrUtil.isNotEmpty(machineId)) {
            MachineNodeModel model = machineNodeServer.getByKey(machineId);
            Assert.notNull(model, I18nMessageUtil.get("i18n.no_machine_found.c16c"));
            return NodeForward.request(model, request, nodeUrl, new String[]{}, pars);
        }
        return null;
    }

    /**
     * 解析并校验「批量节点 id」的归属：每个节点都必须属于当前请求的工作空间
     * <p>
     * 权限拦截器只在请求携带单个 {@code nodeId} 参数时校验节点归属（见 PermissionInterceptor#addNode），
     * 形如 {@code nodeIds}（逗号分隔）的批量入口不在其覆盖范围内，因此批量入口必须自己调用本方法收口，
     * 否则可以拿其它工作空间的节点 id 直接向该节点转发写入。
     * </p>
     *
     * @param nodeIds 逗号分隔的节点 id，空值表示不绑定节点
     * @param request 请求对象（提供当前工作空间与用户的工作空间权限）
     * @return 已校验的节点列表，顺序与入参一致
     */
    protected List<NodeModel> requireWorkspaceNodes(String nodeIds, HttpServletRequest request) {
        List<NodeModel> nodes = new ArrayList<>();
        for (String nodeId : StrUtil.splitTrim(nodeIds, StrUtil.COMMA)) {
            NodeModel nodeModel = nodeService.getByKey(nodeId, request);
            Assert.notNull(nodeModel, I18nMessageUtil.get("i18n.node_not_exist.760e"));
            nodes.add(nodeModel);
        }
        return nodes;
    }

    /**
     * 解析并校验「批量节点 id」的归属：每个节点都必须属于指定工作空间
     * <p>
     * 供调用方已经自行校验过工作空间权限、且目标空间取自表单而非请求头的入口使用
     * （例如工作空间环境变量按表单里的 workspaceId 落库）。
     * 这里没有请求上下文可拼工作空间条件，因此实现是「按主键取节点 + 与本方法收到的 workspaceId 做等值断言」：
     * 断言不通过即拒绝，调用方拿不到不属于该工作空间的节点，也就不会用错节点去转发或落库。
     * 需要按用户可见范围（请求头工作空间 + 空间权限）解析时，必须用
     * {@link #requireWorkspaceNodes(String, HttpServletRequest)} 而不是本方法。
     * </p>
     *
     * @param nodeIds     逗号分隔的节点 id
     * @param workspaceId 期望的工作空间 id（调用方已校验权限）
     * @return 已校验的节点列表，顺序与入参一致
     */
    protected List<NodeModel> requireWorkspaceNodes(String nodeIds, String workspaceId) {
        List<NodeModel> nodes = new ArrayList<>();
        for (String nodeId : StrUtil.splitTrim(nodeIds, StrUtil.COMMA)) {
            NodeModel nodeModel = nodeService.getByKey(nodeId);
            Assert.state(nodeModel != null && StrUtil.equals(nodeModel.getWorkspaceId(), workspaceId),
                I18nMessageUtil.get("i18n.node_not_exist.760e"));
            nodes.add(nodeModel);
        }
        return nodes;
    }

    /**
     * 定时表达式变更时的执行权限闸门
     * <p>
     * 「能写脚本」与「能让它自己跑」是两件事：EDIT 只负责编写正文/参数/描述，一旦把定时表达式从无到有、
     * 或改成另一个表达式，就等于让服务端在无登录状态下按计划执行，要求当前用户在脚本所属工作空间持有
     * {@link MethodFeature#EXECUTE}；从有到无（关闭定时）属于降低风险方向，放行。
     * 表达式未变时完全不校验，避免阻塞 EDIT 用户改正文。
     * </p>
     *
     * @param request     请求
     * @param incomingCron 本次提交的表达式
     * @param currentCron  当前已保存的表达式
     */
    protected void requireExecuteForScheduledExecution(HttpServletRequest request, String incomingCron, String currentCron) {
        if (!isScheduledExecutionChanged(incomingCron, currentCron)) {
            return;
        }
        checkWorkspaceMethod(request, null, MethodFeature.EXECUTE,
            I18nMessageUtil.get("i18n.scheduled_execution_requires_execute_permission.7d44"));
    }

    /**
     * 可自动执行的数据内容变更闸门
     * <p>
     * 数据已经能自动执行（存在定时表达式或触发器地址）时，修改「会被自动执行的内容」等价于修改要执行的动作，
     * 需要当前用户在所属工作空间持有 {@link MethodFeature#EXECUTE}；只改名称、描述等不影响执行内容的字段不校验。
     * </p>
     *
     * @param request       请求
     * @param autoRunnable  是否已有自动执行路径（定时或触发器）
     * @param contentChanged 可执行内容是否发生变化
     */
    protected void requireExecuteForAutoRunnableContent(HttpServletRequest request, boolean autoRunnable, boolean contentChanged) {
        if (!autoRunnable || !contentChanged) {
            return;
        }
        checkWorkspaceMethod(request, null, MethodFeature.EXECUTE,
            I18nMessageUtil.get("i18n.runnable_content_requires_execute_permission.2f7c"));
    }

    /**
     * 判断本次提交是否「新开启/修改」了定时执行
     * <p>
     * 表达式规范化后比较：未变（含空值与空串、{@code !} 前缀关闭）返回 false；只有「从无到有」或「换成另一个表达式」
     * 才返回 true——关闭定时（有 → 无）属于降低风险方向，不需要执行权限。
     * </p>
     *
     * @param incomingCron 本次提交的表达式
     * @param currentCron  当前已保存的表达式
     * @return true 表示需要执行权限
     */
    public static boolean isScheduledExecutionChanged(String incomingCron, String currentCron) {
        String next = StringUtil.parseCron(StrUtil.trimToNull(incomingCron));
        String prev = StringUtil.parseCron(StrUtil.trimToNull(currentCron));
        if (StrUtil.equals(next, prev)) {
            return false;
        }
        return StrUtil.isNotEmpty(next);
    }

    /**
     * 校验当前请求用户在工作空间内是否持有指定方法特性
     *
     * @param request     请求（取默认工作空间）
     * @param workspaceId 工作空间；空表示取请求默认空间（{@link BaseWorkspaceService#getWorkspaceId} 必返回非空，
     *                    系统级数据没有工作空间，由 {@link org.dromara.jpom.service.user.TriggerUrlAssembler} 单独按系统管理员判定）
     * @param required    方法特性
     * @param message     拒绝时提示（i18n）
     */
    public static void checkWorkspaceMethod(HttpServletRequest request, String workspaceId, MethodFeature required, String message) {
        UserModel userModel = getUserByThreadLocal();
        // 签发/调度入口都在登录拦截器之后，取不到用户说明会话已失效：fail-closed，不放行
        Assert.state(userModel != null, I18nMessageUtil.get("i18n.no_permission.e343"));
        if (userModel.isSuperSystemUser()) {
            return;
        }
        String useWorkspaceId = StrUtil.emptyToDefault(workspaceId, BaseWorkspaceService.getWorkspaceId(request));
        if (StrUtil.equals(useWorkspaceId, ServerConst.WORKSPACE_GLOBAL)) {
            // GLOBAL 不是真实工作空间行（授权按具体空间表达）：回落到请求默认空间，避免 GLOBAL-EXECUTE 恒失败
            useWorkspaceId = BaseWorkspaceService.getWorkspaceId(request);
        }
        UserBindWorkspaceModel.PermissionResult permissionResult = SpringUtil.getBean(UserBindWorkspaceService.class)
            .checkPermission(userModel, useWorkspaceId + StrUtil.DASHED + required.name());
        Assert.state(permissionResult.isSuccess(), permissionResult.errorMsg(message));
    }

    /**
     * 验证 cron 表达式, demo 账号不能开启 cron
     *
     * @param cron cron
     * @return 原样返回
     */
    protected String checkCron(String cron) {
        return StringUtil.checkCron(cron, s -> {
            UserModel user = getUser();
            Assert.state(!user.isDemoUser(), PermissionInterceptor.DEMO_TIP);
            return s;
        });
    }

    /**
     * 为线程设置 用户
     *
     * @param userModel 用户
     */
    public static void resetInfo(UserModel userModel) {
        UserModel userModel1 = USER_MODEL_THREAD_LOCAL.get();
        if (userModel1 != null && userModel == UserModel.EMPTY) {
            // 已经存在，更新为 empty 、跳过
            return;
        }
        USER_MODEL_THREAD_LOCAL.set(userModel);
    }

    protected UserModel getUser() {
        UserModel userByThreadLocal = getUserByThreadLocal();
        Assert.notNull(userByThreadLocal, ServerConst.AUTHORIZE_TIME_OUT_CODE + StrUtil.EMPTY);
        return userByThreadLocal;
    }

    /**
     * 从线程 缓存中获取 用户信息
     *
     * @return 用户
     */
    public static UserModel getUserByThreadLocal() {
        return Optional.ofNullable(USER_MODEL_THREAD_LOCAL.get()).orElseGet(BaseServerController::getUserModel);
//		return ;
    }

    public static void removeAll() {
        USER_MODEL_THREAD_LOCAL.remove();
    }

    /**
     * 只清理 是 empty 对象
     */
    public static void removeEmpty() {
        UserModel userModel = USER_MODEL_THREAD_LOCAL.get();
        if (userModel == UserModel.EMPTY) {
            USER_MODEL_THREAD_LOCAL.remove();
        }
    }

    public static UserModel getUserModel() {
        ServletRequestAttributes servletRequestAttributes = tryGetRequestAttributes();
        if (servletRequestAttributes == null) {
            return null;
        }
        return (UserModel) servletRequestAttributes.getAttribute(LoginInterceptor.SESSION_NAME, RequestAttributes.SCOPE_SESSION);
    }

    @Override
    public void uploadSharding(MultipartFile file, String tempPath, String sliceId, Integer totalSlice, Integer nowSlice, String fileSumMd5, String... extNames) throws IOException {
        Assert.state(BaseServerController.SHARDING_IDS.containsKey(sliceId), I18nMessageUtil.get("i18n.invalid_shard_id.46fd"));
        super.uploadSharding(file, tempPath, sliceId, totalSlice, nowSlice, fileSumMd5, extNames);
    }

    @Override
    public File shardingTryMerge(String tempPath, String sliceId, Integer totalSlice, String fileSumMd5) throws IOException {
        Assert.state(BaseServerController.SHARDING_IDS.containsKey(sliceId), I18nMessageUtil.get("i18n.invalid_shard_id.46fd"));
        try {
            return super.shardingTryMerge(tempPath, sliceId, totalSlice, fileSumMd5);
        } finally {
            // 判断-删除分片id
            BaseServerController.SHARDING_IDS.remove(sliceId);
        }
    }
}
