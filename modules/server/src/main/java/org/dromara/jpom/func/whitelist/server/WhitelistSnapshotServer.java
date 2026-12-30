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

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.db.Entity;
import org.dromara.jpom.func.whitelist.model.WhitelistSnapshotModel;
import org.dromara.jpom.service.h2db.BaseDbService;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 机器下发快照存储。
 *
 * @author jpom
 * @since 2.11.17
 */
@Service
public class WhitelistSnapshotServer extends BaseDbService<WhitelistSnapshotModel> {

    /**
     * 查询某机器的快照
     *
     * @param machineId 机器 id
     * @return 快照，未下发过返回 null
     */
    public WhitelistSnapshotModel getByMachine(String machineId) {
        if (StrUtil.isEmpty(machineId)) {
            return null;
        }
        Entity where = Entity.create();
        where.set("machineId", machineId);
        List<WhitelistSnapshotModel> list = this.listByEntity(where, false);
        return CollUtil.isEmpty(list) ? null : CollUtil.getFirst(list);
    }
}
