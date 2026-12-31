/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.h2db;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.convert.Convert;
import cn.hutool.core.util.StrUtil;
import cn.hutool.db.Entity;
import cn.hutool.extra.servlet.JakartaServletUtil;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.ServerConst;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.dialect.DialectUtil;
import org.dromara.jpom.model.BaseWorkspaceModel;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.model.user.UserModel;
import org.springframework.util.Assert;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 支持全局贡献的数据
 *
 * @author bwcx_jzy
 * @since 2023/03/23
 */
public abstract class BaseGlobalOrWorkspaceService<T extends BaseWorkspaceModel> extends BaseWorkspaceService<T> {

    @Override
    public T getByKey(String keyValue, HttpServletRequest request) {
        return this.getByKey(keyValue, request, true);
    }

    /**
     * 按「当前工作空间 + GLOBAL」查询数据
     * <p>fill=false 时不会走 {@code fillSelectResult}，会保留密码、私钥等敏感字段，
     * 仅供内部需要原始凭证的场景使用（例如构建「获取分支」要把仓库凭证交给 git 插件）；
     * 返回给前端的接口必须保持 fill=true，避免敏感字段泄露。</p>
     *
     * @param keyValue 主键
     * @param request  请求信息
     * @param fill     是否填充（脱敏）查询结果
     * @return data
     */
    @Override
    public T getByKey(String keyValue, HttpServletRequest request, boolean fill) {
        String workspace = this.getCheckUserWorkspace(request);
        return super.getByKey(keyValue, fill, entity -> entity.set("workspaceId", CollUtil.newArrayList(workspace, ServerConst.WORKSPACE_GLOBAL)));
    }

    /**
     * 获取列表
     *
     * @param request 请求对象
     * @return page
     */
    @Override
    public PageResultDto<T> listPage(HttpServletRequest request) {
        // 验证工作空间权限
        Map<String, String> paramMap = JakartaServletUtil.getParamMap(request);
        String workspaceId = this.getCheckUserWorkspace(request);
        // 强制条件优先：先剔除客户端传入的同字段参数（workspaceId / workspaceId:in / %workspaceId% 等），
        // 再注入「当前空间 + GLOBAL」，避免客户端合成参数覆盖服务端硬性隔离条件（审计 P1-1）
        putForcedFilter(paramMap, "workspaceId:in", workspaceId + StrUtil.COMMA + ServerConst.WORKSPACE_GLOBAL);
        return super.listPage(paramMap);
    }

//    public PageResultDto<T> listPage(HttpServletRequest request, Map<String, String> paramMap) {
//        String workspaceId = this.getCheckUserWorkspace(request);
//        paramMap.put("workspaceId:in", workspaceId + StrUtil.COMMA + ServerConst.WORKSPACE_GLOBAL);
//        return super.listPage(paramMap, false);
//    }

    /**
     * 分组下拉
     * <p>必须与 {@link #listPage(HttpServletRequest)} 同口径：列表里能看到的行（当前空间 + GLOBAL），
     * 其分组就必须出现在下拉里。只按 {@code workspaceId = 当前空间} 过滤，会让全局数据上的分组
     * 变成「列表里看得见、下拉里选不到」（仓库、节点项目的全局分组曾因此丢失）。</p>
     *
     * @param request 请求对象
     * @return 分组列表
     */
    @Override
    public List<String> listGroup(HttpServletRequest request) {
        String workspaceId = this.getCheckUserWorkspace(request);
        String group = DialectUtil.wrapField("group");
        String sql = buildListGroupSql(this.getTableName(), group);
        return super.listGroupByName(sql, group, workspaceId, ServerConst.WORKSPACE_GLOBAL);
    }

    /**
     * 构造「当前空间 + GLOBAL」的分组查询 SQL
     * <p>独立成静态方法是为了让单元测试直接断言产物：条件必须是 {@code in (?,?)} 且带两个占位符，
     * 改回 {@code workspaceId=?} 会让全局数据的分组再次从下拉里消失。</p>
     *
     * @param tableName  表名
     * @param groupField 已经过方言包裹的分组字段
     * @return SQL
     */
    static String buildListGroupSql(String tableName, String groupField) {
        return String.format("select %s from %s where workspaceId in (?,?) group by %s", groupField, tableName, groupField);
    }

    @Override
    public List<T> listByWorkspace(HttpServletRequest request) {
        String workspaceId = this.getCheckUserWorkspace(request);
        Entity entity = Entity.create();
        entity.set("workspaceId", CollUtil.newArrayList(workspaceId, ServerConst.WORKSPACE_GLOBAL));
        List<Entity> entities = super.queryList(entity);
        return super.entityToBeanList(entities);
    }

    /**
     * 更新数据,根据ID+工作空间ID
     *
     * @param info    更新的数据
     * @param request 请求
     * @return 影响行数
     */
    public int updateById(T info, HttpServletRequest request) {
        String workspaceId = this.getCheckUserWorkspace(request);
        return super.updateById(info, entity -> entity.set("workspaceId", CollUtil.newArrayList(workspaceId, ServerConst.WORKSPACE_GLOBAL)));
    }

    @Override
    public int delByKey(String keyValue, HttpServletRequest request) {
        String workspaceId = this.getCheckUserWorkspace(request);
        return super.delByKey(keyValue, entity -> entity.set("workspaceId", CollUtil.newArrayList(workspaceId, ServerConst.WORKSPACE_GLOBAL)));
    }

    @Override
    public int delByWorkspace(HttpServletRequest request, Consumer<Entity> consumer) {
        String workspaceId = this.getCheckUserWorkspace(request);
        return super.delByKey(null, entity -> {
            entity.set("workspaceId", CollUtil.newArrayList(workspaceId, ServerConst.WORKSPACE_GLOBAL));
            consumer.accept(entity);
            int size = entity.size();
            Assert.state(size > 1, I18nMessageUtil.get("i18n.no_parameters_added.1721"));
        });
    }

    @Override
    public T getByKey(String keyValue, UserModel userModel) {
        return super.getByKey(keyValue, userModel);
    }

    /**
     * 查询数据，并判断管理和创建人
     *
     * @param keyValue 主机id
     * @param request  请求信息
     * @return data
     */
    public T getByKeyAndGlobal(String keyValue, HttpServletRequest request) {
        return this.getByKeyAndGlobal(keyValue, request, I18nMessageUtil.get("i18n.data_does_not_exist.b201"));
    }

    /**
     * 查询数据，并判断管理和创建人
     *
     * @param keyValue 主机id
     * @param request  请求信息
     * @return data
     */
    public T getByKeyAndGlobal(String keyValue, HttpServletRequest request, String errorMsg) {
        T byKey = this.getByKey(keyValue, request);
        Assert.notNull(byKey, errorMsg);
        UserModel userModel = BaseServerController.getUserByThreadLocal();
        Assert.notNull(userModel, I18nMessageUtil.get("i18n.not_logged_in.c89f"));
        if (StrUtil.equals(byKey.getWorkspaceId(), ServerConst.WORKSPACE_GLOBAL) && !userModel.isSystemUser()) {
            // 是全局共享数据，并且不是管理员
            Assert.state(StrUtil.equals(userModel.getId(), byKey.getCreateUser()), I18nMessageUtil.get("i18n.no_current_data_permission.17d7"));
        }
        return byKey;
    }

    public String covertGlobalWorkspace(HttpServletRequest request) {
        Map<String, String> paramMap = JakartaServletUtil.getParamMap(request);
        boolean global = Convert.toBool(paramMap.get("global"), false);
        // 判断是否为全局模式
        return global ? ServerConst.WORKSPACE_GLOBAL : this.getCheckUserWorkspace(request);
    }

}
