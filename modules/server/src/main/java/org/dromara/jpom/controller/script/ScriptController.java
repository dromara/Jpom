/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.controller.script;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import cn.keepbx.jpom.IJsonMessage;
import cn.keepbx.jpom.model.JsonMessage;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.ServerConst;
import org.dromara.jpom.common.ServerOpenApi;
import org.dromara.jpom.common.UrlRedirectUtil;
import org.dromara.jpom.common.forward.NodeForward;
import org.dromara.jpom.common.forward.NodeUrl;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.service.user.TriggerUrlAssembler;
import org.dromara.jpom.service.user.TriggerUrls;
import org.dromara.jpom.common.validator.ValidatorItem;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.data.WorkspaceModel;
import org.dromara.jpom.model.script.ScriptModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.permission.SystemPermission;
import org.dromara.jpom.script.CommandParam;
import org.dromara.jpom.service.node.script.NodeScriptServer;
import org.dromara.jpom.service.script.ScriptExecuteLogServer;
import org.dromara.jpom.pipeline.ref.PipelineReferenceFinder;
import org.dromara.jpom.pipeline.ref.PipelineReferenceKind;
import org.dromara.jpom.service.script.ScriptServer;
import org.dromara.jpom.service.system.WorkspaceService;
import org.springframework.http.MediaType;
import org.springframework.util.Assert;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import java.io.File;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 服务端脚本
 *
 * @author bwcx_jzy
 * @since 2022/1/19
 */
@RestController
@RequestMapping(value = "/script")
@Feature(cls = ClassFeature.SCRIPT)
@Slf4j
public class ScriptController extends BaseServerController {

    private final ScriptServer scriptServer;
    private final NodeScriptServer nodeScriptServer;
    private final ScriptExecuteLogServer scriptExecuteLogServer;
    private final TriggerUrlAssembler triggerUrlAssembler;
    private final WorkspaceService workspaceService;
    private final PipelineReferenceFinder pipelineReferenceFinder;

    public ScriptController(ScriptServer scriptServer,
                            NodeScriptServer nodeScriptServer,
                            ScriptExecuteLogServer scriptExecuteLogServer,
                            TriggerUrlAssembler triggerUrlAssembler,
                            WorkspaceService workspaceService,
                            PipelineReferenceFinder pipelineReferenceFinder) {
        this.scriptServer = scriptServer;
        this.nodeScriptServer = nodeScriptServer;
        this.scriptExecuteLogServer = scriptExecuteLogServer;
        this.triggerUrlAssembler = triggerUrlAssembler;
        this.workspaceService = workspaceService;
        this.pipelineReferenceFinder = pipelineReferenceFinder;
    }

    /**
     * get script list
     *
     * @return json
     */
    @RequestMapping(value = "list", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<PageResultDto<ScriptModel>> scriptList(HttpServletRequest request) {
        PageResultDto<ScriptModel> pageResultDto = scriptServer.listPage(request);
        // 触发器 token 是免登录凭据，不随列表元数据下发；需要地址时由 trigger-url 按 EXECUTE 单独签发
        pageResultDto.each(item -> item.setTriggerToken(null));
        return JsonMessage.success("", pageResultDto);
    }

    /**
     * get script list
     *
     * @return json
     */
    @GetMapping(value = "list-all", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<List<ScriptModel>> scriptListAll(HttpServletRequest request) {
        List<ScriptModel> pageResultDto = scriptServer.listByWorkspace(request);
        pageResultDto.forEach(item -> item.setTriggerToken(null));
        return JsonMessage.success("", pageResultDto);
    }

    @RequestMapping(value = "save.json", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EDIT)
    public IJsonMessage<String> save(String id,
                                     @ValidatorItem String context,
                                     @ValidatorItem String name,
                                     String autoExecCron,
                                     String defArgs,
                                     String description,
                                     String nodeIds,
                                     HttpServletRequest request) {
        ScriptModel scriptModel = new ScriptModel();
        scriptModel.setId(id);
        scriptModel.setContext(context);
        scriptModel.setName(name);
        scriptModel.setNodeIds(nodeIds);
        scriptModel.setDescription(description);
        scriptModel.setDefArgs(CommandParam.checkStr(defArgs));
        scriptModel.setWorkspaceId(scriptServer.covertGlobalWorkspace(request));

        Assert.hasText(scriptModel.getContext(), I18nMessageUtil.get("i18n.content_is_empty.3122"));
        // 定时表达式变更（无 → 有、A → B）要求执行权限：EDIT 只负责编写，调度执行需要 EXECUTE
        ScriptModel current = StrUtil.isEmpty(id) ? null : scriptServer.getByKeyAndGlobal(id, request);
        String currentCron = current == null ? null : current.getAutoExecCron();
        this.requireExecuteForScheduledExecution(request, autoExecCron, currentCron);
        // 已有自动执行路径（定时或触发器）时，修改可执行内容等同于修改自动执行的动作，需 EXECUTE
        if (current != null) {
            boolean autoRunnable = StrUtil.isNotEmpty(current.getAutoExecCron()) || StrUtil.isNotEmpty(current.getTriggerToken());
            boolean contentChanged = !StrUtil.equals(current.getContext(), scriptModel.getContext())
                || !CommandParam.sameDefArgs(current.getDefArgs(), scriptModel.getDefArgs());
            this.requireExecuteForAutoRunnableContent(request, autoRunnable, contentChanged);
        }
        //
        scriptModel.setAutoExecCron(this.checkCron(autoExecCron));
        // 先校验目标节点全部属于当前工作空间：批量入口不在权限拦截器的 nodeId 收口范围内（见 requireWorkspaceNodes 注释），
        // 且必须在落库前校验，避免出现「库里已保存、节点上没有」的半写状态
        List<NodeModel> syncNodes = this.requireWorkspaceNodes(scriptModel.getNodeIds(), request);
        //
        String oldNodeIds = null;
        if (StrUtil.isEmpty(id)) {
            // 同一工作空间内脚本名称唯一：原来重复添加同名脚本会插入新 id，
            // 旧 id 变孤儿，DSL 项目 dslContent 里的 scriptId 仍指向旧 id（表现为「启动脚本不生效」，BUGS B-002）
            String targetWorkspace = StrUtil.emptyToDefault(scriptModel.getWorkspaceId(), ServerConst.WORKSPACE_GLOBAL);
            List<ScriptModel> sameName = scriptServer.listByWorkspace(request).stream()
                .filter(item -> StrUtil.equals(item.getName(), scriptModel.getName()))
                .filter(item -> StrUtil.equals(StrUtil.emptyToDefault(item.getWorkspaceId(), ServerConst.WORKSPACE_GLOBAL), targetWorkspace))
                .collect(Collectors.toList());
            Assert.state(CollUtil.isEmpty(sameName), I18nMessageUtil.get("i18n.mark_already_exists.0ccc"));
            scriptServer.insert(scriptModel);
        } else {
            ScriptModel byKey = scriptServer.getByKeyAndGlobal(id, request);
            Assert.notNull(byKey, I18nMessageUtil.get("i18n.no_corresponding_data.4703"));
            oldNodeIds = byKey.getNodeIds();
            scriptServer.updateById(scriptModel, request);
        }
        this.syncNodeScript(scriptModel, oldNodeIds, syncNodes, request);
        return JsonMessage.success(I18nMessageUtil.get("i18n.modify_success.69be"));
    }

    private void syncDelNodeScript(ScriptModel scriptModel, Collection<String> delNode, HttpServletRequest request) {
        for (String nodeId : delNode) {
            // 历史数据可能残留跨工作空间的节点绑定（早期版本允许写入其他空间的节点）：不属于当前空间或已删除时跳过，
            // 不让删除流程因为一处历史脏数据整体失败（此时本地脚本文件已经删掉了，整体失败会留下半删状态）
            NodeModel byKey = nodeService.getByKey(nodeId, request);
            if (byKey == null) {
                log.warn("skip script sync delete, node not in current workspace or missing: scriptId={} nodeId={}", scriptModel.getId(), nodeId);
                continue;
            }
            JSONObject jsonObject = new JSONObject();
            jsonObject.put("id", scriptModel.getId());
            JsonMessage<String> jsonMessage = NodeForward.request(byKey, NodeUrl.Script_Del, jsonObject);
            Assert.state(jsonMessage.getCode() == 200, StrUtil.format(I18nMessageUtil.get("i18n.handle_node_deletion_script_failure_duplicate.821e"), byKey.getName(), jsonMessage.getMsg()));
            nodeScriptServer.syncNode(byKey);
        }
    }

    private void syncNodeScript(ScriptModel scriptModel, String oldNode, List<NodeModel> syncNodes, HttpServletRequest request) {
        List<String> oldNodeIds = StrUtil.splitTrim(oldNode, StrUtil.COMMA);
        List<String> newNodeIds = StrUtil.splitTrim(scriptModel.getNodeIds(), StrUtil.COMMA);
        Collection<String> delNode = CollUtil.subtract(oldNodeIds, newNodeIds);
        // 删除
        this.syncDelNodeScript(scriptModel, delNode, request);
        // 更新（syncNodes 已由 requireWorkspaceNodes 校验归属，顺序与 newNodeIds 一致）
        for (NodeModel byKey : syncNodes) {
            JSONObject jsonObject = new JSONObject();
            jsonObject.put("id", scriptModel.getId());
            jsonObject.put("type", "sync");
            jsonObject.put("context", scriptModel.getContext());
            jsonObject.put("autoExecCron", scriptModel.getAutoExecCron());
            jsonObject.put("defArgs", scriptModel.getDefArgs());
            jsonObject.put("description", scriptModel.getDescription());
            jsonObject.put("name", scriptModel.getName());
            jsonObject.put("workspaceId", byKey.getWorkspaceId());
            jsonObject.put("global", scriptModel.global());
            jsonObject.put("nodeId", byKey.getId());
            JsonMessage<String> jsonMessage = NodeForward.request(byKey, NodeUrl.Script_Save, jsonObject);
            Assert.state(jsonMessage.success(), StrUtil.format(I18nMessageUtil.get("i18n.handle_node_sync_script_failure.e99f"), byKey.getName(), jsonMessage.getMsg()));
            nodeScriptServer.syncNode(byKey);
        }
    }

    @RequestMapping(value = "del.json", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.DEL)
    public IJsonMessage<String> del(String id, HttpServletRequest request) {
        // 流水线事件钩子可以挂脚本，先拦住再删文件，避免留下指向已删脚本的钩子
        pipelineReferenceFinder.assertNotReferenced(PipelineReferenceKind.SCRIPT, id, request);
        ScriptModel server = scriptServer.getByKeyAndGlobal(id, request);
        if (server != null) {
            File file = server.scriptPath();
            boolean del = FileUtil.del(file);
            Assert.state(del, I18nMessageUtil.get("i18n.clear_script_file_failed.f595"));
            // 删除节点中的脚本
            String nodeIds = server.getNodeIds();
            List<String> delNode = StrUtil.splitTrim(nodeIds, StrUtil.COMMA);
            this.syncDelNodeScript(server, delNode, request);
            scriptServer.delByKey(id, request);
            //
            scriptExecuteLogServer.delByWorkspace(request, entity -> entity.set("scriptId", id));
        }
        return JsonMessage.success(I18nMessageUtil.get("i18n.delete_success.0007"));
    }

    @GetMapping(value = "get", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<JSONObject> get(String id, HttpServletRequest request) {
        String workspaceId = scriptServer.getCheckUserWorkspace(request);
        ScriptModel server = scriptServer.getByKeyAndGlobal(id, request);
        Assert.notNull(server, I18nMessageUtil.get("i18n.no_script.93c4"));
        // 触发器 token 不随详情元数据下发
        server.setTriggerToken(null);
        String nodeIds = server.getNodeIds();
        List<String> newNodeIds = StrUtil.splitTrim(nodeIds, StrUtil.COMMA);
        List<JSONObject> nodeList = newNodeIds.stream()
            .map(s -> {
                JSONObject jsonObject = new JSONObject();
                NodeModel nodeModel = nodeService.getByKey(s);
                if (nodeModel == null) {
                    // 节点记录已不存在（被删除或解绑）：这是可以清掉的悬空绑定，不是「跨工作空间只读」
                    jsonObject.put("nodeName", I18nMessageUtil.get("i18n.unknown_data_loss.5a24"));
                    jsonObject.put("nodeId", s);
                    jsonObject.put("nodeMissing", true);
                } else {
                    jsonObject.put("nodeName", nodeModel.getName());
                    jsonObject.put("nodeId", nodeModel.getId());
                    jsonObject.put("workspaceId", nodeModel.getWorkspaceId());
                    WorkspaceModel workspaceModel = workspaceService.getByKey(nodeModel.getWorkspaceId());
                    jsonObject.put("workspaceName", Optional.ofNullable(workspaceModel).map(WorkspaceModel::getName).orElse(I18nMessageUtil.get("i18n.unknown_data_loss.5a24")));
                }
                return jsonObject;
            })
            .collect(Collectors.toList());
        // 判断是否可以编辑节点：只有节点还在、但不属于当前工作空间的绑定才需要在原始空间处理；
        // 节点已经不存在的悬空绑定必须保持可编辑，否则弹窗整块只读，用户无法移除
        boolean prohibitSync = nodeList.stream()
            .anyMatch(jsonObject -> {
                if (Boolean.TRUE.equals(jsonObject.getBoolean("nodeMissing"))) {
                    return false;
                }
                String workspaceId11 = (String) jsonObject.get("workspaceId");
                return !StrUtil.equals(workspaceId11, workspaceId);
            });
        JSONObject jsonObject = new JSONObject();
        jsonObject.put("data", server);
        jsonObject.put("nodeList", nodeList);
        jsonObject.put("prohibitSync", prohibitSync);
        return JsonMessage.success("", jsonObject);
    }

    /**
     * 释放脚本关联的节点
     *
     * @param id 脚本ID
     * @return json
     */
    @RequestMapping(value = "unbind.json", method = RequestMethod.GET, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.DEL)
    @SystemPermission
    public IJsonMessage<String> unbind(@ValidatorItem String id, HttpServletRequest request) {
        ScriptModel update = new ScriptModel();
        update.setId(id);
        update.setNodeIds(StrUtil.EMPTY);
        scriptServer.updateById(update, request);
        return JsonMessage.success(I18nMessageUtil.get("i18n.unbind_success.1c43"));
    }

    /**
     * 同步到指定工作空间
     *
     * @param ids           节点ID
     * @param toWorkspaceId 分配到到工作空间ID
     * @return msg
     */
    @GetMapping(value = "sync-to-workspace", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EDIT)
    @SystemPermission()
    public IJsonMessage<String> syncToWorkspace(@ValidatorItem String ids, @ValidatorItem String toWorkspaceId, HttpServletRequest request) {
        String nowWorkspaceId = nodeService.getCheckUserWorkspace(request);
        //
        scriptServer.checkUserWorkspace(toWorkspaceId);
        // 同步会把定时表达式一起复制到目标空间：带定时的脚本要求操作人在目标空间持有执行权限
        boolean hasScheduled = StrUtil.splitTrim(ids, StrUtil.COMMA).stream()
            .map(id -> scriptServer.getByKey(id, request))
            .anyMatch(model -> model != null && StrUtil.isNotEmpty(model.getAutoExecCron()));
        if (hasScheduled) {
            checkWorkspaceMethod(request, toWorkspaceId, MethodFeature.EXECUTE,
                I18nMessageUtil.get("i18n.scheduled_execution_requires_execute_permission.7d44"));
        }
        scriptServer.syncToWorkspace(ids, nowWorkspaceId, toWorkspaceId);
        return JsonMessage.success(I18nMessageUtil.get("i18n.operation_succeeded.3313"));
    }

    /**
     * get a trigger url
     *
     * @param id id
     * @return json
     */
    @RequestMapping(value = "trigger-url", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EDIT)
    public IJsonMessage<Map<String, String>> getTriggerUrl(String id, String rest, HttpServletRequest request) {
        ScriptModel item = triggerUrlAssembler.require(() -> scriptServer.getByKey(id, request),
            I18nMessageUtil.get("i18n.no_script.93c4"));
        Map<String, String> map = triggerUrlAssembler.issue(scriptServer, item.getId(), item.getTriggerToken(), rest, getUser().getId(),
            TriggerUrls.builder()
                .add("triggerUrl", ServerOpenApi.SERVER_SCRIPT_TRIGGER_URL)
                .add("batchTriggerUrl", ServerOpenApi.SERVER_SCRIPT_TRIGGER_BATCH)
                .build(), request);
        return JsonMessage.success(TriggerUrlAssembler.successMessage(rest), map);
    }

}
