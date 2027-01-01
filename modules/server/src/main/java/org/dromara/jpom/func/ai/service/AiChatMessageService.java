/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.ai.service;

import cn.hutool.db.Entity;
import cn.hutool.db.sql.Direction;
import cn.hutool.db.sql.Order;
import org.dromara.jpom.func.ai.model.AiChatMessageModel;
import org.dromara.jpom.service.h2db.BaseDbService;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Jpom 助手消息存储服务
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Service
public class AiChatMessageService extends BaseDbService<AiChatMessageModel> {

    /**
     * 会话内的消息（按时间正序；同一毫秒内用户消息排在助手消息之前）
     *
     * @param sessionId 会话ID
     * @return list
     */
    public List<AiChatMessageModel> listBySession(String sessionId) {
        Entity where = Entity.create();
        where.set("sessionId", sessionId);
        return super.queryList(where, 500, new Order("createTimeMillis", Direction.ASC), new Order("role", Direction.DESC));
    }

    /**
     * 删除会话下的全部消息（物理删除，用户显式删除会话时调用）
     *
     * @param sessionId 会话ID
     * @return 删除行数
     */
    public int deleteBySession(String sessionId) {
        Entity where = Entity.create();
        where.set("sessionId", sessionId);
        return super.del(where);
    }
}