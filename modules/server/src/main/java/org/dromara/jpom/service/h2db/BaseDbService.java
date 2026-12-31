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
import cn.hutool.core.date.DatePattern;
import cn.hutool.core.date.DateTime;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.date.SystemClock;
import cn.hutool.core.map.MapUtil;
import cn.hutool.core.thread.ThreadUtil;
import cn.hutool.core.util.*;
import cn.hutool.db.Entity;
import cn.hutool.db.Page;
import cn.hutool.db.sql.Condition;
import cn.hutool.db.sql.Direction;
import cn.hutool.db.sql.Order;
import cn.hutool.extra.servlet.JakartaServletUtil;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.Const;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.db.BaseDbCommonService;
import org.dromara.jpom.db.DbExtConfig;
import org.dromara.jpom.dialect.DialectUtil;
import org.dromara.jpom.model.BaseDbModel;
import org.dromara.jpom.model.BaseUserModifyDbModel;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.model.user.UserModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.util.Assert;

import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 数据库操作 通用 serve
 *
 * @author bwcx_jzy
 * @since 2021/8/13
 */
@Slf4j
public abstract class BaseDbService<T extends BaseDbModel> extends BaseDbCommonService<T> {

    /**
     * 旧版本分组
     */
    private final boolean canGroup;
    /**
     * 新版本分组字段
     */
    private final boolean canGroupName;
    /**
     * 默认排序规则
     */
    private static final Order[] DEFAULT_ORDERS = new Order[]{
        new Order("createTimeMillis", Direction.DESC),
        new Order("modifyTimeMillis", Direction.DESC),
        new Order("id", Direction.DESC)
    };

    /**
     * 允许作为查询/排序字段的标识符（请求参数名会作为数据库字段名使用，必须限制字符集）
     */
    private static final Pattern SAFE_FIELD_PATTERN = Pattern.compile("[A-Za-z0-9_]+");

    public BaseDbService() {
        super();
        this.canGroup = ReflectUtil.hasField(this.tClass, "group");
        this.canGroupName = ReflectUtil.hasField(this.tClass, "groupName");
    }

    public boolean isCanGroup() {
        return canGroup;
    }

    /**
     * 是否使用新版本分组字段（{@code groupName}）
     *
     * @return true 表示模型里存在 groupName 字段（含父类字段）
     */
    public boolean isCanGroupName() {
        return canGroupName;
    }

    /**
     * load date group by group name
     *
     * @return list
     */
    public List<String> listGroup() {
        String group = DialectUtil.wrapField("group");
        String sql = String.format("select %s from %s group by %s", group, getTableName(), group);
        return this.listGroupByName(sql, "group");
    }


    /**
     * load date group by group name
     *
     * @return list
     */
    public List<String> listGroupName() {
        String group = DialectUtil.wrapField("groupName");
        String sql = String.format("select %s from %s group by %s", group, getTableName(), group);
        //String sql = "select groupName from " + this.getTableName() + " group by groupName";
        return this.listGroupByName(sql, "groupName");
    }

    /**
     * 获取分组字段
     *
     * @param sql    sql 预计
     * @param params 参数
     * @return list
     */
    public List<String> listGroupByName(String sql, String fieldName, Object... params) {
        Assert.state(this.canGroup || this.canGroupName, I18nMessageUtil.get("i18n.data_table_not_supported_for_grouping.6678"));
        List<Entity> list = super.query(sql, params);
        String unWrapField = DialectUtil.unWrapField(fieldName);
        // 筛选字段
        return list.stream()
            .flatMap(entity -> {
                Object obj = entity.get(unWrapField);
                if (obj == null) {
                    return null;
                }
                return Stream.of(String.valueOf(obj));
            })
            .filter(Objects::nonNull)
            .distinct()
            .collect(Collectors.toList());
    }


    /**
     * 恢复字段（旧版本分组字段 {@code group}）
     * <p>
     * 启动时由 {@code DataInitEvent} 对所有「类里有 group 字段」的表调用一次：把 null/空串分组修复为默认分组，
     * 保证「空分组」不会长期留在库里（分组是虚拟逻辑分组，空值既不是分组也没有展示意义）。
     * </p>
     */
    public void repairGroupFiled() {
        Assert.state(this.canGroup, I18nMessageUtil.get("i18n.data_table_not_supported_for_grouping.6678"));
        String sql = buildRepairGroupSql(getTableName(), "group", DialectUtil::wrapField);
        super.execute(sql, Const.DEFAULT_GROUP_NAME.get());
    }

    /**
     * 恢复字段（新版本分组字段 {@code groupName}）
     * <p>
     * 与 {@link #repairGroupFiled()} 同一套规则，只是字段名不同：机器资产、流水线等把分组字段改名为
     * {@code groupName} 之后，启动时的空分组修复必须跟着覆盖，否则老数据里的空分组永远不会被归一。
     * </p>
     */
    public void repairGroupNameFiled() {
        Assert.state(this.canGroupName, I18nMessageUtil.get("i18n.data_table_not_supported_for_grouping.6678"));
        String sql = buildRepairGroupSql(getTableName(), "groupName", DialectUtil::wrapField);
        super.execute(sql, Const.DEFAULT_GROUP_NAME.get());
    }

    /**
     * 构造「把空分组修复为默认分组」的 SQL
     * <p>
     * 独立成静态包级方法是为了让单元测试直接断言产物：{@code is null} 与 {@code = ''} 两个条件缺一不可
     * （只判空串会漏掉 NULL，只判 NULL 会漏掉空串）；字段包裹器由调用方注入，避免单测依赖数据库方言。
     * </p>
     *
     * @param tableName    表名
     * @param fieldName    分组字段名
     * @param fieldWrapper 字段包裹器（生产为 {@link DialectUtil#wrapField(String)}）
     * @return 更新 SQL
     */
    static String buildRepairGroupSql(String tableName, String fieldName, Function<String, String> fieldWrapper) {
        String field = fieldWrapper.apply(fieldName);
        return String.format("update %s set %s =? where %s is null or %s = ''", tableName, field, field, field);
    }

    public int insert(T t) {
        this.fillInsert(t);
        int count = super.insertDb(t);
        this.executeClear();
        return count;
    }

    /**
     * 先尝试 更新，更新失败插入
     *
     * @param t 数据
     */
    public void upsert(T t) {
        int update = this.updateById(t);
        if (update <= 0) {
            this.insert(t);
        }
    }

    public void insert(Collection<T> t) {
        // def create time
        t.forEach(this::fillInsert);
        super.insertDb(t);
        this.executeClear();
    }

    /**
     * 插入数据填充
     *
     * @param t 数据
     */
    protected void fillInsert(T t) {
        // def create time
        t.setCreateTimeMillis(ObjectUtil.defaultIfNull(t.getCreateTimeMillis(), SystemClock.now()));
        t.setId(StrUtil.emptyToDefault(t.getId(), IdUtil.fastSimpleUUID()));
        if (t instanceof BaseUserModifyDbModel) {
            UserModel userModel = BaseServerController.getUserModel();
            userModel = userModel == null ? BaseServerController.getUserByThreadLocal() : userModel;
            // 获取数据修改人
            BaseUserModifyDbModel modifyDbModel = (BaseUserModifyDbModel) t;
            if (userModel != null) {
                modifyDbModel.setModifyUser(ObjectUtil.defaultIfNull(modifyDbModel.getModifyUser(), userModel.getId()));
                modifyDbModel.setCreateUser(ObjectUtil.defaultIfNull(modifyDbModel.getCreateUser(), userModel.getId()));
            }
        }
    }

    /**
     * update by id with data
     *
     * @param info          data
     * @param whereConsumer 查询条件回调
     * @return 影响的行数
     */
    public int updateById(T info, Consumer<Entity> whereConsumer) {
        // check id
        String id = info.getId();
        Assert.hasText(id, I18nMessageUtil.get("i18n.cannot_execute_error.4c29"));
        // def modify time
        info.setModifyTimeMillis(ObjectUtil.defaultIfNull(info.getModifyTimeMillis(), SystemClock.now()));

        // fill modify user
        if (info instanceof BaseUserModifyDbModel) {
            BaseUserModifyDbModel modifyDbModel = (BaseUserModifyDbModel) info;
            UserModel userModel = BaseServerController.getUserModel();
            if (userModel != null) {
                modifyDbModel.setModifyUser(ObjectUtil.defaultIfNull(modifyDbModel.getModifyUser(), userModel.getId()));
            }
        }
        //
        Entity entity = this.dataBeanToEntity(info);
        //
        this.removeUpdate(entity);
        //
        Entity where = new Entity();
        // 使用 Condition 绑定主键值，避免条件表达式注入（主键值可能来自请求参数）
        where.set(ID_STR, new Condition(ID_STR, "=", id));
        if (whereConsumer != null) {
            whereConsumer.accept(where);
        }
        return super.updateDb(entity, where);
    }

    private void removeUpdate(Entity entity) {
        for (String s : new String[]{ID_STR, "createTimeMillis", "createUser"}) {
            entity.remove(DialectUtil.wrapField(s));
            entity.remove(s);
        }
    }


    /**
     * 根据主键查询实体
     *
     * @param keyValue 主键值
     * @return 数据
     */
    public T getByKey(String keyValue) {
        return this.getByKey(keyValue, true);
    }

    /**
     * 根据主键查询实体
     *
     * @param keyValue 主键值
     * @return 数据
     */
    public List<T> getByKey(Collection<String> keyValue) {
        return this.getByKey(keyValue, true, null);
    }

    /**
     * 根据主键查询实体
     *
     * @param keyValue 主键值
     * @return 数据
     */
    public T getByKey(String keyValue, boolean fill) {
        return this.getByKey(keyValue, fill, null);
    }

    /**
     * update by id with data
     *
     * @param info data
     * @return 影响的行数
     */
    public int updateById(T info) {
        return this.updateById(info, null);
    }

    public int update(Entity entity, Entity where) {
        this.removeUpdate(entity);
        return super.updateDb(entity, where);
    }

    /**
     * 同步 bean 删除
     *
     * @param info bean
     * @return 影响行数
     */
    public int delByBean(T info) {
        Entity where = this.dataBeanToQueryEntity(info);
        Assert.state(!where.isEmpty(), I18nMessageUtil.get("i18n.no_parameters_added_with_minus_two.a7cf"));
        return this.del(where);
    }


    /**
     * 根据主键删除
     *
     * @param keyValue 主键值
     * @return 影响行数
     */
    public int delByKey(String keyValue) {
        if (StrUtil.isEmpty(keyValue)) {
            return 0;
        }
        return this.delByKey(keyValue, null);
    }

    /**
     * 根据主键删除
     *
     * @param ids 主键值
     * @return 影响行数
     */
    public int delByKey(List<String> ids) {
        if (CollUtil.isEmpty(ids)) {
            return 0;
        }
        return this.delByKey(ids, null);
    }

    /**
     * 根据主键生成
     *
     * @param keyValue 主键值
     * @param consumer 回调
     * @return 影响行数
     */
    public int delByKey(Object keyValue, Consumer<Entity> consumer) {
        Entity where = new Entity(tableName);
        if (keyValue != null) {
            if (keyValue instanceof String) {
                // 使用 Condition 绑定主键值，避免条件表达式注入（主键值可能来自请求参数）
                where.set(ID_STR, new Condition(ID_STR, "=", keyValue));
            } else {
                where.set(ID_STR, keyValue);
            }
        }
        if (consumer != null) {
            consumer.accept(where);
        }
        Assert.state(!where.isEmpty(), I18nMessageUtil.get("i18n.no_parameters_added_with_minus_one.e47d"));
        return del(where);
    }

    /**
     * 判断是否存在
     *
     * @param data 实体
     * @return true 存在
     */
    public boolean exists(T data) {
        Entity entity = this.dataBeanToQueryEntity(data);
        return this.exists(entity);
    }

    /**
     * 判断是否存在
     *
     * @param dataId 数据id
     * @return true 存在
     */
    public boolean exists(String dataId) {
        if (StrUtil.isEmpty(dataId)) {
            return false;
        }
        Entity entity = Entity.create();
        entity.set(ID_STR, new Condition(ID_STR, "=", dataId));
        long count = this.count(entity);
        return count > 0;
    }

    /**
     * 判断是否存在
     *
     * @param where 条件
     * @return true 存在
     */
    public boolean exists(Entity where) {
        long count = this.count(where);
        return count > 0;
    }

    /**
     * 查询一个
     *
     * @param where 条件
     * @return Entity
     */
    public Entity query(Entity where) {
        List<Entity> entities = this.queryList(where);
        return CollUtil.getFirst(entities);
    }

    /**
     * 查询 list
     *
     * @param where 条件
     * @return data
     */
    public List<T> listByEntity(Entity where) {
        List<Entity> entity = this.queryList(where);
        return this.entityToBeanList(entity);
    }

    /**
     * 查询 list
     *
     * @param where 条件
     * @param fill  是否填充
     * @return data
     */
    public List<T> listByEntity(Entity where, boolean fill) {
        List<Entity> entity = this.queryList(where);
        return this.entityToBeanList(entity, fill);
    }

    /**
     * 查询列表
     *
     * @param data   数据
     * @param count  查询数量
     * @param orders 排序
     * @return List
     */
    public List<T> queryList(T data, int count, Order... orders) {
        Entity where = this.dataBeanToQueryEntity(data);
        return this.queryList(where, count, orders);
    }

    /**
     * 查询列表
     *
     * @param where  条件
     * @param count  查询数量
     * @param orders 排序
     * @return List
     */
    public List<T> queryList(Entity where, int count, Order... orders) {
        Page page = new Page(1, count);
        page.addOrder(orders);
        PageResultDto<T> tPageResultDto = this.listPage(where, page);
        return tPageResultDto.getResult();
    }


    /**
     * 分页查询
     *
     * @param where 条件
     * @param page  分页
     * @return 结果
     */
    public PageResultDto<T> listPage(Entity where, Page page) {
        return this.listPage(where, page, true);
    }

    /**
     * 分页查询
     *
     * @param where 条件
     * @param page  分页
     * @return 结果
     */
    public List<T> listPageOnlyResult(Entity where, Page page) {
        PageResultDto<T> pageResultDto = this.listPage(where, page);
        return pageResultDto.getResult();
    }

    /**
     * sql 查询 list
     *
     * @param sql    sql 语句
     * @param params 参数
     * @return list
     */
    public List<T> queryList(String sql, Object... params) {
        List<Entity> query = this.query(sql, params);
        return this.entityToBeanList(query);
    }

    /**
     * 查询实体对象
     *
     * @param data 实体
     * @return data
     */
    public List<T> listByBean(T data) {
        return this.listByBean(data, true);
    }

    /**
     * 查询实体对象
     *
     * @param data 实体
     * @return data
     */
    public List<T> listByBean(T data, boolean fill) {
        Entity where = this.dataBeanToQueryEntity(data);
        List<Entity> entitys = this.queryList(where);
        return this.entityToBeanList(entitys, fill);
    }

    /**
     * 查询实体对象
     *
     * @param data 实体
     * @return data
     */
    public T queryByBean(T data) {
        Entity where = this.dataBeanToQueryEntity(data);
        Entity entity = this.query(where);
        return this.entityToBean(entity, true);
    }

    public List<T> list() {
        return this.list(true);
    }

    public List<T> list(boolean fill) {
        return this.listByBean(ReflectUtil.newInstance(this.tClass), fill);
    }

    public long count() {
        return super.count(Entity.create());
    }

    public long count(T data) {
        return super.count(this.dataBeanToQueryEntity(data));
    }

    /**
     * 通用的分页查询, 使用该方法查询，数据库表字段不能包含 "page", "limit", "order_field", "order", "total"
     * <p>
     * page=1&limit=10&order=ascend&order_field=name
     *
     * @param request 请求对象
     * @return page
     */
    public PageResultDto<T> listPage(HttpServletRequest request) {
        return this.listPage(request, true);
    }

    /**
     * 通用的分页查询, 使用该方法查询，数据库表字段不能包含 "page", "limit", "order_field", "order", "total"
     * <p>
     * page=1&limit=10&order=ascend&order_field=name
     *
     * @param request 请求对象
     * @return page
     */
    public PageResultDto<T> listPage(HttpServletRequest request, boolean fill) {
        Map<String, String> paramMap = JakartaServletUtil.getParamMap(request);
        return this.listPage(paramMap, fill);
    }

    /**
     * 转换为 page 对象
     *
     * @param paramMap 请求参数
     * @return page
     */
    public Page parsePage(Map<String, String> paramMap) {
        int page = Convert.toInt(paramMap.get("page"), 1);
        int limit = Convert.toInt(paramMap.get("limit"), 10);
        Assert.state(page > 0, "page value error");
        Assert.state(limit > 0 && limit < 200, "limit value error");
        // 移除 默认字段
        MapUtil.removeAny(paramMap, "page", "limit", "order_field", "order", "total");
        //
        return new Page(page, limit);
    }

    /**
     * 通用的分页查询, 使用该方法查询，数据库表字段不能包含 "page", "limit", "order_field", "order", "total"
     * <p>
     * page=1&limit=10&order=ascend&order_field=name
     *
     * @param paramMap 请求参数
     * @return page
     */
    public PageResultDto<T> listPage(Map<String, String> paramMap) {
        return this.listPage(paramMap, true);
    }

    /**
     * 通用的分页查询, 使用该方法查询，数据库表字段不能包含 "page", "limit", "order_field", "order", "total"
     * <p>
     * page=1&limit=10&order=ascend&order_field=name
     *
     * @param paramMap 请求参数
     * @return page
     */
    public PageResultDto<T> listPage(Map<String, String> paramMap, boolean fill) {
        String orderField = paramMap.get("order_field");
        String order = paramMap.get("order");
        //
        Page pageReq = this.parsePage(paramMap);
        this.removeNotExistWorkspaceParam(paramMap);
        Entity where = buildWhere(paramMap, DialectUtil::wrapField);
        // 排序
        if (StrUtil.isNotEmpty(orderField)) {
            orderField = StrUtil.removeAll(orderField, "%");
            if (isSafeFieldName(orderField)) {
                pageReq.addOrder(new Order(DialectUtil.wrapField(orderField), StrUtil.equalsIgnoreCase(order, "ascend") ? Direction.ASC : Direction.DESC));
            } else {
                log.warn("ignore invalid order field: {}", orderField);
            }
        }
        return this.listPage(where, pageReq, fill);
    }

    /**
     * 注入服务端强制过滤条件，并先剔除客户端传入的同字段参数。
     * <p>
     * 服务端强制条件（工作空间隔离的 {@code workspaceId}/{@code workspaceId:in} 等）与客户端查询参数
     * 共用同一套 {@code paramMap} 字符串协议：客户端可以构造 {@code workspaceId}、{@code workspaceId:in}、
     * {@code %workspaceId%} 等「{@link #resolveFilterField(String)} 后同字段」的 key，在
     * {@link #buildWhere(Map, Function)} 中被映射为同一个数据库字段，从而覆盖服务端注入的强制条件
     * （2026-11-08 审计 P1-1）。
     * <p>
     * 本方法在写入强制条件前先删除所有解析后同字段的客户端 key（忽略大小写，避免 {@code WorkspaceId}
     * 之类的变体绕过），保证最终查询条件唯一来自服务端。
     *
     * @param paramMap 请求参数（会被原地修改）
     * @param rawKey   服务端强制条件参数名，如 {@code workspaceId}、{@code workspaceId:in}
     * @param value    强制条件值
     */
    public static void putForcedFilter(Map<String, String> paramMap, String rawKey, String value) {
        String field = resolveFilterField(rawKey);
        if (field == null) {
            throw new IllegalArgumentException("invalid forced filter field: " + rawKey);
        }
        paramMap.keySet().removeIf(key -> StrUtil.equalsIgnoreCase(field, resolveFilterField(key)));
        paramMap.put(rawKey, value);
    }

    /**
     * 根据请求参数构建查询条件
     * <p>
     * 请求参数名会被当作数据库字段名使用，必须先校验为合法标识符、并用 {@link Condition} 绑定值，避免 SQL 注入；
     * 同时 {@code %field%}、{@code field:in}、{@code field[0]/field[1]} 等过滤语法必须在字段名校验前剥离后缀。
     * <p>
     * 独立成静态包级方法是为了让单元测试能直接断言构建结果：2.11.13 曾因在字段名校验时未先剥离 {@code :in}
     * 后缀，导致 {@code workspaceId:in} 被静默丢弃、工作空间隔离整体失效。**禁止只测试
     * {@link #resolveFilterField(String)} 而跳过本方法**，否则同类回归仍会逃逸。
     *
     * @param paramMap     请求参数（调用方需已移除 page/limit/order_field/order 等分页参数）
     * @param fieldWrapper 字段名包裹器（生产为 {@link DialectUtil#wrapField(String)}，单测可注入简单实现）
     * @return 查询条件
     */
    /**
     * 剔除「实体表里没有 workspaceId 列」时客户端仍携带的工作空间参数。
     * <p>
     * 客户端（含旧脚本、统一封装的请求头/参数）习惯给所有列表接口都带上 {@code workspaceId}，
     * 但机器资产（{@code MACHINE_NODE_INFO}）、集群等实体并不属于工作空间。这类参数如果直接进
     * {@link #buildWhere}，会被当成列名拼进 SQL，报 {@code Column "WORKSPACEID" not found} 并 500。
     * 只对「非工作空间实体」生效，工作空间实体的隔离条件（{@code injectWorkspaceParam}）不受影响。
     *
     * @param paramMap 请求参数（会被就地修改）
     */
    private void removeNotExistWorkspaceParam(Map<String, String> paramMap) {
        if (CollUtil.isEmpty(paramMap) || this.tClass == null) {
            return;
        }
        if (removeNotExistWorkspaceParam(this.tClass, paramMap)) {
            log.debug("ignore workspaceId filter for non-workspace entity: {}", this.tClass.getSimpleName());
        }
    }

    /**
     * 非工作空间实体剔除 workspaceId 过滤参数（可单测的纯函数版本）
     *
     * @param entityClass 实体类型
     * @param paramMap    请求参数（就地修改）
     * @return true 确实剔除了参数
     */
    static boolean removeNotExistWorkspaceParam(Class<?> entityClass, Map<String, String> paramMap) {
        if (CollUtil.isEmpty(paramMap) || entityClass == null) {
            return false;
        }
        if (ReflectUtil.getField(entityClass, "workspaceId") != null) {
            return false;
        }
        return paramMap.keySet().removeIf(key -> StrUtil.equalsIgnoreCase("workspaceId", resolveFilterField(key)));
    }

    static Entity buildWhere(Map<String, String> paramMap, Function<String, String> fieldWrapper) {
        Entity where = Entity.create();
        List<String> ignoreField = new ArrayList<>(10);
        // 查询条件
        for (Map.Entry<String, String> stringStringEntry : paramMap.entrySet()) {
            String rawKey = stringStringEntry.getKey();
            String value = stringStringEntry.getValue();
            if (StrUtil.isEmpty(value)) {
                continue;
            }
            String key = StrUtil.removeAll(rawKey, "%");
            // 请求参数名会被当作数据库字段名使用，必须先校验为合法标识符，避免被拼接为 SQL 片段；
            // 注意 :in 后缀要在校验前剥离，否则 workspaceId:in 这类集合过滤会被误判为非法字段而静默丢弃
            String filterField = resolveFilterField(rawKey);
            if (filterField == null) {
                log.warn("ignore invalid query field name: {}", rawKey);
                continue;
            }
            String timeKey = StrUtil.removeAny(key, "[0]", "[1]");
            if (!StrUtil.equals(key, timeKey) && !StrUtil.containsIgnoreCase(key, "time")) {
                // [0]/[1] 只属于时间范围过滤协议；非时间字段带该后缀会生成非法列名（如 `foo[0]`）导致 500
                log.warn("ignore non-time range filter field: {}", rawKey);
                continue;
            }
            String wrapField = fieldWrapper.apply(key);
            if (StrUtil.endWith(key, ":in")) {
                where.set(fieldWrapper.apply(filterField), StrUtil.split(value, StrUtil.COMMA));
            } else if (StrUtil.startWith(rawKey, "%") && StrUtil.endWith(rawKey, "%")) {
                where.set(wrapField, new Condition(wrapField, "like", "%" + value + "%"));
            } else if (StrUtil.endWith(rawKey, "%")) {
                where.set(wrapField, new Condition(wrapField, "like", value + "%"));
            } else if (StrUtil.startWith(rawKey, "%")) {
                where.set(wrapField, new Condition(wrapField, "like", "%" + value));
            } else if (StrUtil.containsIgnoreCase(key, "time") && StrUtil.contains(value, "~")) {
                // 时间筛选
                String[] val = StrUtil.splitToArray(value, "~");
                if (val.length == 2) {
                    DateTime startDateTime = DateUtil.parse(val[0], DatePattern.NORM_DATETIME_FORMAT);
                    where.set(wrapField, new Condition(wrapField, ">=", startDateTime.getTime()));

                    DateTime endDateTime = DateUtil.parse(val[1], DatePattern.NORM_DATETIME_FORMAT);
                    if (startDateTime.equals(endDateTime)) {
                        endDateTime = DateUtil.endOfDay(endDateTime);
                    }
                    // 防止字段重复
                    where.set(wrapField + " ", new Condition(wrapField, "<=", endDateTime.getTime()));
                }
            } else if (StrUtil.containsIgnoreCase(key, "time")) {
                // 时间筛选
                if (ignoreField.contains(timeKey)) {
                    continue;
                }
                String timeWrapField = fieldWrapper.apply(timeKey);
                String startTime = paramMap.get(timeKey + "[0]");
                String endTime = paramMap.get(timeKey + "[1]");
                if (StrUtil.isAllNotEmpty(startTime, endTime)) {
                    DateTime startDateTime = DateUtil.parse(startTime, DatePattern.NORM_DATETIME_FORMAT);
                    where.set(timeWrapField, new Condition(timeWrapField, ">=", startDateTime.getTime()));

                    DateTime endDateTime = DateUtil.parse(endTime, DatePattern.NORM_DATETIME_FORMAT);
                    if (startDateTime.equals(endDateTime)) {
                        endDateTime = DateUtil.endOfDay(endDateTime);
                    }
                    // 防止字段重复
                    where.set(timeWrapField + " ", new Condition(timeWrapField, "<=", endDateTime.getTime()));
                }
                ignoreField.add(timeKey);
            } else {
                // 使用 Condition 绑定查询值，避免值被 Hutool 解析为条件表达式
                where.set(wrapField, new Condition(wrapField, "=", value));
            }
        }
        return where;
    }

    /**
     * 解析过滤参数名对应的数据库字段名
     * <p>
     * 支持 {@code %field%} 模糊查询、{@code field:in} 集合查询、{@code field[0]/field[1]} 时间范围；
     * 先剥离这些后缀再校验字段名，避免 {@code workspaceId:in} 被误判为非法字段而丢弃。
     *
     * @param rawKey 原始请求参数名
     * @return 合法字段名；非法返回 null
     */
    static String resolveFilterField(String rawKey) {
        if (StrUtil.isEmpty(rawKey)) {
            return null;
        }
        String field = StrUtil.removeAll(rawKey, "%");
        if (StrUtil.endWith(field, ":in")) {
            field = StrUtil.removeSuffix(field, ":in");
        }
        field = StrUtil.removeAny(field, "[0]", "[1]");
        return isSafeFieldName(field) ? field : null;
    }

    /**
     * 是否为合法的数据库字段名（仅允许字母、数字、下划线）
     *
     * @param fieldName 字段名
     * @return true 合法
     */
    private static boolean isSafeFieldName(String fieldName) {
        return StrUtil.isNotEmpty(fieldName) && SAFE_FIELD_PATTERN.matcher(fieldName).matches();
    }

    public PageResultDto<T> listPage(Entity where, Page page, boolean fill) {
        if (ArrayUtil.isEmpty(page.getOrders())) {
            page.addOrder(this.defaultOrders());
        }
        return this.listPageDb(where, page, fill);
    }

    public Order[] defaultOrders() {
        return DEFAULT_ORDERS;
    }

    /**
     * 多个 id 查询数据
     *
     * @param ids ids
     * @return list
     */
    public List<T> listById(Collection<String> ids) {
        return this.listById(ids, null);
    }

    /**
     * 多个 id 查询数据
     *
     * @param ids ids
     * @return list
     */
    public List<T> listById(Collection<String> ids, boolean fill) {
        return this.listById(ids, null, fill);
    }

    /**
     * 多个 id 查询数据
     *
     * @param ids ids
     * @return list
     */
    public List<T> listById(Collection<String> ids, Consumer<Entity> consumer) {
        return this.listById(ids, consumer, true);
    }

    /**
     * 多个 id 查询数据
     *
     * @param ids ids
     * @return list
     */
    public List<T> listById(Collection<String> ids, Consumer<Entity> consumer, boolean fill) {
        if (CollUtil.isEmpty(ids)) {
            return null;
        }
        Entity entity = Entity.create();
        entity.set(ID_STR, ids);
        if (consumer != null) {
            consumer.accept(entity);
        }
        List<Entity> entities = super.queryList(entity);
        return this.entityToBeanList(entities, fill);
    }

    /**
     * 执行清理
     */
    private void executeClear() {
        int h2DbLogStorageCount = extConfig.getLogStorageCount();
        if (h2DbLogStorageCount <= 0) {
            return;
        }
        this.executeClearImpl(h2DbLogStorageCount);
    }

    /**
     * 清理分发实现
     *
     * @param h2DbLogStorageCount 保留数量
     */
    protected void executeClearImpl(int h2DbLogStorageCount) {
        String[] strings = this.clearTimeColumns();
        for (String timeColumn : strings) {
            this.autoClear(timeColumn, h2DbLogStorageCount, time -> {
                Entity entity = Entity.create(super.getTableName());
                entity.set(timeColumn, "< " + time);
                int count = super.del(entity);
                if (count > 0) {
                    log.debug(I18nMessageUtil.get("i18n.cleaned_data.0e9d"), super.getTableName(), count);
                }
            });
        }
    }

    /**
     * 安装时间自动清理数据对字段
     *
     * @return 数组
     */
    protected String[] clearTimeColumns() {
        return new String[]{};
    }

    /**
     * 自动清理数据接口
     *
     * @param timeColumn 时间字段
     * @param maxCount   最大数量
     * @param consumer   查询出超过范围的时间回调
     */
    protected void autoClear(String timeColumn, int maxCount, Consumer<Long> consumer) {
        if (maxCount <= 0) {
            return;
        }
        ThreadUtil.execute(() -> {
            long timeValue = this.getLastTimeValue(timeColumn, maxCount, null);
            if (timeValue <= 0) {
                return;
            }
            consumer.accept(timeValue);
        });
    }

    /**
     * 查询指定字段降序 指定条数对最后一个值
     *
     * @param timeColumn 时间字段
     * @param maxCount   最大数量
     * @param whereCon   添加查询条件回调
     * @return 时间
     */
    protected long getLastTimeValue(String timeColumn, int maxCount, Consumer<Entity> whereCon) {
        Entity entity = Entity.create(super.getTableName());
        if (whereCon != null) {
            // 条件
            whereCon.accept(entity);
        }
        Page page = new Page(maxCount, 1);
        page.addOrder(new Order(timeColumn, Direction.DESC));
        PageResultDto<T> pageResult;
        try {
            pageResult = this.listPage(entity, page);
        } catch (java.lang.IllegalStateException illegalStateException) {
            return 0L;
        } catch (Exception e) {
            log.error(I18nMessageUtil.get("i18n.query_data_error.45e7"), e);
            return 0L;
        }
        if (pageResult.isEmpty()) {
            return 0L;
        }
        T entity1 = pageResult.get(0);
        Object fieldValue = ReflectUtil.getFieldValue(entity1, timeColumn);
        return Convert.toLong(fieldValue, 0L);
    }

    /**
     * 自动清理数据接口
     *
     * @param timeClo   时间字段
     * @param maxCount  最大数量
     * @param predicate 查询出超过范围的时间,回调
     */
    protected void autoLoopClear(String timeClo, int maxCount, Consumer<Entity> whereCon, Predicate<T> predicate) {
        if (maxCount <= 0) {
            return;
        }
        ThreadUtil.execute(() -> {
            Entity entity = Entity.create(super.getTableName());
            long timeValue = this.getLastTimeValue(timeClo, maxCount, whereCon);
            if (timeValue <= 0) {
                return;
            }
            if (whereCon != null) {
                // 条件
                whereCon.accept(entity);
            }
            entity.set(timeClo, "< " + timeValue);
            while (true) {
                Page page = new Page(1, 50);
                page.addOrder(new Order(timeClo, Direction.DESC));
                PageResultDto<T> pageResult = this.listPage(entity, page);
                if (pageResult.isEmpty()) {
                    return;
                }
//                pageResult.each(consumer);
                List<String> ids = pageResult.getResult().stream().filter(predicate).map(BaseDbModel::getId).collect(Collectors.toList());
                this.delByKey(ids, null);
            }
        });
    }

    /**
     * 根据 节点和数据ID查询数据
     *
     * @param nodeId 节点ID
     * @param dataId 数据ID
     * @return data
     */
    public T getData(String nodeId, String dataId) {
        return this.getByKey(dataId);
    }
}
