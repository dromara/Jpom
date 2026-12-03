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
import cn.hutool.db.sql.Condition;
import cn.hutool.db.Page;
import cn.hutool.extra.servlet.ServletUtil;
import org.dromara.jpom.common.Const;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.dialect.DialectUtil;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.model.data.RepositoryModel;
import org.dromara.jpom.model.data.WorkspaceModel;
import org.dromara.jpom.service.dblog.RepositoryService;
import org.dromara.jpom.service.system.WorkspaceService;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import javax.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 仓库可见性与共享操作
 * <p>
 * 可见性判定只有这一处：归属空间、全局数据、被共享给当前空间三种情况可见；
 * 写操作仍要求归属空间（全局数据要求创建人/系统管理员）。
 * </p>
 *
 * @author jpom
 */
@Service
public class RepositoryAccessService {

    private final RepositoryService repositoryService;
    private final WorkspaceShareService workspaceShareService;
    private final WorkspaceService workspaceService;

    public RepositoryAccessService(RepositoryService repositoryService,
                                   WorkspaceShareService workspaceShareService,
                                   WorkspaceService workspaceService) {
        this.repositoryService = repositoryService;
        this.workspaceShareService = workspaceShareService;
        this.workspaceService = workspaceService;
    }

    /**
     * 仓库对指定工作空间是否可见
     *
     * @param repositoryModel 仓库
     * @param workspaceId     工作空间
     * @return true 可见
     */
    public boolean visible(RepositoryModel repositoryModel, String workspaceId) {
        if (repositoryModel == null || StrUtil.isEmpty(workspaceId)) {
            return false;
        }
        if (StrUtil.equals(repositoryModel.getWorkspaceId(), workspaceId)) {
            return true;
        }
        if (Const.WORKSPACE_GLOBAL.equals(repositoryModel.getWorkspaceId())) {
            return true;
        }
        return workspaceShareService.isShared(RepositoryShareable.SHARE_TYPE, repositoryModel.getId(), workspaceId);
    }

    /**
     * 按当前请求的工作空间取可见仓库（含共享）
     *
     * @param id      仓库 id
     * @param request 请求
     * @param fill    是否脱敏
     * @return 仓库，不可见返回 null
     */
    public RepositoryModel getVisible(String id, HttpServletRequest request, boolean fill) {
        RepositoryModel repositoryModel = repositoryService.getByKey(id, request, fill);
        if (repositoryModel != null) {
            return repositoryModel;
        }
        String workspaceId = repositoryService.getCheckUserWorkspace(request);
        if (!workspaceShareService.isShared(RepositoryShareable.SHARE_TYPE, id, workspaceId)) {
            return null;
        }
        return repositoryService.getByKey(id, fill);
    }

    /**
     * 构建/流水线执行前校验：仓库必须仍对执行所属工作空间可见
     *
     * @param repositoryId 仓库 id
     * @param workspaceId  执行所属工作空间
     */
    public void assertVisibleForBuild(String repositoryId, String workspaceId) {
        RepositoryModel repositoryModel = repositoryService.getByKey(repositoryId, false);
        Assert.notNull(repositoryModel, I18nMessageUtil.get("i18n.repository_info_does_not_exist.4142"));
        Assert.state(this.visible(repositoryModel, workspaceId), I18nMessageUtil.get("i18n.repository_share_revoked.e0b5"));
    }

    /**
     * 取归属当前空间的仓库（用于共享设置，共享方不可操作）
     *
     * @param id      仓库 id
     * @param request 请求
     * @return 仓库
     */
    public RepositoryModel getOwnerRepository(String id, HttpServletRequest request) {
        return repositoryService.getByKeyAndGlobal(id, request);
    }

    /**
     * 仓库是否共享给了指定工作空间
     *
     * @param repositoryId 仓库 id
     * @param workspaceId  工作空间
     * @return true 已共享
     */
    public boolean isSharedTo(String repositoryId, String workspaceId) {
        return workspaceShareService.isShared(RepositoryShareable.SHARE_TYPE, repositoryId, workspaceId);
    }

    /**
     * 仓库已共享的工作空间 id
     *
     * @param repositoryId 仓库 id
     * @return 工作空间 id
     */
    public List<String> shareTargets(String repositoryId) {
        return workspaceShareService.targets(RepositoryShareable.SHARE_TYPE, repositoryId);
    }

    /**
     * 覆盖式更新仓库的共享目标
     *
     * @param repositoryModel    仓库
     * @param targetWorkspaceIds 目标工作空间
     * @param createUser         操作人
     */
    public void updateShareTargets(RepositoryModel repositoryModel, Collection<String> targetWorkspaceIds, String createUser) {
        String ownerWorkspaceId = repositoryModel.getWorkspaceId();
        if (Const.WORKSPACE_GLOBAL.equals(ownerWorkspaceId)) {
            // 全局仓库对所有空间可见，不再需要指定空间共享；切换为全局时清理旧共享行
            workspaceShareService.removeByResource(RepositoryShareable.SHARE_TYPE, repositoryModel.getId());
            return;
        }
        Set<String> targets = new LinkedHashSet<>();
        if (targetWorkspaceIds != null) {
            for (String target : targetWorkspaceIds) {
                if (StrUtil.isEmpty(target) || StrUtil.equals(target, ownerWorkspaceId)) {
                    continue;
                }
                Assert.state(workspaceService.getByKey(target) != null, I18nMessageUtil.get("i18n.workspace_not_exist.29b1"));
                targets.add(target);
            }
        }
        workspaceShareService.updateTargets(RepositoryShareable.SHARE_TYPE, repositoryModel.getId(), ownerWorkspaceId, targets, createUser);
    }

    /**
     * 仓库删除时清理共享关系
     *
     * @param repositoryId 仓库 id
     */
    public void removeShares(String repositoryId) {
        workspaceShareService.removeByResource(RepositoryShareable.SHARE_TYPE, repositoryId);
    }

    /**
     * 共享给当前工作空间的仓库分页列表
     *
     * @param request 请求
     * @return 分页结果
     */
    public PageResultDto<RepositoryModel> listSharedTo(HttpServletRequest request) {
        Map<String, String> paramMap = new HashMap<>(ServletUtil.getParamMap(request));
        Page page = repositoryService.parsePage(paramMap);
        String workspaceId = repositoryService.getCheckUserWorkspace(request);
        Set<String> ids = workspaceShareService.sharedIds(RepositoryShareable.SHARE_TYPE, workspaceId);
        if (CollUtil.isEmpty(ids)) {
            // 空集合不能拼成 id:in=，否则会退化成无过滤把全表查出
            PageResultDto<RepositoryModel> empty = new PageResultDto<>(page.getPageNumber(), page.getPageSize(), 0);
            empty.setResult(new ArrayList<>());
            return empty;
        }
        Entity where = Entity.create();
        where.set("id", ids);
        this.like(where, "name", paramMap.get("%name%"));
        this.like(where, "gitUrl", paramMap.get("%gitUrl%"));
        this.eq(where, "repoType", paramMap.get("repoType"));
        this.eq(where, "group", paramMap.get("group"));
        return repositoryService.listPage(where, page, true);
    }

    /**
     * 仓库 id 到授权方工作空间名称的映射
     *
     * @param repositoryIds 仓库 id
     * @return 映射
     */
    public Map<String, String> shareOwnerNames(Collection<String> repositoryIds) {
        Map<String, String> ownerMap = workspaceShareService.ownerWorkspaceMap(RepositoryShareable.SHARE_TYPE, repositoryIds);
        Map<String, String> names = new HashMap<>(Math.max(16, ownerMap.size() * 2));
        ownerMap.forEach((repositoryId, workspaceId) -> {
            if (StrUtil.isEmpty(workspaceId)) {
                return;
            }
            WorkspaceModel workspaceModel = workspaceService.getByKey(workspaceId);
            names.put(repositoryId, workspaceModel == null ? workspaceId : workspaceModel.getName());
        });
        return names;
    }

    private void like(Entity where, String field, String value) {
        if (StrUtil.isEmpty(value)) {
            return;
        }
        String wrapField = DialectUtil.wrapField(field);
        where.set(wrapField, new Condition(wrapField, "like", "%" + value + "%"));
    }

    private void eq(Entity where, String field, String value) {
        if (StrUtil.isEmpty(value)) {
            return;
        }
        String wrapField = DialectUtil.wrapField(field);
        where.set(wrapField, new Condition(wrapField, "=", value));
    }
}
