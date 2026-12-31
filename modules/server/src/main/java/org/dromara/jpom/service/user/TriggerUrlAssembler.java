/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.user;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.extra.spring.SpringUtil;
import cn.keepbx.jpom.model.BaseIdModel;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.CryptoUtil;
import org.dromara.jpom.common.ServerConst;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.model.user.UserBindWorkspaceModel;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.service.user.UserBindWorkspaceService;
import org.dromara.jpom.common.UrlRedirectUtil;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.service.ITriggerToken;
import org.dromara.jpom.service.h2db.BaseWorkspaceService;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 触发器地址统一收口点
 * <p>
 * 全站「生成触发器地址」入口（构建、节点项目、节点脚本、脚本、SSH 命令、SSH 项目、环境变量、文件存储、
 * 静态文件存储、系统备份）都只经过本类的三个方法，禁止入口自己判空、自己调 {@code restToken}、
 * 自己拼 contextPath：
 * </p>
 * <ul>
 *     <li>{@link #require(Supplier, String)}：统一「查不到 → 405」，不再有 500 空指针；</li>
 *     <li>{@link #issue}：统一 token 首次生成/重置 + 审计落库（{@code TRIGGER_TOKEN_LOG}）+ 地址装配；</li>
 *     <li>{@link #issueGlobal}：没有实体 id 的全局 token（系统备份）走同一段逻辑。</li>
 * </ul>
 * <p>
 * 新增一种触发器：实现 {@link ITriggerToken}（含 {@code updateTriggerToken}）→ 控制器调 {@code issue} 一行，
 * 其余零改动。历史教训见 B-041（同类缺陷在兄弟入口重复出现三次）。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
@Service
public class TriggerUrlAssembler {

    private final TriggerTokenLogServer triggerTokenLogServer;

    public TriggerUrlAssembler(TriggerTokenLogServer triggerTokenLogServer) {
        this.triggerTokenLogServer = triggerTokenLogServer;
    }

    /**
     * 签发前校验：触发地址会让调用方执行动作，签发权限必须与执行权限一致
     * <p>
     * 这里只判断 {@link ITriggerToken#triggerIssueMethod()}：{@link MethodFeature#NULL} 的类型（文件存储、
     * 静态文件存储、工作空间环境变量）只读写数据，维持原行为；其余一律要求当前请求用户在实体所属工作空间
     * 持有 {@link MethodFeature#EXECUTE}。
     * </p>
     *
     * @param service   数据服务
     * @param dataId    数据 ID
     * @param request   请求（工作空间与当前用户）
     */
    public void requireIssuePermission(ITriggerToken service, String dataId, HttpServletRequest request) {
        MethodFeature required = service.triggerIssueMethod();
        if (required == null || required == MethodFeature.NULL) {
            return;
        }
        this.requireWorkspaceMethod(service.triggerWorkspaceId(dataId), required, request,
            I18nMessageUtil.get("i18n.trigger_url_requires_execute_permission.9c21"));
    }

    /**
     * 执行端二次校验：签发人当前仍持有该功能的执行权限，撤权后旧 token 立即失效
     *
     * @param service   数据服务
     * @param dataId    数据 ID
     * @param userModel 触发器签发人
     * @param request   请求
     */
    public void requireExecutePermission(ITriggerToken service, String dataId, String token, UserModel userModel, HttpServletRequest request) {
        MethodFeature required = service.triggerIssueMethod();
        if (required == null || required == MethodFeature.NULL) {
            return;
        }
        Assert.state(userModel != null, I18nMessageUtil.get("i18n.trigger_token_error_or_expired_with_code.393b"));
        if (userModel.isSuperSystemUser()) {
            return;
        }
        String workspaceId = service.triggerWorkspaceId(dataId);
        if (StrUtil.equals(workspaceId, ServerConst.WORKSPACE_GLOBAL)) {
            // GLOBAL 不是真实工作空间行：优先用签发时记录的授权空间，调用方改 workspaceId 参数不能改变判定
            String bindWorkspaceId = triggerTokenLogServer.getWorkspaceIdByToken(token, service.typeName());
            workspaceId = StrUtil.emptyToDefault(bindWorkspaceId, BaseWorkspaceService.getWorkspaceId(request));
        }
        if (StrUtil.isEmpty(workspaceId)) {
            // 系统级数据（如系统备份）：没有工作空间可用于授权表达，按系统管理员判定
            Assert.state(userModel.isSystemUser(), I18nMessageUtil.get("i18n.no_server_management_permission.ee19"));
            return;
        }
        UserBindWorkspaceModel.PermissionResult permissionResult = SpringUtil.getBean(UserBindWorkspaceService.class)
            .checkPermission(userModel, workspaceId + StrUtil.DASHED + required.name());
        Assert.state(permissionResult.isSuccess(), permissionResult.errorMsg(
            I18nMessageUtil.get("i18n.trigger_execute_permission_denied.5b18")));
    }

    /**
     * 计算签发时用于授权判定的工作空间（签发与执行两侧共用同一口径）
     *
     * @param service 数据服务
     * @param dataId  数据 ID
     * @param request 请求
     * @return 授权工作空间；系统级数据返回 null
     */
    private String resolveAuthorizedWorkspace(ITriggerToken service, String dataId, HttpServletRequest request) {
        String workspaceId = service.triggerWorkspaceId(dataId);
        if (StrUtil.isEmpty(workspaceId) || StrUtil.equals(workspaceId, ServerConst.WORKSPACE_GLOBAL)) {
            // 与签发闸门同一口径：数据不属于具体空间（GLOBAL/未声明）时按当前请求工作空间判定，
            // 并把判定结果记到 token 上，执行端按此复核
            workspaceId = BaseWorkspaceService.getWorkspaceId(request);
        }
        return workspaceId;
    }

    /**
     * 按工作空间校验当前请求用户的方法特性
     *
     * @param workspaceId 工作空间（空表示系统级）
     * @param required    方法特性
     * @param request     请求
     * @param message     拒绝提示（i18n）
     */
    private void requireWorkspaceMethod(String workspaceId, MethodFeature required, HttpServletRequest request, String message) {
        BaseServerController.checkWorkspaceMethod(request, workspaceId, required, message);
    }

    /**
     * 统一取数：查不到一律 405（业务异常），不再把 null 交给调用方
     *
     * @param loader          取数（内部可先做归属/隐私等业务校验）
     * @param notFoundMessage 不存在时的提示（i18n）
     * @param <T>             实体类型
     * @return 非 null 实体
     */
    public <T extends BaseIdModel> T require(Supplier<T> loader, String notFoundMessage) {
        T item = loader.get();
        Assert.notNull(item, notFoundMessage);
        return item;
    }

    /**
     * 发放 token 并装配地址（实体类触发器）
     *
     * @param service   数据服务（typeName 用于审计落库与类型登记）
     * @param item      数据实体（非 null，由 {@link #require} 取得）
     * @param rest      非空表示重置
     * @param userId    操作人（审计表记录）
     * @param urls      该类型的地址模板集合
     * @param request   请求（取代理 contextPath）
     * @return 响应体
     */
    public Map<String, String> issue(ITriggerToken service, String dataId, String oldToken, String rest, String userId,
                                     TriggerUrls urls, HttpServletRequest request) {
        return this.issue(service, dataId, oldToken, rest, userId, urls, request, null);
    }

    /**
     * 发放 token 并装配地址（带别名地址的场景，如文件存储）
     *
     * @param service    数据服务
     * @param item       数据实体
     * @param rest       非空表示重置
     * @param userId     操作人
     * @param urls       地址模板集合
     * @param request    请求
     * @param aliasValue 别名（可空；为空时 alias 类地址不输出）
     * @return 响应体
     */
    public Map<String, String> issue(ITriggerToken service, String dataId, String oldToken, String rest, String userId,
                                     TriggerUrls urls, HttpServletRequest request, String aliasValue) {
        // 签发即授权：查既有地址也算签发（否则只读用户能拿到一个可执行地址）
        this.requireIssuePermission(service, dataId, request);
        String authorizedWorkspaceId = this.resolveAuthorizedWorkspace(service, dataId, request);
        String token = oldToken;
        if (StrUtil.isEmpty(token) || StrUtil.isNotEmpty(rest)) {
            token = triggerTokenLogServer.restToken(token, service.typeName(), dataId, userId, authorizedWorkspaceId);
            service.updateTriggerToken(dataId, token);
        } else {
            // 已有地址：补写签发授权空间（旧数据升级后首次取地址时补齐，token 不变）
            triggerTokenLogServer.updateWorkspaceId(token, service.typeName(), authorizedWorkspaceId);
        }
        return this.assemble(dataId, token, aliasValue, urls, request);
    }

    /**
     * 发放 token 并装配地址（没有实体 id 的全局 token，如系统备份）
     *
     * @param oldToken 旧 token
     * @param rest     非空表示重置
     * @param saver    新 token 落库
     * @param urls     地址模板集合
     * @param request  请求
     * @return 响应体
     */
    public Map<String, String> issueGlobal(String oldToken, String rest, Consumer<String> saver,
                                           TriggerUrls urls, HttpServletRequest request) {
        return this.issueGlobal(oldToken, rest, saver, urls, request, null);
    }

    /**
     * 发放全局 token（没有实体 id），并把签发人记入 token 台账，供执行端复核
     *
     * @param oldToken 旧 token
     * @param rest     非空表示重置
     * @param saver    新 token 落库
     * @param urls     地址模板集合
     * @param request  请求
     * @param logType  台账类型（null 表示不记录签发人）
     * @return 响应体
     */
    public Map<String, String> issueGlobal(String oldToken, String rest, Consumer<String> saver,
                                           TriggerUrls urls, HttpServletRequest request, String logType) {
        // 系统级触发器（系统备份）会执行动作，签发要求系统管理员（与资产管理同一口径）
        UserModel userModel = BaseServerController.getUserByThreadLocal();
        Assert.state(userModel != null, I18nMessageUtil.get("i18n.no_permission.e343"));
        if (!userModel.isSuperSystemUser()) {
            Assert.state(userModel.isSystemUser(), I18nMessageUtil.get("i18n.no_server_management_permission.ee19"));
        }
        String token = oldToken;
        if (StrUtil.isEmpty(token) || StrUtil.isNotEmpty(rest)) {
            // 未登录入口的凭据：随机源必须是 SecureRandom（IdUtil.fastUUID 底层是 ThreadLocalRandom）
            token = CryptoUtil.randomUuid();
            saver.accept(token);
            if (StrUtil.isNotEmpty(logType)) {
                // 执行端没有登录态，只能靠台账里的签发人判断「谁有权让它执行」
                triggerTokenLogServer.recordToken(token, logType, null, userModel.getId(), null);
            }
        } else if (StrUtil.isNotEmpty(logType)) {
            // 旧 token（升级前签发）：补记签发人，执行端由此获得校验依据
            triggerTokenLogServer.recordToken(token, logType, null, userModel.getId(), null);
        }
        return this.assemble(null, token, null, urls, request);
    }

    /**
     * 统一的成功文案：普通查询回 ok，重置回「重置成功」
     *
     * @param rest 非空表示重置
     * @return 文案
     */
    public static String successMessage(String rest) {
        return StrUtil.isEmpty(rest) ? "ok" : I18nMessageUtil.get("i18n.reset_success.faa3");
    }

    private Map<String, String> assemble(String dataId, String token, String aliasValue, TriggerUrls urls, HttpServletRequest request) {
        String contextPath = UrlRedirectUtil.getHeaderProxyPath(request, ServerConst.PROXY_PATH);
        Map<String, String> map = new LinkedHashMap<>(10);
        for (TriggerUrls.Entry entry : urls.entries()) {
            String idValue = entry.isAlias() ? aliasValue : dataId;
            if (entry.isAlias() && StrUtil.isEmpty(idValue)) {
                continue;
            }
            String url = entry.getTemplate().
                replace("{id}", StrUtil.nullToEmpty(idValue)).
                replace("{token}", StrUtil.nullToEmpty(token));
            map.put(entry.getResponseKey(), FileUtil.normalize(String.format("/%s/%s", contextPath, url)));
        }
        if (urls.includeDataId()) {
            map.put("id", dataId);
        }
        map.put("token", token);
        return map;
    }
}
