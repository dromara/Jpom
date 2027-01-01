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

import cn.hutool.core.date.SystemClock;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.model.log.UserOperateLogV1;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.service.dblog.DbUserOperateLogService;
import org.dromara.jpom.system.init.OperateLogController;
import org.springframework.stereotype.Service;

/**
 * Jpom 助手模型调用审计：每次模型调用写一条操作审计（用户、会话、模型、耗时、成功/失败），
 * 只记元数据，不含消息正文与密钥。
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Slf4j
@Service
public class AiChatAuditService {

    private final DbUserOperateLogService dbUserOperateLogService;

    public AiChatAuditService(DbUserOperateLogService dbUserOperateLogService) {
        this.dbUserOperateLogService = dbUserOperateLogService;
    }

    /**
     * 记录一次模型调用审计
     *
     * @param running    对话上下文
     * @param status     结果：success / stopped / failed
     * @param durationMs 耗时（毫秒）
     */
    public void record(RunningChat running, String status, long durationMs) {
        try {
            long now = SystemClock.now();
            JSONObject auditData = new JSONObject();
            auditData.put("sessionId", running.getSessionId());
            auditData.put("model", running.getModel());
            auditData.put("durationMs", durationMs);
            auditData.put("status", status);
            UserOperateLogV1 operateLog = new UserOperateLogV1();
            operateLog.setClassFeature(ClassFeature.AI_CHAT.name());
            operateLog.setMethodFeature(MethodFeature.AI_CHAT.name());
            operateLog.setDataId(running.getSessionId());
            operateLog.setUserId(running.getUser().getId());
            operateLog.setIp(running.getIp());
            operateLog.setUserAgent(running.getUserAgent());
            operateLog.setWorkspaceId(running.getWorkspaceId());
            operateLog.setOptTime(now);
            operateLog.setReqData(auditData.toJSONString());
            operateLog.setResultMsg(auditData.toJSONString());
            operateLog.setOptStatus("failed".equals(status) ? 500 : 200);
            OperateLogController.CacheInfo cacheInfo = new OperateLogController.CacheInfo();
            cacheInfo.setClassFeature(ClassFeature.AI_CHAT);
            cacheInfo.setMethodFeature(MethodFeature.AI_CHAT);
            cacheInfo.setWorkspaceId(running.getWorkspaceId());
            cacheInfo.setDataId(running.getSessionId());
            cacheInfo.setOptTime(now);
            cacheInfo.setLogResponse(false);
            dbUserOperateLogService.insert(operateLog, cacheInfo);
        } catch (Exception e) {
            log.warn("write ai chat audit failed", e);
        }
    }
}