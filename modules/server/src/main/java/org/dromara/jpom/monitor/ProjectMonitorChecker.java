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

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.exceptions.ExceptionUtil;
import cn.hutool.core.util.StrUtil;
import cn.keepbx.jpom.model.JsonMessage;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.forward.NodeForward;
import org.dromara.jpom.common.forward.NodeUrl;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.model.data.MonitorModel;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.node.ProjectInfoCacheModel;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.node.ProjectInfoCacheService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 项目监控检查器：节点下的项目存活、副本状态与自动重启
 *
 * @author bwcx_jzy
 * @since 2026/12/31
 */
@Slf4j
@Component
public class ProjectMonitorChecker implements MonitorChecker {

    private final NodeService nodeService;
    private final ProjectInfoCacheService projectInfoCacheService;

    public ProjectMonitorChecker(NodeService nodeService, ProjectInfoCacheService projectInfoCacheService) {
        this.nodeService = nodeService;
        this.projectInfoCacheService = projectInfoCacheService;
    }

    @Override
    public MonitorModel.MonitorType type() {
        return MonitorModel.MonitorType.project;
    }

    @Override
    public void validate(MonitorModel model) {
        List<MonitorModel.NodeProject> nodeProjects = model.projects();
        if (CollUtil.isEmpty(nodeProjects)) {
            throw new IllegalArgumentException(I18nMessageUtil.get("i18n.at_least_one_node_required.a290"));
        }
        // 项目监控的节点、项目存在性由接口层沿用原有校验路径
    }

    @Override
    public List<MonitorCheckResult> check(MonitorModel model) {
        List<MonitorCheckResult> results = new ArrayList<>();
        List<MonitorModel.NodeProject> nodeProjects = model.projects();
        if (CollUtil.isEmpty(nodeProjects)) {
            return results;
        }
        for (MonitorModel.NodeProject nodeProject : nodeProjects) {
            String nodeId = nodeProject.getNode();
            if (StrUtil.isEmpty(nodeId)) {
                continue;
            }
            NodeModel nodeModel = nodeService.getByKey(nodeId);
            if (nodeModel == null) {
                log.error(I18nMessageUtil.get("i18n.monitoring_item_node_not_found.19dc"), model.getName(), nodeId);
                continue;
            }
            List<String> projects = nodeProject.getProjects();
            if (CollUtil.isEmpty(projects)) {
                continue;
            }
            for (String projectId : projects) {
                if (StrUtil.isEmpty(projectId)) {
                    continue;
                }
                results.add(this.checkProject(model, nodeModel, projectId));
            }
        }
        return results;
    }

    private MonitorCheckResult checkProject(MonitorModel model, NodeModel nodeModel, String projectId) {
        ProjectInfoCacheModel cache = projectInfoCacheService.getData(nodeModel.getId(), projectId);
        String targetName = cache != null ? cache.getName() : projectId;
        String projectName = cache != null ? StrUtil.format("{}/{}", cache.getName(), projectId) : projectId;
        MonitorCheckResult result = new MonitorCheckResult();
        String targetKey = nodeModel.getId() + ":" + projectId;
        result.setTargetKey(targetKey);
        result.setTargetName(StrUtil.blankToDefault(targetName, targetKey));
        result.setNodeId(nodeModel.getId());
        result.setProjectId(projectId);
        result.setOk(true);
        try {
            JsonMessage<JSONObject> jsonMessage = NodeForward.request(nodeModel, NodeUrl.Manage_GetProjectStatus, "id", projectId);
            if (jsonMessage.success()) {
                this.handleProjectStatus(model, nodeModel, projectName, projectId, jsonMessage.getData(), result);
            } else {
                String title = StrUtil.format(I18nMessageUtil.get("i18n.node_status_code_abnormal.4d22"), nodeModel.getName(), jsonMessage.getCode());
                this.markAbnormal(result, title, jsonMessage.toString(), nodeModel, projectName);
            }
        } catch (Exception e) {
            log.error(I18nMessageUtil.get("i18n.monitor_node_exception.6ff1"), nodeModel.getName(), e.getMessage());
            String title = StrUtil.format(I18nMessageUtil.get("i18n.node_running_status_abnormal.3160"), nodeModel.getName());
            this.markAbnormal(result, title, e.getMessage(), nodeModel, projectName);
        }
        return result;
    }

    private void markAbnormal(MonitorCheckResult result, String title, String content, NodeModel nodeModel, String projectName) {
        result.setOk(false);
        result.setTitle(title);
        result.setContent(content);
        result.setRecoveryTitle(StrUtil.format(I18nMessageUtil.get("i18n.node_service_resumed_normal_operation.2cbd"), nodeModel.getName(), projectName, StrUtil.EMPTY));
    }

    private void handleProjectStatus(MonitorModel model, NodeModel nodeModel, String projectName, String projectId, JSONObject data, MonitorCheckResult result) {
        int pid = data == null ? 0 : data.getIntValue("pId");
        String statusMsg = data == null ? StrUtil.EMPTY : data.getString("statusMsg");
        List<EntryResult> entries = new ArrayList<>();
        entries.add(this.evaluateEntry(model, nodeModel, projectName, projectId, StrUtil.EMPTY, pid > 0, statusMsg));
        JSONArray copys = data == null ? null : data.getJSONArray("copys");
        if (CollUtil.isNotEmpty(copys)) {
            for (Object o : copys) {
                JSONObject copy = (JSONObject) o;
                boolean copyStatus = copy.getBooleanValue("status");
                entries.add(this.evaluateEntry(model, nodeModel, projectName, projectId, StrUtil.EMPTY, copyStatus, StrUtil.EMPTY));
            }
        }
        EntryResult abnormal = null;
        EntryResult restarted = null;
        for (EntryResult entry : entries) {
            if (!entry.ok && abnormal == null) {
                abnormal = entry;
            }
            if (entry.ok && entry.restarted && restarted == null) {
                restarted = entry;
            }
        }
        if (abnormal != null) {
            result.setOk(false);
            result.setTitle(abnormal.title);
            result.setContent(abnormal.content);
            result.setRecoveryTitle(StrUtil.format(I18nMessageUtil.get("i18n.node_service_resumed_normal_operation.2cbd"), nodeModel.getName(), projectName, StrUtil.EMPTY));
            return;
        }
        result.setOk(true);
        result.setTitle(null);
        EntryResult chosen = restarted != null ? restarted : entries.get(0);
        if (restarted != null) {
            result.setForceNotify(true);
        }
        result.setRecoveryTitle(chosen.recoveryTitle);
        result.setContent(chosen.content);
    }

    private EntryResult evaluateEntry(MonitorModel model, NodeModel nodeModel, String projectName, String projectId, String copyMsg, boolean runStatus, String statusMsg) {
        EntryResult entry = new EntryResult();
        if (runStatus) {
            entry.ok = true;
            entry.recoveryTitle = StrUtil.format(I18nMessageUtil.get("i18n.node_service_resumed_normal_operation.2cbd"), nodeModel.getName(), projectName, copyMsg);
            entry.content = StrUtil.format(I18nMessageUtil.get("i18n.alert_content_and_status.6ed1"), StrUtil.EMPTY, statusMsg);
            return entry;
        }
        if (model.autoRestart()) {
            String context;
            try {
                JsonMessage<String> reJson = NodeForward.request(nodeModel, NodeUrl.Manage_Operate, "id", projectId, "opt", "restart");
                context = I18nMessageUtil.get("i18n.restart_result.253f") + reJson;
                if (reJson.success()) {
                    entry.ok = true;
                    entry.restarted = true;
                    entry.recoveryTitle = StrUtil.format(I18nMessageUtil.get("i18n.node_service_stopped_successful_restart.603b"), nodeModel.getName(), projectName, copyMsg);
                    entry.content = StrUtil.format(I18nMessageUtil.get("i18n.alert_content_and_status.6ed1"), context, statusMsg);
                    return entry;
                }
                entry.ok = false;
                entry.title = StrUtil.format(I18nMessageUtil.get("i18n.node_service_stopped_failed_restart.4307"), nodeModel.getName(), projectName, copyMsg);
                entry.content = StrUtil.format(I18nMessageUtil.get("i18n.alert_content_and_status.6ed1"), context, statusMsg);
                return entry;
            } catch (Exception e) {
                log.error(I18nMessageUtil.get("i18n.restart_operation.5e3a"), e);
                entry.ok = false;
                entry.title = StrUtil.format(I18nMessageUtil.get("i18n.node_service_stopped_abnormal_restart.a5c0"), nodeModel.getName(), projectName, copyMsg);
                entry.content = StrUtil.format(I18nMessageUtil.get("i18n.alert_content_and_status.6ed1"), ExceptionUtil.stacktraceToString(e), statusMsg);
                return entry;
            }
        }
        entry.ok = false;
        entry.title = StrUtil.format(I18nMessageUtil.get("i18n.node_service_not_running.ad89"), nodeModel.getName(), projectName, copyMsg);
        entry.content = StrUtil.format(I18nMessageUtil.get("i18n.alert_content_and_status.6ed1"), I18nMessageUtil.get("i18n.please_check_in_time.3b4f"), statusMsg);
        return entry;
    }

    private static class EntryResult {
        private boolean ok;
        private String title;
        private String content;
        private String recoveryTitle;
        private boolean restarted;
    }
}
