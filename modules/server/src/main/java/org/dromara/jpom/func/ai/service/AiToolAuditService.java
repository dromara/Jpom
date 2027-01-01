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
import org.dromara.jpom.func.ai.tool.ToolCallContext;
import org.dromara.jpom.model.log.UserOperateLogV1;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.service.dblog.DbUserOperateLogService;
import org.dromara.jpom.system.init.OperateLogController;
import org.springframework.stereotype.Service;

/**
 * Jpom 助手内置工具调用审计：每次工具调用写一条用户操作审计（用户、会话、工具名、耗时、成功/失败），
 * 不记录工具结果正文与凭据
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Slf4j
@Service
public class AiToolAuditService {

    private final DbUserOperateLogService dbUserOperateLogService;

    public AiToolAuditService(DbUserOperateLogService dbUserOperateLogService) {
        this.dbUserOperateLogService = dbUserOperateLogService;
    }

    /**
     * 记录一次工具调用
     *
     * @param context    当前用户上下文
     * @param toolName   工具名
     * @param status     结果：success / failed
     * @param durationMs 耗时（毫秒）
     */
    public void record(ToolCallContext context, String toolName, String status, long durationMs) {
        try {
            long now = SystemClock.now();
            JSONObject data = new JSONObject();
            data.put("sessionId", context.sessionId());
            data.put("tool", toolName);
            data.put("durationMs", durationMs);
            data.put("status", status);
            UserOperateLogV1 operateLog = new UserOperateLogV1();
            operateLog.setClassFeature(ClassFeature.AI_CHAT.name());
            operateLog.setMethodFeature(MethodFeature.AI_CHAT.name());
            operateLog.setDataId(context.sessionId());
            operateLog.setUserId(context.userId());
            operateLog.setWorkspaceId(context.workspaceId());
            operateLog.setOptTime(now);
            operateLog.setReqData(data.toJSONString());
            operateLog.setResultMsg(data.toJSONString());
            operateLog.setOptStatus("failed".equals(status) ? 500 : 200);
            OperateLogController.CacheInfo cacheInfo = new OperateLogController.CacheInfo();
            cacheInfo.setClassFeature(ClassFeature.AI_CHAT);
            cacheInfo.setMethodFeature(MethodFeature.AI_CHAT);
            cacheInfo.setWorkspaceId(context.workspaceId());
            cacheInfo.setDataId(context.sessionId());
            cacheInfo.setOptTime(now);
            cacheInfo.setLogResponse(false);
            dbUserOperateLogService.insert(operateLog, cacheInfo);
        } catch (Exception e) {
            log.warn("write ai tool audit failed", e);
        }
    }
}