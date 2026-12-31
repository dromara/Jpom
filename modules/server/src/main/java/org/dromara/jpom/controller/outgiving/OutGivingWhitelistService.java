/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.controller.outgiving;

import org.dromara.jpom.func.whitelist.service.WhitelistLegacyService;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.func.whitelist.WhitelistConst;
import org.dromara.jpom.func.whitelist.WhitelistEntry;
import org.dromara.jpom.func.whitelist.service.WhitelistResolveService;
import org.dromara.jpom.model.data.ServerWhitelist;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.system.SystemParametersServer;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 分发/静态目录/远程下载授权读取。
 * <p>
 * 读取顺序：优先使用「授权集中管理」的条目（按工作空间解析）；该用途尚未配置条目时回退历史
 * `OUTGIVING_WHITELIST-<ws>` 配置，保证存量部署行为不变。
 * </p>
 *
 * @author bwcx_jzy
 * @since 2022/1/23
 */
@Service
public class OutGivingWhitelistService {

    private final NodeService nodeService;
    private final WhitelistResolveService whitelistResolveService;
    private final WhitelistLegacyService whitelistLegacyService;

    public OutGivingWhitelistService(NodeService nodeService,
                                     WhitelistResolveService whitelistResolveService,
                                     WhitelistLegacyService whitelistLegacyService) {
        this.nodeService = nodeService;
        this.whitelistResolveService = whitelistResolveService;
        this.whitelistLegacyService = whitelistLegacyService;
    }


    public ServerWhitelist getServerWhitelistData(HttpServletRequest request) {
        String workspaceId = nodeService.getCheckUserWorkspace(request);
        return this.getServerWhitelistData(workspaceId);
    }

    /**
     * 按工作空间读取生效授权（集中管理条目优先，未配置时回退历史配置）
     *
     * @param workspaceId 工作空间
     * @return 授权
     */
    public ServerWhitelist getServerWhitelistData(String workspaceId) {
        ServerWhitelist whitelist = new ServerWhitelist();
        whitelist.setOutGiving(this.values(workspaceId, WhitelistConst.USAGE_OUTGIVING));
        whitelist.setStaticDir(this.values(workspaceId, WhitelistConst.USAGE_STATIC_DIR));
        List<String> hosts = this.values(workspaceId, WhitelistConst.USAGE_REMOTE_DOWNLOAD);
        whitelist.setAllowRemoteDownloadHost(CollUtil.isEmpty(hosts) ? null : new LinkedHashSet<>(hosts));
        return whitelist;
    }

    /**
     * 读取历史配置（仅用于未配置集中管理条目时的兼容路径）
     *
     * @param workspaceId 工作空间
     * @return 历史配置
     */
    public ServerWhitelist getLegacyServerWhitelistData(String workspaceId) {
        return whitelistLegacyService.getLegacy(workspaceId);
    }

    private List<String> values(String workspaceId, String usage) {
        List<WhitelistEntry> entries = whitelistResolveService.entries(workspaceId, null, usage);
        return entries.stream()
            .map(WhitelistEntry::getValue)
            .filter(StrUtil::isNotEmpty)
            .distinct()
            .collect(Collectors.toList());
    }
}
