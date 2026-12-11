/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.whitelist.server;

import org.dromara.jpom.func.whitelist.WhitelistConst;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.db.Entity;
import org.dromara.jpom.func.whitelist.model.WhitelistGrantModel;
import org.dromara.jpom.service.h2db.BaseWorkspaceService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 授权条目存储。
 *
 * @author jpom
 * @since 2.11.17
 */
@Service
public class WhitelistGrantServer extends BaseWorkspaceService<WhitelistGrantModel> {

    /**
     * 查询某工作空间下某用途的全部条目（含三种作用域）
     *
     * @param workspaceId 工作空间
     * @param usage       用途
     * @return 条目
     */
    public List<WhitelistGrantModel> listByUsage(String workspaceId, String usage) {
        if (StrUtil.hasEmpty(workspaceId, usage)) {
            return new ArrayList<>();
        }
        Entity where = Entity.create();
        where.set("workspaceId", workspaceId);
        where.set("usage", usage);
        List<WhitelistGrantModel> list = this.listByEntity(where, false);
        return CollUtil.defaultIfEmpty(list, new ArrayList<>());
    }

    /**
     * 查询某工作空间下指定机器的条目
     *
     * @param workspaceId 工作空间
     * @param machineId   机器 id
     * @param usage       用途
     * @return 条目
     */
    public List<WhitelistGrantModel> listByMachine(String workspaceId, String machineId, String usage) {
        List<WhitelistGrantModel> list = this.listByUsage(workspaceId, usage);
        list.removeIf(item -> {
            String scopeType = item.getScopeType();
            if (StrUtil.equals(scopeType, WhitelistConst.SCOPE_MACHINE)) {
                return !StrUtil.equals(item.getScopeId(), machineId);
            }
            return false;
        });
        return list;
    }

    /**
     * 用给定值整体替换某空间某用途的空间级条目（用于兼容旧的分发授权配置入口）
     *
     * @param workspaceId 工作空间
     * @param usage       用途
     * @param itemType    条目类型
     * @param values      值列表
     * @param source      来源
     */
    public void replaceSpace(String workspaceId, String usage, String itemType, List<String> values, String source) {
        this.delByKey(null, entity -> {
            entity.set("workspaceId", workspaceId);
            entity.set("usage", usage);
            entity.set("scopeType", WhitelistConst.SCOPE_SPACE);
        });
        if (CollUtil.isEmpty(values)) {
            return;
        }
        for (String value : values) {
            WhitelistGrantModel model = new WhitelistGrantModel();
            model.setId(IdUtil.fastSimpleUUID());
            model.setWorkspaceId(workspaceId);
            model.setScopeType(WhitelistConst.SCOPE_SPACE);
            model.setScopeId(StrUtil.EMPTY);
            model.setUsage(usage);
            model.setItemType(itemType);
            model.setValue(value);
            model.setMode(WhitelistConst.MODE_ADD);
            model.setEnabled(1);
            model.setSource(source);
            this.upsert(model);
        }
    }

    /**
     * 某工作空间的全部条目（用于按「作用域 + 用途」聚合展示）
     *
     * @param workspaceId 工作空间
     * @return 条目
     */
    public List<WhitelistGrantModel> listAll(String workspaceId) {
        if (StrUtil.isEmpty(workspaceId)) {
            return new ArrayList<>();
        }
        Entity where = Entity.create();
        where.set("workspaceId", workspaceId);
        List<WhitelistGrantModel> list = this.listByEntity(where, false);
        return CollUtil.defaultIfEmpty(list, new ArrayList<>());
    }

    /**
     * 整体替换某个「作用域 + 用途」的条目（多值一次性维护）
     *
     * @param workspaceId 工作空间
     * @param scopeType   作用域
     * @param scopeId     作用域 id
     * @param usage       用途
     * @param itemType    条目类型
     * @param values      值列表
     * @param mode        合并方式
     * @param createUser  操作人
     */
    public void replaceGroup(String workspaceId, String scopeType, String scopeId, String usage, String itemType,
                             List<String> values, String mode, String createUser) {
        this.delByKey(null, entity -> {
            entity.set("workspaceId", workspaceId);
            entity.set("usage", usage);
            entity.set("scopeType", scopeType);
            entity.set("scopeId", StrUtil.nullToEmpty(scopeId));
        });
        if (CollUtil.isEmpty(values)) {
            return;
        }
        for (String value : values) {
            WhitelistGrantModel model = new WhitelistGrantModel();
            model.setId(IdUtil.fastSimpleUUID());
            model.setWorkspaceId(workspaceId);
            model.setScopeType(scopeType);
            model.setScopeId(StrUtil.nullToEmpty(scopeId));
            model.setUsage(usage);
            model.setItemType(itemType);
            model.setValue(value);
            model.setMode(StrUtil.emptyToDefault(mode, WhitelistConst.MODE_ADD));
            model.setEnabled(1);
            model.setSource(WhitelistConst.SOURCE_MANUAL);
            if (StrUtil.isNotEmpty(createUser)) {
                model.setCreateUser(createUser);
            }
            this.insert(model);
        }
    }

    /**
     * 判断某空间某用途是否已有集中管理的条目（用于「未配置时保持历史行为」）
     *
     * @param workspaceId 工作空间
     * @param usage       用途
     * @return true 已配置
     */
    public boolean configured(String workspaceId, String usage) {
        return CollUtil.isNotEmpty(this.listByUsage(workspaceId, usage));
    }

    /**
     * 按机器查询所有作用域下生效的条目（用于下发与冲突检测）
     *
     * @param workspaceId 工作空间
     * @param machineId   机器 id
     * @param groupName   机器分组
     * @param usage       用途
     * @return 条目
     */
    public List<WhitelistGrantModel> listEffective(String workspaceId, String machineId, String groupName, String usage) {
        List<WhitelistGrantModel> list = this.listByUsage(workspaceId, usage);
        list.removeIf(item -> {
            String scopeType = item.getScopeType();
            if (WhitelistConst.SCOPE_MACHINE.equals(scopeType)) {
                return !StrUtil.equals(item.getScopeId(), machineId);
            }
            if (WhitelistConst.SCOPE_GROUP.equals(scopeType)) {
                return StrUtil.isEmpty(groupName) || !StrUtil.equals(item.getScopeId(), groupName);
            }
            if (WhitelistConst.SCOPE_ASSET.equals(scopeType)) {
                // 通道作用域的 scopeId 是通道资产 id，与机器无关：机器维度一律不生效
                return !StrUtil.equals(item.getScopeId(), machineId);
            }
            return false;
        });
        return list;
    }
}
