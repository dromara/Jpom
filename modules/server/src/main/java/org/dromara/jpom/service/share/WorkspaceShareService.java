/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.share;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.db.Entity;
import org.dromara.jpom.model.data.ResourceShareModel;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.service.h2db.BaseDbService;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.Map;
import java.util.HashMap;

/**
 * 跨工作空间共享关系服务
 * <p>
 * 授权、撤销、级联清理与可见集合查询都收口在这里；资源侧只提供归属与写保护。
 * </p>
 *
 * @author jpom
 */
@Slf4j
@Service
public class WorkspaceShareService extends BaseDbService<ResourceShareModel> {

    /**
     * 某工作空间可引用的共享资源 id 集合
     *
     * @param resourceType      资源类型
     * @param targetWorkspaceId 目标工作空间
     * @return id 集合（可能为空）
     */
    public Set<String> sharedIds(String resourceType, String targetWorkspaceId) {
        if (StrUtil.hasEmpty(resourceType, targetWorkspaceId)) {
            return new LinkedHashSet<>();
        }
        Entity where = Entity.create();
        where.set("resourceType", resourceType);
        where.set("targetWorkspaceId", targetWorkspaceId);
        List<ResourceShareModel> list = this.listByEntity(where, false);
        return list.stream()
            .map(ResourceShareModel::getResourceId)
            .filter(StrUtil::isNotEmpty)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * 资源是否共享给了指定工作空间
     *
     * @param resourceType      资源类型
     * @param resourceId        资源 id
     * @param targetWorkspaceId 目标工作空间
     * @return true 已共享
     */
    public boolean isShared(String resourceType, String resourceId, String targetWorkspaceId) {
        if (StrUtil.hasEmpty(resourceType, resourceId, targetWorkspaceId)) {
            return false;
        }
        Entity where = Entity.create();
        where.set("resourceType", resourceType);
        where.set("resourceId", resourceId);
        where.set("targetWorkspaceId", targetWorkspaceId);
        return this.count(where) > 0;
    }

    /**
     * 某资源的全部共享关系
     *
     * @param resourceType 资源类型
     * @param resourceId   资源 id
     * @return 列表
     */
    public List<ResourceShareModel> listByResource(String resourceType, String resourceId) {
        if (StrUtil.hasEmpty(resourceType, resourceId)) {
            return CollUtil.newArrayList();
        }
        Entity where = Entity.create();
        where.set("resourceType", resourceType);
        where.set("resourceId", resourceId);
        return this.listByEntity(where, false);
    }

    /**
     * 某资源授权给的工作空间 id
     *
     * @param resourceType 资源类型
     * @param resourceId   资源 id
     * @return 工作空间 id
     */
    public List<String> targets(String resourceType, String resourceId) {
        return this.listByResource(resourceType, resourceId)
            .stream()
            .map(ResourceShareModel::getTargetWorkspaceId)
            .filter(StrUtil::isNotEmpty)
            .collect(Collectors.toList());
    }

    /**
     * 资源 id 到授权方工作空间的映射（列表展示来源用）
     *
     * @param resourceType 资源类型
     * @param resourceIds  资源 id
     * @return 映射
     */
    public Map<String, String> ownerWorkspaceMap(String resourceType, Collection<String> resourceIds) {
        Map<String, String> map = new HashMap<>(Math.max(16, resourceIds.size() * 2));
        if (StrUtil.isEmpty(resourceType) || CollUtil.isEmpty(resourceIds)) {
            return map;
        }
        for (String resourceId : resourceIds) {
            List<ResourceShareModel> list = this.listByResource(resourceType, resourceId);
            if (CollUtil.isNotEmpty(list)) {
                map.put(resourceId, list.get(0).getOwnerWorkspaceId());
            }
        }
        return map;
    }

    /**
     * 覆盖式更新某资源的共享目标：多余撤销、缺失新增
     *
     * @param resourceType      资源类型
     * @param resourceId        资源 id
     * @param ownerWorkspaceId  归属工作空间
     * @param targetWorkspaceIds 目标工作空间
     * @param createUser        授权人
     */
    public void updateTargets(String resourceType, String resourceId, String ownerWorkspaceId,
                              Collection<String> targetWorkspaceIds, String createUser) {
        List<ResourceShareModel> exists = this.listByResource(resourceType, resourceId);
        Set<String> desired = new LinkedHashSet<>();
        if (targetWorkspaceIds != null) {
            desired.addAll(targetWorkspaceIds);
        }
        Set<String> current = exists.stream()
            .map(ResourceShareModel::getTargetWorkspaceId)
            .collect(Collectors.toSet());
        // 先补新增、再删多余。数据库访问是「一条语句一个连接」，跨语句没有可回滚的事务，
        // 因此顺序上让失败偏向「多留一行」：多出来的共享行在界面上可见、可撤销，
        // 少一行则会静默撤掉别人的访问权，属于不可接受的失败方向。
        for (String target : desired) {
            if (current.contains(target)) {
                continue;
            }
            ResourceShareModel model = new ResourceShareModel();
            model.setResourceType(resourceType);
            model.setResourceId(resourceId);
            model.setOwnerWorkspaceId(ownerWorkspaceId);
            model.setTargetWorkspaceId(target);
            model.setPermission(ResourceShareModel.PERMISSION_READ_ONLY);
            model.setCreateUser(createUser);
            this.insertShare(model);
        }
        for (ResourceShareModel item : exists) {
            if (!desired.contains(item.getTargetWorkspaceId())) {
                Entity where = Entity.create();
                where.set("id", item.getId());
                this.del(where);
            }
        }
    }

    /**
     * 写入一行共享关系，撞唯一索引视为「并发写入已存在」
     * <p>
     * 两个请求同时授权同一 (资源, 目标空间) 时，后写入的一方会撞表上的唯一索引；共享关系本身是幂等的，
     * 因此命中唯一冲突后复查一次，确认行已存在就当作成功，其它异常仍然抛出（不能把真正的写失败吞成成功）。
     * </p>
     *
     * @param model 共享关系
     */
    private void insertShare(ResourceShareModel model) {
        try {
            this.insert(model);
        } catch (RuntimeException e) {
            boolean exists = this.isShared(model.getResourceType(), model.getResourceId(), model.getTargetWorkspaceId());
            if (!exists) {
                throw e;
            }
            log.debug("share row already created by concurrent request: {} -> {}",
                model.getResourceId(), model.getTargetWorkspaceId());
        }
    }

    /**
     * 资源删除时级联清理
     *
     * @param resourceType 资源类型
     * @param resourceId   资源 id
     */
    public void removeByResource(String resourceType, String resourceId) {
        if (StrUtil.hasEmpty(resourceType, resourceId)) {
            return;
        }
        Entity where = Entity.create();
        where.set("resourceType", resourceType);
        where.set("resourceId", resourceId);
        this.del(where);
    }

    /**
     * 工作空间删除时级联清理（被授权方）
     *
     * @param targetWorkspaceId 工作空间 id
     */
    public void removeByTargetWorkspace(String targetWorkspaceId) {
        if (StrUtil.isEmpty(targetWorkspaceId)) {
            return;
        }
        Entity where = Entity.create();
        where.set("targetWorkspaceId", targetWorkspaceId);
        this.del(where);
    }

    /**
     * 工作空间删除时级联清理（授权方，归属空间被删后共享关系不再成立）
     *
     * @param ownerWorkspaceId 工作空间 id
     */
    public void removeByOwnerWorkspace(String ownerWorkspaceId) {
        if (StrUtil.isEmpty(ownerWorkspaceId)) {
            return;
        }
        Entity where = Entity.create();
        where.set("ownerWorkspaceId", ownerWorkspaceId);
        this.del(where);
    }
}