/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.dblog;

import cn.hutool.db.Entity;
import org.dromara.jpom.common.Const;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Collection;

/**
 * 删除节点前的构建节点引用守卫
 * <p>
 * 背景：节点删除走 {@code checkDataBind}，其中「构建项」判定此前只查
 * {@code releaseMethod=Project} 且 {@code releaseMethodDataId like 'nodeId:%'}，
 * 也就是只管「发布目标是该节点上的项目」，完全没有看 {@code buildNodeId}。
 * 用户删掉正在被构建配置当作构建节点的节点时服务端放行，构建配置留下悬空引用：
 * 列表页「构建节点」列为空，编辑页只剩一串裸 ID，且下拉为空无法替换。
 * </p>
 * <p>
 * 本用例锁住两件事：① 条件必须按 {@code buildNodeId} 查；② 工作空间必须覆盖当前空间 + GLOBAL 共享数据。
 * 反证：把条件改回只查 {@code releaseMethod}/{@code releaseMethodDataId} 时，
 * {@link #usageWhereDoesNotReuseReleaseTargetCondition()} 立即失败。
 * </p>
 *
 * @author jpom
 */
public class BuildNodeReferenceGuardTest {

    @Test
    public void usageWhereMatchesBuildNodeId() {
        Entity where = BuildInfoService.buildNodeUsageWhere("node-1", "DEFAULT");
        Assertions.assertEquals("node-1", where.get("buildNodeId"), "必须按 buildNodeId 查，否则删节点时拦不住构建节点引用");
    }

    @Test
    public void usageWhereCoversGlobalWorkspace() {
        Entity where = BuildInfoService.buildNodeUsageWhere("node-1", "DEFAULT");
        Object workspace = where.get("workspaceId");
        Assertions.assertTrue(workspace instanceof Collection, "workspaceId 必须是多值条件，才能同时覆盖当前空间与 GLOBAL");
        Collection<?> values = (Collection<?>) workspace;
        Assertions.assertTrue(values.contains("DEFAULT"), "必须包含当前工作空间");
        Assertions.assertTrue(values.contains(Const.WORKSPACE_GLOBAL), "必须包含 GLOBAL：共享到全局的构建配置同样引用该节点");
    }

    @Test
    public void usageWhereDoesNotReuseReleaseTargetCondition() {
        // 反证位：旧实现用 releaseMethod + releaseMethodDataId 判断，对 buildNodeId 引用永远不成立
        Entity where = BuildInfoService.buildNodeUsageWhere("node-1", "DEFAULT");
        Assertions.assertNull(where.get("releaseMethod"), "「被当作构建节点」与「发布目标是本节点项目」是两件事，不能复用发布条件");
        Assertions.assertNull(where.get("releaseMethodDataId"), "发布目标条件是 like 匹配，混用会既漏判又误判");
    }
}