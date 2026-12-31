/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.node;

import cn.keepbx.jpom.model.JsonMessage;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.common.forward.NodeForward;
import org.dromara.jpom.common.forward.NodeUrl;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.assets.model.MachineNodeModel;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.node.ProjectInfoCacheModel;
import org.dromara.jpom.service.ITriggerToken;
import org.dromara.jpom.service.h2db.BaseNodeService;
import org.dromara.jpom.service.system.WorkspaceService;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;

/**
 * @author bwcx_jzy
 * @since 2021/12/5
 */
@Service
public class ProjectInfoCacheService extends BaseNodeService<ProjectInfoCacheModel> implements ITriggerToken {

    @Override
    public void updateTriggerToken(String id, String triggerToken) {
        ProjectInfoCacheModel update = new ProjectInfoCacheModel();
        update.setId(id);
        update.setTriggerToken(triggerToken);
        this.updateById(update);
    }

    public ProjectInfoCacheService(NodeService nodeService,
                                   WorkspaceService workspaceService) {
        super(nodeService, workspaceService, I18nMessageUtil.get("i18n.project_name.31ec"));
    }

    /**
     * 清理节点项目缓存（供「同步节点项目」使用）
     * <p>
     * 同步语义是「以节点实际项目为准重建缓存」，但**节点分发项目**（`outGivingProject=true`）是服务端虚拟项目，
     * 节点上并不存在，按整表删除后就再也同步不回来（表现为同步一次分发项目就从列表消失，BUGS B-023）。
     * 这里只清理节点侧真实存在的项目缓存，分发项目保留。
     * </p>
     *
     * @param nodeId  节点ID
     * @param request 请求
     * @return 清理条数
     */
    @Override
    public int delCache(String nodeId, HttpServletRequest request) {
        String workspaceId = this.getCheckUserWorkspace(request);
        ProjectInfoCacheModel where = new ProjectInfoCacheModel();
        where.setNodeId(nodeId);
        where.setWorkspaceId(workspaceId);
        List<ProjectInfoCacheModel> list = this.listByBean(where, false);
        int count = 0;
        for (ProjectInfoCacheModel item : list) {
            if (item.getOutGivingProject() != null && item.getOutGivingProject()) {
                continue;
            }
            count += super.delByKey(item.getId());
        }
        return count;
    }

    /**
     * 查询远端项目
     *
     * @param nodeModel 节点ID
     * @param id        项目ID
     * @return json
     */
    @Override
    public JSONObject getItem(NodeModel nodeModel, String id) {
        JsonMessage<JSONObject> request = NodeForward.request(nodeModel, NodeUrl.Manage_GetProjectItem, "id", id);
        return request.getData();
    }

    /**
     * 查询项目是否存在
     *
     * @param workspaceId 工作空间ID
     * @param nodeId      节点id
     * @param id          项目id
     * @return true 存在
     */
    public boolean exists(String workspaceId, String nodeId, String id) {
        ProjectInfoCacheModel projectInfoCacheModel = new ProjectInfoCacheModel();
        projectInfoCacheModel.setWorkspaceId(workspaceId);
        projectInfoCacheModel.setNodeId(nodeId);
        projectInfoCacheModel.setProjectId(id);
        return super.exists(projectInfoCacheModel);
    }

    /**
     * 查询项目是否存在
     *
     * @param nodeId 节点id
     * @param id     项目id
     * @return true 存在
     */
    public boolean exists(String nodeId, String id) {
        NodeModel nodeModel = nodeService.getByKey(nodeId);
        if (nodeModel == null) {
            return false;
        }
        return this.exists(nodeModel.getWorkspaceId(), nodeId, id);
    }

    /**
     * 将响应的数据转为请求的数据
     *
     * @param item 数据
     * @return data
     */
    public JSONObject convertToRequestData(JSONObject item) {

        return item;
    }


    @Override
    public JSONArray getLitDataArray(NodeModel nodeModel) {
        JsonMessage<JSONArray> tJsonMessage = NodeForward.request(nodeModel, NodeUrl.Manage_GetProjectInfo, "notStatus", "true");
        return tJsonMessage.getData();
    }

    @Override
    public List<ProjectInfoCacheModel> lonelyDataArray(MachineNodeModel machineNodeModel) {
        JSONObject jsonObject = new JSONObject();
        jsonObject.put("notStatus", true);
        JsonMessage<JSONArray> tJsonMessage = NodeForward.request(machineNodeModel, NodeUrl.Manage_GetProjectInfo, jsonObject);
        return this.checkLonelyDataArray(tJsonMessage.getData(), machineNodeModel.getId());
    }

    @Override
    public String typeName() {
        return getTableName();
    }

    @Override
    protected void refreshCacheStat(String nodeId, int dataCount) {
        NodeModel nodeModel = new NodeModel();
        nodeModel.setId(nodeId);
        nodeModel.setJpomProjectCount(dataCount);
        nodeService.updateById(nodeModel);
    }

    @Override
    @SuppressWarnings("unchecked")
    public String triggerWorkspaceId(String dataId) {
        // 节点项目挂在节点下：工作空间取节点所属空间（缓存行按项目 id 定位 nodeId）
        ProjectInfoCacheModel probe = new ProjectInfoCacheModel();
        probe.setId(dataId);
        ProjectInfoCacheModel row = super.queryByBean(probe);
        if (row == null) {
            return null;
        }
        NodeModel nodeModel = nodeService.getByKey(row.getNodeId());
        return nodeModel == null ? null : nodeModel.getWorkspaceId();
    }
}
