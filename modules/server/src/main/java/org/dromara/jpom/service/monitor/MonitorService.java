/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.monitor;

import cn.keepbx.jpom.cron.ICron;
import cn.hutool.core.util.StrUtil;
import cn.hutool.db.Entity;
import cn.hutool.db.Page;
import cn.hutool.db.sql.Condition;
import cn.hutool.db.sql.ConditionGroup;
import cn.hutool.db.sql.Direction;
import cn.hutool.db.sql.LogicalOperator;
import cn.hutool.db.sql.Order;
import cn.hutool.extra.servlet.JakartaServletUtil;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.cron.CronUtils;
import org.dromara.jpom.dialect.DialectUtil;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.model.data.MonitorModel;
import org.dromara.jpom.monitor.MonitorItem;
import org.dromara.jpom.service.h2db.BaseWorkspaceService;
import org.dromara.jpom.util.StringUtil;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 监控管理Service
 *
 * @author Arno
 */
@Service
@Slf4j
public class MonitorService extends BaseWorkspaceService<MonitorModel> implements ICron<MonitorModel> {

    private static final Pattern ORDER_FIELD_PATTERN = Pattern.compile("[A-Za-z0-9_]+");

    /**
     * 监控列表允许的筛选字段（请求参数名会作为数据库列名，必须先校验）
     */
    private static final Set<String> FILTER_FIELDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
        "id", "workspaceId", "name", "monitorType", "status", "autoRestart", "alarm", "execCron",
        "lastCheckResult", "modifyUser"
    )));

    /**
     * 布尔筛选字段（表中为 TINYINT，前端传 1/0）
     */
    private static final Set<String> BOOLEAN_FILTER_FIELDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
        "status", "autoRestart", "alarm"
    )));

    @Override
    public int insert(MonitorModel monitorModel) {
        int count = super.insert(monitorModel);
        this.checkCron(monitorModel);
        return count;
    }

    @Override
    public int delByKey(String keyValue, HttpServletRequest request) {
        int i = super.delByKey(keyValue, request);
        if (i > 0) {
            String taskId = "monitor:" + keyValue;
            CronUtils.remove(taskId);
        }
        return i;
    }

    @Override
    public int updateById(MonitorModel info, HttpServletRequest request) {
        int update = super.updateById(info, request);
        if (update > 0) {
            this.checkCron(info);
        }
        return update;
    }

    @Override
    public List<MonitorModel> queryStartingList() {
        // 关闭监听
        MonitorModel monitorModel = new MonitorModel();
        monitorModel.setStatus(true);
        return super.listByBean(monitorModel);
    }

    /**
     * 检查定时任务 状态
     *
     * @param monitorModel 监控信息
     */
    @Override
    public boolean checkCron(MonitorModel monitorModel) {
        String id = monitorModel.getId();
        String taskId = "monitor:" + id;
        String autoExecCron = monitorModel.getExecCron();
        autoExecCron = StringUtil.parseCron(autoExecCron);
        if (!monitorModel.status(autoExecCron)) {
            CronUtils.remove(taskId);
            return false;
        }
        log.debug("start monitor cron {} {} {}", id, monitorModel.getName(), autoExecCron);
        CronUtils.upsert(taskId, autoExecCron, new MonitorItem(id));
        return true;
    }

    /**
     * 设置报警状态
     *
     * @param id    监控id
     * @param alarm 状态
     */
    public void setAlarm(String id, boolean alarm) {
        MonitorModel monitorModel = new MonitorModel();
        monitorModel.setId(id);
        monitorModel.setAlarm(alarm);
        super.updateById(monitorModel);
    }

    /**
     * 更新最近一次检测结果与报警状态
     *
     * @param id              监控id
     * @param alarm           是否报警
     * @param lastCheckTime   最近一次检测时间
     * @param lastCheckResult 最近一次检测结果摘要
     */
    public void updateCheckResult(String id, boolean alarm, Long lastCheckTime, String lastCheckResult) {
        MonitorModel monitorModel = new MonitorModel();
        monitorModel.setId(id);
        monitorModel.setAlarm(alarm);
        monitorModel.setLastCheckTime(lastCheckTime);
        monitorModel.setLastCheckResult(lastCheckResult);
        super.updateById(monitorModel);
    }

    /**
     * 按监控类型筛选的分页查询
     * <p>
     * 老数据的 monitorType 为空（NULL 或空串），按项目监控处理，筛选 project 时需同时命中三种取值。
     * </p>
     *
     * @param request 请求
     * @return 分页结果
     */
    public PageResultDto<MonitorModel> listPageByMonitorType(HttpServletRequest request) {
        Map<String, String> paramMap = JakartaServletUtil.getParamMap(request);
        String workspaceId = this.getCheckUserWorkspace(request);
        String monitorTypeFilter = null;
        // 监控类型筛选统一由服务端条件处理（兼容 %monitorType%、monitorType:in 等写法，避免绕过）
        Iterator<Map.Entry<String, String>> iterator = paramMap.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, String> entry = iterator.next();
            String key = StrUtil.removeSuffix(StrUtil.removeAll(entry.getKey(), "%"), ":in");
            if (StrUtil.equalsIgnoreCase(key, "monitorType")) {
                if (monitorTypeFilter == null) {
                    monitorTypeFilter = entry.getValue();
                }
                iterator.remove();
            }
        }
        String orderField = paramMap.get("order_field");
        String order = paramMap.get("order");
        Page page = this.parsePage(paramMap);
        // 工作空间隔离：客户端传入的同名字段先剔除，只保留服务端校验后的空间
        putForcedFilter(paramMap, "workspaceId", workspaceId);
        Entity where = buildMonitorWhere(paramMap);
        applyMonitorTypeFilter(where, monitorTypeFilter);
        if (StrUtil.isNotEmpty(orderField)) {
            String field = StrUtil.removeAll(orderField, "%");
            if (ORDER_FIELD_PATTERN.matcher(field).matches()) {
                Direction direction = StrUtil.equalsIgnoreCase(order, "ascend") ? Direction.ASC : Direction.DESC;
                page.addOrder(new Order(DialectUtil.wrapField(field), direction));
            }
        }
        return this.listPage(where, page, true);
    }

    /**
     * 构造监控列表查询条件
     *
     * @param paramMap 请求参数（已移除分页参数并注入工作空间条件）
     * @return 查询条件
     */
    private static Entity buildMonitorWhere(Map<String, String> paramMap) {
        Entity where = Entity.create();
        for (Map.Entry<String, String> entry : paramMap.entrySet()) {
            String rawKey = entry.getKey();
            String value = entry.getValue();
            if (StrUtil.isEmpty(value)) {
                continue;
            }
            String key = StrUtil.removeAll(rawKey, "%");
            if (StrUtil.endWith(key, ":in") || !FILTER_FIELDS.contains(key)) {
                continue;
            }
            String field = DialectUtil.wrapField(key);
            boolean startPct = StrUtil.startWith(rawKey, "%");
            boolean endPct = StrUtil.endWith(rawKey, "%");
            if (startPct && endPct) {
                where.set(field, new Condition(field, "like", "%" + value + "%"));
            } else if (startPct) {
                where.set(field, new Condition(field, "like", "%" + value));
            } else if (endPct) {
                where.set(field, new Condition(field, "like", value + "%"));
            } else if (BOOLEAN_FILTER_FIELDS.contains(key) && ("1".equals(value) || "0".equals(value))) {
                where.set(field, new Condition(field, "=", Integer.valueOf(value)));
            } else {
                where.set(field, new Condition(field, "=", value));
            }
        }
        return where;
    }

    /**
     * 附加监控类型筛选条件：project 需同时命中 project、空串与 NULL（兼容老数据）
     *
     * @param where       查询条件
     * @param monitorType 监控类型名称，空表示不筛选
     */
    public static void applyMonitorTypeFilter(Entity where, String monitorType) {
        if (StrUtil.isBlank(monitorType)) {
            return;
        }
        MonitorModel.MonitorType type = MonitorModel.MonitorType.of(monitorType);
        String field = DialectUtil.wrapField("monitorType");
        if (type != MonitorModel.MonitorType.project) {
            where.set(field, new Condition(field, "=", type.name()));
            return;
        }
        ConditionGroup group = new ConditionGroup();
        Condition projectCondition = new Condition(field, "=", type.name());
        Condition emptyCondition = new Condition(field, "=", "");
        emptyCondition.setLinkOperator(LogicalOperator.OR);
        Condition nullCondition = new Condition(field, "IS", "NULL");
        nullCondition.setPlaceHolder(false);
        nullCondition.setLinkOperator(LogicalOperator.OR);
        group.addConditions(projectCondition, emptyCondition, nullCondition);
        where.set("monitorTypeCondition", group);
    }

    /**
     * 判断是否存在对应节点数据
     *
     * @param nodeId 节点id
     * @return true 存在
     */
    public boolean checkNode(String nodeId) {
        List<MonitorModel> list = list();
        if (list == null || list.isEmpty()) {
            return false;
        }
        for (MonitorModel monitorModel : list) {
            List<MonitorModel.NodeProject> projects = monitorModel.projects();
            if (projects != null) {
                for (MonitorModel.NodeProject project : projects) {
                    if (nodeId.equals(project.getNode())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }


    /*public boolean checkProject(String nodeId, String projectId) {
        List<MonitorModel> list = list();
        if (list == null || list.isEmpty()) {
            return false;
        }
        for (MonitorModel monitorModel : list) {
            List<MonitorModel.NodeProject> projects = monitorModel.projects();
            if (projects != null) {
                for (MonitorModel.NodeProject project : projects) {
                    if (project.getNode().equals(nodeId)) {
                        List<String> projects1 = project.getProjects();
                        if (projects1 != null && projects1.contains(projectId)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }*/
}
