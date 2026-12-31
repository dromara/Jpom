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
import cn.hutool.core.lang.RegexPool;
import cn.hutool.core.lang.Validator;
import cn.hutool.core.util.EnumUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.db.Entity;
import cn.hutool.db.sql.Condition;
import cn.keepbx.jpom.IJsonMessage;
import cn.keepbx.jpom.model.JsonMessage;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSON;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.common.validator.ValidatorItem;
import org.dromara.jpom.common.validator.ValidatorRule;
import org.dromara.jpom.dialect.DialectUtil;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.model.data.MonitorModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.monitor.MonitorCheckResult;
import org.dromara.jpom.monitor.MonitorChecker;
import org.dromara.jpom.monitor.MonitorCheckerRegistry;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.service.dblog.DbMonitorNotifyLogService;
import org.dromara.jpom.service.monitor.MonitorService;
import org.dromara.jpom.service.node.ProjectInfoCacheService;
import org.dromara.jpom.service.user.UserService;
import org.springframework.http.MediaType;
import org.springframework.util.Assert;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 监控列表
 *
 * @author bwcx_jzy
 * @since 2019/6/15
 */
@RestController
@RequestMapping(value = "/monitor")
@Feature(cls = ClassFeature.MONITOR)
public class MonitorListController extends BaseServerController {

    private static final int TEST_RATE_LIMIT_PER_MINUTE = 30;
    private static final long TEST_RATE_WINDOW_MILLIS = TimeUnit.MINUTES.toMillis(1);

    private final MonitorService monitorService;
    private final DbMonitorNotifyLogService dbMonitorNotifyLogService;
    private final UserService userService;
    private final ProjectInfoCacheService projectInfoCacheService;
    private final MonitorCheckerRegistry monitorCheckerRegistry;
    private final Map<String, TestRateWindow> testRateWindows = new ConcurrentHashMap<>();

    public MonitorListController(MonitorService monitorService,
                                 DbMonitorNotifyLogService dbMonitorNotifyLogService,
                                 UserService userService,
                                 ProjectInfoCacheService projectInfoCacheService,
                                 MonitorCheckerRegistry monitorCheckerRegistry) {
        this.monitorService = monitorService;
        this.dbMonitorNotifyLogService = dbMonitorNotifyLogService;
        this.userService = userService;
        this.projectInfoCacheService = projectInfoCacheService;
        this.monitorCheckerRegistry = monitorCheckerRegistry;
    }

    /**
     * 展示监控列表
     *
     * @return json
     */
    @RequestMapping(value = "getMonitorList", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<PageResultDto<MonitorModel>> getMonitorList(HttpServletRequest request) {
        PageResultDto<MonitorModel> pageResultDto = monitorService.listPageByMonitorType(request);
        List<MonitorModel> result = pageResultDto.getResult();
        if (result != null) {
            for (MonitorModel monitorModel : result) {
                if (StrUtil.isBlank(monitorModel.getMonitorType())) {
                    // 老数据没有类型字段，按项目监控返回
                    monitorModel.setMonitorType(MonitorModel.MonitorType.project.name());
                }
            }
        }
        return JsonMessage.success("", pageResultDto);
    }

    /**
     * 删除列表
     *
     * @param id id
     * @return json
     */
    @RequestMapping(value = "deleteMonitor", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.DEL)
    public IJsonMessage<Object> deleteMonitor(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.delete_failure.acf0") String id, HttpServletRequest request) {
        //

        int delByKey = monitorService.delByKey(id, request);
        if (delByKey > 0) {
            // 删除日志
            dbMonitorNotifyLogService.delByWorkspace(request, entity -> entity.set("monitorId", id));
        }
        return JsonMessage.success(I18nMessageUtil.get("i18n.delete_success.0007"));
    }


    /**
     * 增加或修改监控
     *
     * @param id         id
     * @param name       name
     * @param notifyUser user
     * @return json
     */
    @RequestMapping(value = "updateMonitor", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EDIT)
    public IJsonMessage<Object> updateMonitor(String id,
                                              @ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.monitor_name_cannot_be_empty.514a") String name,
                                              @ValidatorItem(msg = "i18n.configure_monitoring_interval.9741") String execCron,
                                              String notifyUser, String webhook,
                                              String useLanguage,
                                              Integer silenceTime,
                                              String silenceUnit,
                                              String monitorType,
                                              String targets,
                                              HttpServletRequest request) {
        String status = getParameter("status");
        String autoRestart = getParameter("autoRestart");
        MonitorModel.MonitorType type = MonitorModel.MonitorType.of(monitorType);

        JSONArray jsonArray = JSONArray.parseArray(notifyUser);
        List<String> notifyUserList = jsonArray == null ? null : jsonArray.toJavaList(String.class);
        if (CollUtil.isNotEmpty(notifyUserList)) {
            for (String userId : notifyUserList) {
                Assert.state(userService.exists(new UserModel(userId)), I18nMessageUtil.get("i18n.no_user_specified.6650") + userId);
            }
        }
        List<MonitorModel.NodeProject> nodeProjects = null;
        List<MonitorModel.MonitorTarget> monitorTargets = null;
        if (type == MonitorModel.MonitorType.project) {
            String projects = getParameter("projects");
            JSONArray projectsArray = JSONArray.parseArray(projects);
            nodeProjects = projectsArray == null ? null : projectsArray.toJavaList(MonitorModel.NodeProject.class);
            Assert.notEmpty(nodeProjects, I18nMessageUtil.get("i18n.at_least_one_node_required.a290"));
            for (MonitorModel.NodeProject nodeProject : nodeProjects) {
                Assert.notEmpty(nodeProject.getProjects(), I18nMessageUtil.get("i18n.at_least_one_project_required.2bbd"));
                for (String project : nodeProject.getProjects()) {
                    boolean exists = projectInfoCacheService.exists(nodeProject.getNode(), project);
                    Assert.state(exists, I18nMessageUtil.get("i18n.no_project_specified.0076") + project);
                }
            }
        } else {
            try {
                monitorTargets = JSONArray.parseArray(targets, MonitorModel.MonitorTarget.class);
            } catch (Exception e) {
                throw new IllegalArgumentException(I18nMessageUtil.get("i18n.monitor_target_format_invalid.c81a"));
            }
            Assert.notEmpty(monitorTargets, I18nMessageUtil.get("i18n.monitor_targets_required.82c9"));
        }
        //
        // 设置参数
        if (StrUtil.isNotEmpty(webhook)) {
            Validator.validateMatchRegex(RegexPool.URL_HTTP, webhook, I18nMessageUtil.get("i18n.invalid_webhooks_address.d836"));
        }
        Assert.state(CollUtil.isNotEmpty(notifyUserList) || StrUtil.isNotEmpty(webhook), I18nMessageUtil.get("i18n.alarm_contact_or_webhook_required.6c24"));

        boolean start = "on".equalsIgnoreCase(status);
        MonitorModel monitorModel;
        if (StrUtil.isEmpty(id)) {
            // 新增监控：绑定当前请求工作空间，后续校验与检测均按该工作空间隔离
            monitorModel = new MonitorModel();
            monitorModel.setWorkspaceId(monitorService.getCheckUserWorkspace(request));
        } else {
            // 编辑监控：按当前工作空间校验归属，沿用数据已有的 workspaceId，避免被请求头改写
            monitorModel = monitorService.getByKey(id, request);
            Assert.notNull(monitorModel, I18nMessageUtil.get("i18n.no_corresponding_data.4703"));
        }
        if (start && StrUtil.isNotEmpty(execCron) && !monitorModel.status(monitorModel.getExecCron())) {
            // 已有定时的监控重新开启 = 恢复定时自动重启，需要执行权限
            BaseServerController.checkWorkspaceMethod(request, null, MethodFeature.EXECUTE,
                I18nMessageUtil.get("i18n.scheduled_execution_requires_execute_permission.7d44"));
        }
        monitorModel.setAutoRestart("on".equalsIgnoreCase(autoRestart));
        // 监控定时执行同样属于「让它自己跑」：表达式变更要求执行权限
        this.requireExecuteForScheduledExecution(request, execCron, monitorModel.getExecCron());
        monitorModel.setExecCron(this.checkCron(execCron));
        monitorModel.setMonitorType(type.name());
        if (type == MonitorModel.MonitorType.project) {
            monitorModel.projects(nodeProjects);
            monitorModel.targets(null);
        } else {
            monitorModel.projects(null);
            monitorModel.targets(monitorTargets);
            // 类型化目标校验：不合法配置直接拒绝保存
            monitorCheckerRegistry.get(type).validate(monitorModel);
        }
        monitorModel.setStatus(start);
        monitorModel.setWebhook(webhook);
        monitorModel.setUseLanguage(useLanguage);
        monitorModel.notifyUser(notifyUserList);
        monitorModel.setName(name);
        Integer silenceTime1 = ObjectUtil.defaultIfNull(silenceTime, 0);
        Assert.state(silenceTime1 >= 0, I18nMessageUtil.get("i18n.min_silence_duration.b87f"));
        monitorModel.setSilenceTime(silenceTime1);
        TimeUnit timeUnit = EnumUtil.fromString(TimeUnit.class, silenceUnit, TimeUnit.MINUTES);
        monitorModel.setSilenceUnit(timeUnit.name());

        if (StrUtil.isEmpty(id)) {
            //添加监控
            monitorService.insert(monitorModel);
            return JsonMessage.success(I18nMessageUtil.get("i18n.addition_succeeded.3fda"));
        }

        monitorService.updateById(monitorModel, request);
        // 通用更新会忽略 null 字段，切换类型后需显式清空另一侧字段
        String clearField = type == MonitorModel.MonitorType.project ? "targets" : "projects";
        this.clearMonitorField(monitorModel.getId(), monitorService.getCheckUserWorkspace(request), clearField);
        return JsonMessage.success(I18nMessageUtil.get("i18n.modify_success.69be"));
    }

    /**
     * 清空监控的指定字段
     *
     * @param id          监控 id
     * @param workspaceId 工作空间 id
     * @param fieldName   字段名
     */
    private void clearMonitorField(String id, String workspaceId, String fieldName) {
        Entity update = Entity.create();
        update.set(DialectUtil.wrapField(fieldName), null);
        Entity where = Entity.create();
        String idField = DialectUtil.wrapField("id");
        where.set(idField, new Condition(idField, "=", id));
        String workspaceField = DialectUtil.wrapField("workspaceId");
        where.set(workspaceField, new Condition(workspaceField, "=", workspaceId));
        monitorService.update(update, where);
    }

    /**
     * 立即检测单个监控目标（不落库、不改告警状态、不写检测历史）
     *
     * @param monitorType 监控类型
     * @param target      单个目标 JSON
     * @param request     请求
     * @return 检测结果
     */
    @RequestMapping(value = "testMonitorTarget", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EDIT)
    public IJsonMessage<Map<String, Object>> testMonitorTarget(String monitorType,
                                                               String target,
                                                               HttpServletRequest request) {
        MonitorModel.MonitorType type = MonitorModel.MonitorType.of(monitorType);
        if (type == MonitorModel.MonitorType.project) {
            return JsonMessage.fail(I18nMessageUtil.get("i18n.monitor_detect_not_supported.2881"));
        }
        String workspaceId = monitorService.getCheckUserWorkspace(request);
        if (!this.tryAcquireTestRate(workspaceId)) {
            return JsonMessage.fail(I18nMessageUtil.get("i18n.monitor_detect_too_frequent.68db"));
        }
        MonitorModel.MonitorTarget monitorTarget;
        try {
            monitorTarget = JSON.parseObject(target, MonitorModel.MonitorTarget.class);
        } catch (Exception e) {
            return JsonMessage.fail(I18nMessageUtil.get("i18n.monitor_target_format_invalid.c81a"));
        }
        if (monitorTarget == null) {
            return JsonMessage.fail(I18nMessageUtil.get("i18n.monitor_target_format_invalid.c81a"));
        }
        MonitorModel monitorModel = new MonitorModel();
        monitorModel.setWorkspaceId(workspaceId);
        monitorModel.setMonitorType(type.name());
        monitorModel.targets(Collections.singletonList(monitorTarget));
        MonitorChecker checker = monitorCheckerRegistry.get(type);
        checker.validate(monitorModel);
        List<MonitorCheckResult> results = checker.check(monitorModel);
        if (CollUtil.isEmpty(results)) {
            return JsonMessage.fail(I18nMessageUtil.get("i18n.monitor_detect_failed.186d"));
        }
        MonitorCheckResult result = results.get(0);
        Map<String, Object> data = new HashMap<>(8);
        data.put("targetKey", result.getTargetKey());
        data.put("targetName", result.getTargetName());
        data.put("ok", result.isOk());
        data.put("title", result.getTitle());
        data.put("content", result.getContent());
        data.put("metrics", result.getMetrics());
        return JsonMessage.success("", data);
    }

    /**
     * 立即检测按工作空间限频（30 次/分钟）
     *
     * @param workspaceId 工作空间 ID
     * @return true 允许本次检测
     */
    private boolean tryAcquireTestRate(String workspaceId) {
        TestRateWindow window = testRateWindows.computeIfAbsent(workspaceId, key -> new TestRateWindow());
        synchronized (window) {
            long now = System.currentTimeMillis();
            if (now - window.startTime >= TEST_RATE_WINDOW_MILLIS) {
                window.startTime = now;
                window.count = 0;
            }
            if (window.count >= TEST_RATE_LIMIT_PER_MINUTE) {
                return false;
            }
            window.count++;
            return true;
        }
    }

    private static class TestRateWindow {
        private long startTime;
        private int count;
    }
}
