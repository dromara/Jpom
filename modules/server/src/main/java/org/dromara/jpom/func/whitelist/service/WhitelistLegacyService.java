/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.whitelist.service;

import org.dromara.jpom.model.data.ServerWhitelist;
import org.dromara.jpom.service.system.SystemParametersServer;
import org.springframework.stereotype.Service;

/**
 * 历史授权配置读取（`OUTGIVING_WHITELIST-<ws>`）。
 * <p>
 * 单独成服务是为了断开依赖环：分发授权的读取服务依赖授权解析服务，解析服务在「该用途尚未配置条目」时
 * 需要读历史配置，两者直接互相依赖会形成循环引用（启动失败）。
 * </p>
 *
 * @author jpom
 * @since 2.11.17
 */
@Service
public class WhitelistLegacyService {

    private final SystemParametersServer systemParametersServer;

    public WhitelistLegacyService(SystemParametersServer systemParametersServer) {
        this.systemParametersServer = systemParametersServer;
    }

    /**
     * 读取历史配置（不含集中管理条目）
     *
     * @param workspaceId 工作空间
     * @return 历史配置
     */
    public ServerWhitelist getLegacy(String workspaceId) {
        String id = ServerWhitelist.workspaceId(workspaceId);
        ServerWhitelist serverWhitelist = systemParametersServer.getConfigDefNewInstance(id, ServerWhitelist.class);
        if (serverWhitelist == null) {
            // 兼容旧数据
            serverWhitelist = systemParametersServer.getConfigDefNewInstance(ServerWhitelist.ID, ServerWhitelist.class);
        }
        return serverWhitelist;
    }
}
