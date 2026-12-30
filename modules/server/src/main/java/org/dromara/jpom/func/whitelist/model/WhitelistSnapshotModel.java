/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.whitelist.model;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import org.dromara.jpom.db.TableName;
import org.dromara.jpom.model.BaseDbModel;

/**
 * 机器授权下发快照：记录「期望值 / 插件端实际值 / 状态」，用于下发与漂移检测。
 *
 * @author jpom
 * @since 2.11.17
 */
@EqualsAndHashCode(callSuper = true)
@TableName(value = "WHITELIST_MACHINE_SNAPSHOT", nameKey = "i18n.whitelist_snapshot.3c41")
@Data
@NoArgsConstructor
public class WhitelistSnapshotModel extends BaseDbModel {

    /**
     * 机器 id
     */
    private String machineId;
    /**
     * 期望内容摘要（sha1）
     */
    private String contentHash;
    /**
     * 期望下发的插件端白名单内容
     */
    private String contentJson;
    /**
     * 插件端实际内容
     */
    private String actualJson;
    /**
     * 条目数
     */
    private Integer itemCount;
    /**
     * 状态：PENDING / OK / FAIL / OFFLINE / DRIFT / CONFLICT
     */
    private String status;
    /**
     * 状态说明
     */
    private String message;
    /**
     * 最近下发时间
     */
    private Long pushTime;
    /**
     * 最近读取插件端时间
     */
    private Long readTime;
    /**
     * 乐观锁版本
     */
    private Integer version;
}
