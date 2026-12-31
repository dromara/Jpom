/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.controller.monitor;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.db.Entity;
import cn.hutool.db.Page;
import cn.hutool.db.sql.Condition;
import cn.hutool.db.sql.Direction;
import cn.hutool.db.sql.Order;
import cn.hutool.extra.servlet.JakartaServletUtil;
import cn.keepbx.jpom.IJsonMessage;
import cn.keepbx.jpom.model.JsonMessage;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.dialect.DialectUtil;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.model.log.MonitorCheckLogModel;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.service.dblog.DbMonitorCheckLogService;
import org.dromara.jpom.service.monitor.MonitorService;
import org.springframework.http.MediaType;
import org.springframework.util.Assert;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 监控检测历史
 *
 * @author bwcx_jzy
 * @since 2026/12/31
 */
@RestController
@RequestMapping(value = "/monitor")
@Feature(cls = ClassFeature.MONITOR)
public class MonitorCheckLogController extends BaseServerController {

    private static final int CHART_MAX_POINTS = 1000;
    private static final int CHART_DEFAULT_HOURS = 24;
    private static final int CHART_MAX_HOURS = 168;
    private static final long ONE_HOUR_MILLIS = 3600000L;

    private final DbMonitorCheckLogService dbMonitorCheckLogService;

    public MonitorCheckLogController(DbMonitorCheckLogService dbMonitorCheckLogService) {
        this.dbMonitorCheckLogService = dbMonitorCheckLogService;
    }

    /**
     * 分页查询监控检测历史
     *
     * @param monitorId   监控 id
     * @param monitorType 监控类型（project 需兼容老数据的空值）
     * @param targetKey   目标标识
     * @param status      检测状态 1 正常 0 异常
     * @param startTime   开始时间（毫秒时间戳）
     * @param endTime     结束时间（毫秒时间戳）
     * @param request     请求
     * @return 分页结果
     */
    @RequestMapping(value = "getMonitorCheckLog", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<PageResultDto<MonitorCheckLogModel>> getMonitorCheckLog(String monitorId,
                                                                               String monitorType,
                                                                               String targetKey,
                                                                               Integer status,
                                                                               Long startTime,
                                                                               Long endTime,
                                                                               HttpServletRequest request) {
        String workspaceId = dbMonitorCheckLogService.getCheckUserWorkspace(request);
        Page page = dbMonitorCheckLogService.parsePage(JakartaServletUtil.getParamMap(request));
        page.addOrder(new Order(DialectUtil.wrapField("checkTime"), Direction.DESC));
        Entity where = Entity.create();
        appendEquals(where, "workspaceId", workspaceId);
        appendEquals(where, "monitorId", monitorId);
        appendEquals(where, "targetKey", targetKey);
        if (status != null) {
            appendEquals(where, "status", status);
        }
        String checkTimeField = DialectUtil.wrapField("checkTime");
        if (startTime != null) {
            where.set("checkTimeStart", new Condition(checkTimeField, ">=", startTime));
        }
        if (endTime != null) {
            where.set("checkTimeEnd", new Condition(checkTimeField, "<=", endTime));
        }
        MonitorService.applyMonitorTypeFilter(where, monitorType);
        PageResultDto<MonitorCheckLogModel> pageResult = dbMonitorCheckLogService.listPage(where, page);
        return JsonMessage.success("", pageResult);
    }

    /**
     * 查询监控检测曲线数据（按时间升序，最多 1000 个点）
     *
     * @param monitorId 监控 id
     * @param targetKey 目标标识（可选）
     * @param hours     最近 N 小时（默认 24，最大 168）
     * @param request   请求
     * @return 升序检测记录
     */
    @RequestMapping(value = "getMonitorCheckChart", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<List<MonitorCheckLogModel>> getMonitorCheckChart(String monitorId,
                                                                         String targetKey,
                                                                         Integer hours,
                                                                         HttpServletRequest request) {
        Assert.hasText(monitorId, I18nMessageUtil.get("i18n.monitor_id_required.7f57"));
        String workspaceId = dbMonitorCheckLogService.getCheckUserWorkspace(request);
        int hoursValue = hours == null || hours <= 0 ? CHART_DEFAULT_HOURS : Math.min(hours, CHART_MAX_HOURS);
        long startTime = System.currentTimeMillis() - hoursValue * ONE_HOUR_MILLIS;
        Entity where = Entity.create();
        appendEquals(where, "workspaceId", workspaceId);
        appendEquals(where, "monitorId", monitorId);
        appendEquals(where, "targetKey", targetKey);
        String checkTimeField = DialectUtil.wrapField("checkTime");
        where.set("checkTimeStart", new Condition(checkTimeField, ">=", startTime));
        Page page = new Page(1, CHART_MAX_POINTS);
        page.addOrder(new Order(checkTimeField, Direction.DESC));
        PageResultDto<MonitorCheckLogModel> pageResult = dbMonitorCheckLogService.listPage(where, page);
        List<MonitorCheckLogModel> result = pageResult.getResult();
        if (CollUtil.isEmpty(result)) {
            List<MonitorCheckLogModel> empty = new ArrayList<>();
            return JsonMessage.success("", empty);
        }
        // 先取最近的记录再反转为时间升序
        List<MonitorCheckLogModel> list = new ArrayList<>(result);
        Collections.reverse(list);
        return JsonMessage.success("", list);
    }

    private static void appendEquals(Entity where, String fieldName, Object value) {
        if (value == null) {
            return;
        }
        if (value instanceof String && StrUtil.isBlank((String) value)) {
            return;
        }
        String field = DialectUtil.wrapField(fieldName);
        where.set(field, new Condition(field, "=", value));
    }
}
