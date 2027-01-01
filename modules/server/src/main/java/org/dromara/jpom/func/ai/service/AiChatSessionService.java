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

import cn.hutool.core.util.StrUtil;
import cn.hutool.db.Entity;
import cn.hutool.db.sql.Direction;
import cn.hutool.db.sql.Order;
import org.dromara.jpom.func.ai.model.AiChatSessionModel;
import org.dromara.jpom.service.h2db.BaseDbService;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Jpom 助手会话存储服务
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Service
public class AiChatSessionService extends BaseDbService<AiChatSessionModel> {

    /**
     * 当前用户的会话列表（按最近消息时间倒序）
     *
     * @param userId 用户ID
     * @return list
     */
    public List<AiChatSessionModel> listByUser(String userId) {
        Entity where = Entity.create();
        where.set("userId", userId);
        return super.queryList(where, 100, new Order("lastMessageTime", Direction.DESC), new Order("createTimeMillis", Direction.DESC));
    }

    /**
     * 按主键查询并校验归属
     *
     * @param sessionId 会话ID
     * @param userId    用户ID
     * @return 会话，不存在或不属于该用户时返回 null
     */
    public AiChatSessionModel getByUser(String sessionId, String userId) {
        if (StrUtil.isBlank(sessionId)) {
            return null;
        }
        AiChatSessionModel sessionModel = super.getByKey(sessionId);
        if (sessionModel == null || !StrUtil.equals(sessionModel.getUserId(), userId)) {
            return null;
        }
        return sessionModel;
    }
}