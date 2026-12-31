/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.monitor;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.exceptions.ExceptionUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.keepbx.jpom.plugins.IPlugin;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.common.i18n.I18nThreadUtil;
import org.dromara.jpom.model.data.MonitorModel;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.log.MonitorNotifyLog;
import org.dromara.jpom.model.node.ProjectInfoCacheModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.plugin.PluginFactory;
import org.dromara.jpom.service.dblog.DbMonitorNotifyLogService;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.node.ProjectInfoCacheService;
import org.dromara.jpom.service.user.UserService;
import org.dromara.jpom.webhook.DefaultWebhookPluginImpl;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 监控通知发送器
 *
 * @author bwcx_jzy
 * @since 2026/12/31
 */
@Slf4j
@Component
public class MonitorNotifySender {

    private final DbMonitorNotifyLogService dbMonitorNotifyLogService;
    private final UserService userService;
    private final ProjectInfoCacheService projectInfoCacheService;
    private final NodeService nodeService;

    public MonitorNotifySender(DbMonitorNotifyLogService dbMonitorNotifyLogService,
                               UserService userService,
                               ProjectInfoCacheService projectInfoCacheService,
                               NodeService nodeService) {
        this.dbMonitorNotifyLogService = dbMonitorNotifyLogService;
        this.userService = userService;
        this.projectInfoCacheService = projectInfoCacheService;
        this.nodeService = nodeService;
    }

    /**
     * 发送通知并记录日志
     *
     * @param model   监控模型
     * @param result  检测结果
     * @param title   通知标题
     * @param content 通知内容
     * @param pre     上一次通知日志
     */
    public void send(MonitorModel model, MonitorCheckResult result, String title, String content, MonitorNotifyLog pre) {
        if (StrUtil.isEmpty(title)) {
            return;
        }
        ProjectInfoCacheModel projectInfoCacheModel = null;
        String workspaceId;
        String projectName;
        if (model.monitorType() == MonitorModel.MonitorType.project) {
            if (StrUtil.isNotEmpty(result.getNodeId()) && StrUtil.isNotEmpty(result.getProjectId())) {
                projectInfoCacheModel = projectInfoCacheService.getData(result.getNodeId(), result.getProjectId());
            }
            if (projectInfoCacheModel != null) {
                workspaceId = projectInfoCacheModel.getWorkspaceId();
                projectName = projectInfoCacheModel.getName();
            } else {
                workspaceId = model.getWorkspaceId();
                projectName = result.getTargetName();
            }
        } else {
            workspaceId = model.getWorkspaceId();
            projectName = result.getTargetName();
        }
        if (StrUtil.isEmpty(workspaceId) && pre != null) {
            workspaceId = pre.getWorkspaceId();
        }
        MonitorNotifyLog baseLog = new MonitorNotifyLog();
        baseLog.setStatus(result.isOk());
        baseLog.setTitle(title);
        baseLog.setContent(content);
        baseLog.setCreateTime(System.currentTimeMillis());
        baseLog.setNodeId(result.getNodeId());
        baseLog.setProjectId(result.getProjectId());
        baseLog.setMonitorId(model.getId());
        baseLog.setMonitorType(model.monitorType().name());
        baseLog.setTargetKey(result.getTargetKey());
        baseLog.setTargetName(result.getTargetName());
        baseLog.setWorkspaceId(workspaceId);
        //
        List<String> notify = ObjectUtil.defaultIfNull(model.notifyUser(), Collections.emptyList());
        notify.forEach(notifyUser -> this.sendNotifyMsgToUser(baseLog, notifyUser));
        this.sendNotifyMsgToWebhook(baseLog, model, result, projectName, model.getWebhook());
    }

    private MonitorNotifyLog copyLog(MonitorNotifyLog source) {
        return BeanUtil.copyProperties(source, MonitorNotifyLog.class);
    }

    private void sendNotifyMsgToWebhook(MonitorNotifyLog baseLog, MonitorModel model, MonitorCheckResult result, String projectName, String webhook) {
        if (StrUtil.isEmpty(webhook)) {
            return;
        }
        IPlugin plugin = PluginFactory.getPlugin("webhook");
        Map<String, Object> map = new HashMap<>(12);
        map.put("JPOM_WEBHOOK_EVENT", DefaultWebhookPluginImpl.WebhookEvent.MONITOR);
        map.put("monitorId", model.getId());
        map.put("monitorName", model.getName());
        map.put("nodeId", baseLog.getNodeId());
        NodeModel nodeModel = StrUtil.isEmpty(baseLog.getNodeId()) ? null : nodeService.getByKey(baseLog.getNodeId());
        map.put("nodeName", nodeModel == null ? StrUtil.EMPTY : nodeModel.getName());
        map.put("runStatus", baseLog.getStatus());
        map.put("projectId", baseLog.getProjectId());
        map.put("projectName", projectName);
        map.put("title", baseLog.getTitle());
        map.put("content", baseLog.getContent());
        map.put("monitorType", model.monitorType().name());
        map.put("targetName", result.getTargetName());
        //
        MonitorNotifyLog webhookLog = this.copyLog(baseLog);
        webhookLog.setId(IdUtil.fastSimpleUUID());
        webhookLog.setNotifyStyle(MonitorModel.NotifyType.webhook.getCode());
        webhookLog.setNotifyObject(webhook);
        dbMonitorNotifyLogService.insert(webhookLog);
        String logId = webhookLog.getId();
        I18nThreadUtil.execute(() -> {
            try {
                plugin.execute(webhook, map);
                dbMonitorNotifyLogService.updateStatus(logId, true, null);
            } catch (Exception e) {
                log.error(I18nMessageUtil.get("i18n.webhooks_invocation_error.9792"), e);
                dbMonitorNotifyLogService.updateStatus(logId, false, ExceptionUtil.stacktraceToString(e));
            }
        });
    }

    private void sendNotifyMsgToUser(MonitorNotifyLog baseLog, String notifyUser) {
        UserModel item = userService.getByKey(notifyUser);
        boolean success = false;
        if (item != null) {
            String email = item.getEmail();
            if (StrUtil.isNotEmpty(email)) {
                this.sendToChannel(baseLog, new MonitorModel.Notify(MonitorModel.NotifyType.mail, email));
                success = true;
            }
            String dingDing = item.getDingDing();
            if (StrUtil.isNotEmpty(dingDing)) {
                this.sendToChannel(baseLog, new MonitorModel.Notify(MonitorModel.NotifyType.dingding, dingDing));
                success = true;
            }
            String workWx = item.getWorkWx();
            if (StrUtil.isNotEmpty(workWx)) {
                this.sendToChannel(baseLog, new MonitorModel.Notify(MonitorModel.NotifyType.workWx, workWx));
                success = true;
            }
            String feishu = item.getFeishu();
            if (StrUtil.isNotEmpty(feishu)) {
                this.sendToChannel(baseLog, new MonitorModel.Notify(MonitorModel.NotifyType.feishu, feishu));
                success = true;
            }
        }
        if (success) {
            return;
        }
        MonitorNotifyLog failLog = this.copyLog(baseLog);
        failLog.setId(IdUtil.fastSimpleUUID());
        failLog.setNotifyObject(I18nMessageUtil.get("i18n.alert_contact_exception.2cec"));
        failLog.setNotifyStyle(MonitorModel.NotifyType.mail.getCode());
        failLog.setNotifyStatus(false);
        String userNotFound = I18nMessageUtil.get("i18n.contact_does_not_exist.3369");
        String notifyError = I18nMessageUtil.get("i18n.alert_contact_exception_message.1072") + (item == null ? userNotFound : "");
        failLog.setNotifyError(notifyError);
        dbMonitorNotifyLogService.insert(failLog);
    }

    private void sendToChannel(MonitorNotifyLog baseLog, MonitorModel.Notify notify) {
        MonitorNotifyLog channelLog = this.copyLog(baseLog);
        channelLog.setId(IdUtil.fastSimpleUUID());
        channelLog.setNotifyStyle(notify.getStyle());
        channelLog.setNotifyObject(notify.getValue());
        dbMonitorNotifyLogService.insert(channelLog);
        this.send(notify, channelLog.getId(), channelLog.getTitle(), channelLog.getContent());
    }

    private void send(MonitorModel.Notify notify, String logId, String title, String context) {
        // 异常发送
        I18nThreadUtil.execute(() -> {
            try {
                NotifyUtil.send(notify, title, context);
                dbMonitorNotifyLogService.updateStatus(logId, true, null);
            } catch (Exception e) {
                log.error(I18nMessageUtil.get("i18n.send_alert_notification_exception.6788"), e);
                dbMonitorNotifyLogService.updateStatus(logId, false, ExceptionUtil.stacktraceToString(e));
            }
        });
    }
}
