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

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动时把历史的 SSH/FTP 授权字段迁移成授权条目。
 * <p>
 * 迁移失败不阻断启动：读取路径在迁移未完成时会回落到历史字段，下一次访问或下次启动会重试。
 * </p>
 *
 * @author jpom
 * @since 2.11.18
 */
@Component
@Slf4j
public class WhitelistChannelMigrateRunner implements ApplicationRunner {

    private final WhitelistChannelService whitelistChannelService;

    public WhitelistChannelMigrateRunner(WhitelistChannelService whitelistChannelService) {
        this.whitelistChannelService = whitelistChannelService;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            int count = whitelistChannelService.migrateIfNeeded();
            if (count > 0) {
                log.info("whitelist channel grant migrate done, entries: {}", count);
            }
        } catch (Exception e) {
            log.error("whitelist channel grant migrate failed, will retry on next access", e);
        }
    }
}
