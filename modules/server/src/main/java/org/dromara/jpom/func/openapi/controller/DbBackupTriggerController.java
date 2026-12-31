/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.openapi.controller;

import cn.hutool.core.convert.Convert;
import cn.hutool.core.util.StrUtil;
import cn.hutool.db.Entity;
import cn.hutool.db.Page;
import cn.hutool.db.sql.Direction;
import cn.hutool.db.sql.Order;
import cn.keepbx.jpom.IJsonMessage;
import cn.keepbx.jpom.model.JsonMessage;
import lombok.Lombok;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.ServerOpenApi;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.common.interceptor.NotLogin;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.model.data.BackupInfoModel;
import org.dromara.jpom.model.enums.BackupTypeEnum;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.dblog.BackupInfoService;
import org.dromara.jpom.service.system.SystemParametersServer;
import org.dromara.jpom.service.user.TriggerTokenLogServer;
import org.springframework.http.MediaType;
import org.springframework.util.Assert;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import java.util.concurrent.Future;
import org.dromara.jpom.common.CryptoUtil;

/**
 * @author bwcx_jzy
 * @since 2024/9/29
 */
@RestController
@NotLogin
@Slf4j
public class DbBackupTriggerController {

    private final BackupInfoService backupInfoService;
    private final SystemParametersServer systemParametersServer;
    private final TriggerTokenLogServer triggerTokenLogServer;

    public DbBackupTriggerController(BackupInfoService backupInfoService,
                                     SystemParametersServer systemParametersServer,
                                     TriggerTokenLogServer triggerTokenLogServer) {
        this.backupInfoService = backupInfoService;
        this.systemParametersServer = systemParametersServer;
        this.triggerTokenLogServer = triggerTokenLogServer;
    }

    /**
     * 备份数据触发器
     *
     * @param token        token
     * @param reserveCount 保留份数
     * @return json
     */
    @RequestMapping(value = ServerOpenApi.BACKUP_TRIGGER_URL, produces = MediaType.APPLICATION_JSON_VALUE)
    public IJsonMessage<String> trigger(@PathVariable String token,
                                        HttpServletRequest request,
                                        String reserveCount) {
        String configToken = systemParametersServer.getConfig(TriggerTokenLogServer.BACKUP_DB_TOKEN_NAME, String.class);
        // 参数被清空（签发人被删除 / 手动重置）时一律拒绝：constantTimeEquals 不处理 null
        Assert.state(StrUtil.isNotEmpty(configToken) && CryptoUtil.constantTimeEquals(configToken, token),
            I18nMessageUtil.get("i18n.trigger_token_error_or_expired.8976"));
        // 执行端二次校验：本入口没有登录态，按台账里记录的签发人当前权限判定（系统级数据）：
        // 签发人被撤销系统管理权限后，此地址立即失效；升级前签发、台账里没有签发人的旧地址保持可用并告警
        UserModel issuer = triggerTokenLogServer.getUserByToken(token, TriggerTokenLogServer.TYPE_SYSTEM_BACKUP);
        if (issuer == null) {
            log.warn("system backup trigger token has no issuer record (issued before upgrade), regenerate it to enable permission check");
        } else {
            Assert.state(issuer.isSystemUser(),
                I18nMessageUtil.get("i18n.trigger_execute_permission_denied.5b18"));
        }
        //
        Future<BackupInfoModel> future = backupInfoService.triggerBackup();
        Assert.notNull(future, I18nMessageUtil.get("i18n.database_auto_backup_support.7b8f"));
        //
        int reserveCountInt = Convert.toInt(reserveCount, 0);
        if (reserveCountInt > 0) {
            while (true) {
                Entity entity = Entity.create();
                entity.set("backupType", BackupTypeEnum.TRIGGER.getCode());
                Page page = new Page(2, reserveCountInt);
                page.addOrder(new Order("createTimeMillis", Direction.DESC));

                try {
                    PageResultDto<BackupInfoModel> pageResultDto = backupInfoService.listPage(entity, page);
                    if (pageResultDto.isEmpty()) {
                        break;
                    }
                    pageResultDto.each(backupInfoModel -> backupInfoService.delByKey(backupInfoModel.getId()));
                } catch (Exception e) {
                    if (StrUtil.equals(e.getMessage(), I18nMessageUtil.get("i18n.pagination_error.6759"))) {
                        // 没有任何数据
                        break;
                    } else {
                        throw Lombok.sneakyThrow(e);
                    }
                }
            }
        }
        return JsonMessage.success(I18nMessageUtil.get("i18n.trigger_success.f9d1"));
    }
}
