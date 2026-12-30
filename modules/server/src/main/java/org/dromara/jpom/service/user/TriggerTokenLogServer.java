/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.user;

import cn.hutool.core.collection.CollStreamUtil;
import cn.hutool.core.date.BetweenFormatter;
import cn.hutool.core.date.SystemClock;
import cn.hutool.core.map.MapUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.db.Entity;
import cn.hutool.db.Page;
import cn.keepbx.jpom.event.ISystemTask;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.dialect.DialectUtil;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.model.user.TriggerTokenLogBean;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.ITriggerToken;
import org.dromara.jpom.service.h2db.BaseDbService;
import org.dromara.jpom.service.system.SystemParametersServer;
import org.dromara.jpom.util.StringUtil;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.dromara.jpom.common.CryptoUtil;

/**
 * @author bwcx_jzy
 * @since 2022/7/22
 */
@Service
@Slf4j
public class TriggerTokenLogServer extends BaseDbService<TriggerTokenLogBean> implements ISystemTask {

    /**
     * 系统级（无实体）触发器的台账类型：系统备份
     */
    public static final String TYPE_SYSTEM_BACKUP = "SYSTEM_BACKUP";

    /**
     * 系统备份触发器 token 的系统参数名
     */
    public static final String BACKUP_DB_TOKEN_NAME = "backup-db-token";

    /**
     * 触发器 token 格式白名单。
     * <p>
     * 新版本 token 为 32 位十六进制（SecureRandom 派生的随机 UUID），
     * 兼容历史版本的 10 位字母数字 token。
     * 只允许字母和数字，避免 {@code is not null} 一类的字符串被 Hutool 解析为 SQL 条件表达式。
     */
    private static final Pattern TRIGGER_TOKEN_PATTERN = Pattern.compile("[A-Za-z0-9]{6,128}");

    private final UserService userService;
    private final List<ITriggerToken> triggerTokens;
    private final SystemParametersServer systemParametersServer;
    private final Map<String, ITriggerToken> triggerTokenMap;

    public TriggerTokenLogServer(UserService userService,
                                 List<ITriggerToken> triggerTokens,
                                 SystemParametersServer systemParametersServer) {
        this.userService = userService;
        this.triggerTokens = triggerTokens;
        this.systemParametersServer = systemParametersServer;
        triggerTokenMap = CollStreamUtil.toMap(triggerTokens, ITriggerToken::typeName, iTriggerToken -> iTriggerToken);
    }

    /**
     * 获取类型
     *
     * @param type 类型名称
     * @return 接口
     */
    public ITriggerToken getByType(String type) {
        return MapUtil.get(triggerTokenMap, type, ITriggerToken.class);
    }

    /**
     * 删除触发器
     *
     * @param id Id
     */
    public void delete(String id) {
        TriggerTokenLogBean tokenLogBean = this.getByKey(id);
        if (tokenLogBean == null) {
            return;
        }
        ITriggerToken token = triggerTokens.stream()
            .filter(iTriggerToken -> StrUtil.equals(iTriggerToken.typeName(), tokenLogBean.getType()))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException(I18nMessageUtil.get("i18n.no_trigger_type_specified.5628") + tokenLogBean.getType()));
        String sql = "update " + tokenLogBean.getType() + " set triggerToken='' where id=?";
        this.execute(sql, tokenLogBean.getDataId());
        this.delByKey(id);
    }

    /**
     * 获取所有类型
     *
     * @return list
     */
    public List<JSONObject> allType() {
        return triggerTokens.stream()
            .map(iTriggerToken -> {
                JSONObject jsonObject = new JSONObject();
                jsonObject.put("name", iTriggerToken.typeName());
                jsonObject.put("desc", iTriggerToken.getDataDesc());
                return jsonObject;
            })
            .collect(Collectors.toList());
    }

    /**
     * 通过用户ID 删除数据
     *
     * @param userId 用户d
     */
    public void delByUserId(String userId) {
        TriggerTokenLogBean systemToken = new TriggerTokenLogBean();
        systemToken.setUserId(userId);
        systemToken.setType(TYPE_SYSTEM_BACKUP);
        // 系统级触发器没有实体归属，台账被级联删除后执行端就没有签发人可查：删除签发人必须同时作废旧地址，
        // 否则会退化成「只告警、照旧可用」的 fail-open
        if (this.exists(systemToken)) {
            systemParametersServer.upsert(BACKUP_DB_TOKEN_NAME, StrUtil.EMPTY,
                I18nMessageUtil.get("i18n.backup_data_trigger.a71a"));
            log.warn("system backup trigger token revoked because its issuer user {} was deleted", userId);
        }
        TriggerTokenLogBean tokenLogBean = new TriggerTokenLogBean();
        tokenLogBean.setUserId(userId);
        this.delByBean(tokenLogBean);
    }

    /**
     * 通过 token 获取用户ID
     *
     * @param token token
     * @param type  数据类型
     * @return user
     */
    public UserModel getUserByToken(String token, String type) {
        if (!isValidToken(token)) {
            return null;
        }
        TriggerTokenLogBean tokenLogBean = super.getByKey(token);
        if (tokenLogBean != null) {
            UserModel userModel = userService.getByKey(tokenLogBean.getUserId());
            if (userModel != null && StrUtil.equals(type, tokenLogBean.getType())) {
                boolean demoUser = userModel.isDemoUser();
                Assert.state(!demoUser, I18nMessageUtil.get("i18n.user_trigger_unavailable.9866"));
                // 修改触发次数
                String sql = "update " + this.getTableName() + " set triggerCount=ifnull(triggerCount,0)+1 where id=?";
                int execute = this.execute(sql, tokenLogBean.getId());
                return userModel;
            }
        }
        //
        return null;
    }

    /**
     * 触发器 token 格式是否合法（仅允许字母数字，兼容新版 32 位与历史 10 位 token）
     *
     * @param token token
     * @return true 合法
     */
    public static boolean isValidToken(String token) {
        return StrUtil.isNotEmpty(token) && TRIGGER_TOKEN_PATTERN.matcher(token).matches();
    }

    /**
     * 重启生成 token
     *
     * @param oldToken 之前版本 token
     * @param type     类型
     * @param dataId   数据ID
     * @param userId   用户ID
     * @return 新 token
     */
    public String restToken(String oldToken, String type, String dataId, String userId) {
        return this.restToken(oldToken, type, dataId, userId, null);
    }

    /**
     * 重新生成 token（带签发时授权空间）
     *
     * @param oldToken    之前版本 token
     * @param type        类型
     * @param dataId      数据ID
     * @param userId      用户ID
     * @param workspaceId 签发时用于授权判定的工作空间（可空）
     * @return 新 token
     */
    public String restToken(String oldToken, String type, String dataId, String userId, String workspaceId) {
        if (StrUtil.isNotEmpty(oldToken)) {
            this.delByKey(oldToken);
        }
        // 创建 token
        return this.createToken(type, dataId, userId, workspaceId);
    }

    /**
     * 记录一个由外部生成的 token 及其签发人（系统级触发器，如系统备份）
     *
     * @param token       token（同时作为主键）
     * @param type        类型
     * @param dataId      数据ID（系统级可空）
     * @param userId      签发人
     * @param workspaceId 签发时用于授权判定的工作空间（系统级可空）
     */
    public void recordToken(String token, String type, String dataId, String userId, String workspaceId) {
        Assert.hasText(token, I18nMessageUtil.get("i18n.trigger_token.abe6"));
        Assert.hasText(type, I18nMessageUtil.get("i18n.no_trigger_type_specified.5628"));
        TriggerTokenLogBean exists = super.getByKey(token);
        if (exists == null) {
            TriggerTokenLogBean trigger = new TriggerTokenLogBean();
            trigger.setId(token);
            trigger.setTriggerToken(token);
            trigger.setType(type);
            trigger.setDataId(dataId);
            trigger.setUserId(userId);
            trigger.setWorkspaceId(workspaceId);
            this.insert(trigger);
            return;
        }
        // 幂等：已存在则只更新签发人/类型，保留触发次数统计
        TriggerTokenLogBean update = new TriggerTokenLogBean();
        update.setId(token);
        update.setType(type);
        update.setUserId(userId);
        update.setWorkspaceId(workspaceId);
        this.updateById(update);
    }

    /**
     * 读取 token 记录里的签发授权空间
     *
     * @param token token
     * @param type  类型（不匹配返回 null）
     * @return 工作空间 ID，未记录返回 null
     */
    public String getWorkspaceIdByToken(String token, String type) {
        if (StrUtil.isEmpty(token)) {
            return null;
        }
        TriggerTokenLogBean bean = super.getByKey(token);
        if (bean == null) {
            return null;
        }
        if (StrUtil.isNotEmpty(type) && !StrUtil.equals(type, bean.getType())) {
            return null;
        }
        return bean.getWorkspaceId();
    }

    /**
     * 给已存在的 token 补写签发授权空间（旧数据升级后首次取地址时补齐，不改变 token 本身）
     *
     * @param token       token
     * @param type        类型
     * @param workspaceId 授权工作空间
     */
    public void updateWorkspaceId(String token, String type, String workspaceId) {
        if (StrUtil.isEmpty(token) || StrUtil.isEmpty(workspaceId)) {
            return;
        }
        TriggerTokenLogBean bean = super.getByKey(token);
        if (bean == null || !StrUtil.equals(type, bean.getType()) || StrUtil.isNotEmpty(bean.getWorkspaceId())) {
            return;
        }
        TriggerTokenLogBean update = new TriggerTokenLogBean();
        update.setId(bean.getId());
        update.setWorkspaceId(workspaceId);
        this.updateById(update);
    }

    /**
     * 创建新 token
     *
     * @param type   类型
     * @param dataId 数据ID
     * @param userId 用户ID
     * @return token
     */
    private String createToken(String type, String dataId, String userId, String workspaceId) {
        TriggerTokenLogBean trigger = new TriggerTokenLogBean();
        // 触发器 token 是未登录入口的凭据：随机源必须为 SecureRandom（UUID.randomUUID 底层即 SecureRandom）
        String uuid = CryptoUtil.randomUuid();
        trigger.setId(uuid);
        trigger.setTriggerToken(uuid);
        trigger.setType(type);
        trigger.setDataId(dataId);
        trigger.setUserId(userId);
        trigger.setWorkspaceId(workspaceId);
        this.insert(trigger);
        return uuid;
    }

    @Override
    public void executeTask() {
        if (triggerTokens == null) {
            return;
        }
        log.debug("clean trigger token start...");
        long start = SystemClock.now();
        // 调用方法处理逻辑
        cleanTriggerToken();
        log.debug("clean trigger token end... cost time: {}", StringUtil.formatBetween(SystemClock.now() - start, BetweenFormatter.Level.MILLISECOND));
    }

    /**
     * @author Hotstrip
     * @since 2023-04-13
     */
    private void cleanTriggerToken() {
        // 统计删除条数
        int delCount = 0;
        for (ITriggerToken triggerToken : triggerTokens) {
            TriggerTokenLogBean tokenLogBean = new TriggerTokenLogBean();
            tokenLogBean.setType(triggerToken.typeName());
            try {
                int pageNumber = 1;
                while (true) {
                    Page page = new Page(pageNumber, 50);
                    Entity entity = new Entity();
                    entity.set(DialectUtil.wrapField("type"), triggerToken.typeName());
                    entity.setFieldNames(DialectUtil.wrapField("id"), DialectUtil.wrapField("dataId"));
                    PageResultDto<TriggerTokenLogBean> pageResult = this.listPage(entity, page);
                    if (pageResult.isEmpty()) {
                        break;
                    }
                    List<String> ids = new ArrayList<>();
                    List<TriggerTokenLogBean> result = pageResult.getResult();
                    for (TriggerTokenLogBean bean : result) {
                        //
                        String dataId = bean.getDataId();
                        if (triggerToken.exists(dataId)) {
                            continue;
                        }
                        String id = bean.getId();
                        ids.add(id);
                    }
                    // 删除 token
                    this.delByKey(ids);
                    if (pageResult.getTotalPage() <= pageNumber) {
                        break;
                    }
                    pageNumber++;
                    delCount += ids.size();
                }
            } catch (Exception e) {
                log.error(I18nMessageUtil.get("i18n.cleanup_token_exception.760e"), triggerToken.typeName(), e);
            }
        }
        if (delCount > 0) {
            log.info("clean trigger token count: {}", delCount);
        }
    }
}
