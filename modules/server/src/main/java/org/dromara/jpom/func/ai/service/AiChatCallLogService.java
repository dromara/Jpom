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
import cn.hutool.extra.servlet.JakartaServletUtil;
import org.dromara.jpom.func.ai.model.AiChatCallLog;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.service.h2db.BaseDbService;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;

/**
 * Jpom 助手模型调用日志服务：走标准分页查询契约（PageResultDto + page/limit/filter/order），
 * 页面使用系统标准 CustomTable + FilterBar 组件。
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Service
public class AiChatCallLogService extends BaseDbService<AiChatCallLog> {

    /**
     * 调用日志标准分页列表：
     * 非系统用户强制只能看本人记录；系统用户可按 userId / status / %model% / createTimeMillis 过滤。
     */
    public PageResultDto<AiChatCallLog> listPage(HttpServletRequest request, boolean systemUser, String currentUserId) {
        Map<String, String> paramMap = JakartaServletUtil.getParamMap(request);
        if (!systemUser) {
            putForcedFilter(paramMap, "userId", currentUserId);
        }
        if (StrUtil.isBlank(paramMap.get("order_field"))) {
            paramMap.put("order_field", "createTimeMillis");
            paramMap.put("order", "descend");
        }
        return super.listPage(paramMap);
    }
}
