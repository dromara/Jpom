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

import cn.hutool.core.util.StrUtil;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import org.dromara.jpom.db.TableName;
import org.dromara.jpom.func.whitelist.WhitelistConst;
import org.dromara.jpom.model.BaseWorkspaceModel;

/**
 * 授权条目（集中管理的唯一真源）。
 * <p>
 * 一条记录表示「某个工作空间在某个作用域下，允许某个用途使用某个目录/HOST/后缀」。授权按工作空间归属，
 * 作用域再决定它作用到哪些机器：`SPACE` = 该空间所有机器、`GROUP` = 分组内机器、`MACHINE` = 单台机器。
 * </p>
 *
 * @author jpom
 * @since 2.11.17
 */
@EqualsAndHashCode(callSuper = true)
@TableName(value = "WHITELIST_GRANT", nameKey = "i18n.whitelist_grant.7a12")
@Data
@NoArgsConstructor
public class WhitelistGrantModel extends BaseWorkspaceModel {

    /**
     * 作用域：SPACE / GROUP / MACHINE
     */
    private String scopeType;
    /**
     * 作用域 id：机器 id 或分组名，空间级为空
     */
    private String scopeId;
    /**
     * 用途：PROJECT_PATH / PROJECT_LOG / FILE_EDIT_SUFFIX / OUTGIVING / STATIC_DIR / REMOTE_DOWNLOAD / RELEASE_PATH
     */
    private String usage;
    /**
     * 条目类型：PATH / HOST / SUFFIX
     */
    private String itemType;
    /**
     * 条目值
     */
    private String value;
    /**
     * 后缀编码，仅 SUFFIX 使用
     */
    private String charset;
    /**
     * 合并方式：ADD（并集）/ OVERRIDE（仅机器级，覆盖低优先级）
     */
    private String mode;
    /**
     * 是否启用，1 启用 0 停用
     */
    private Integer enabled;
    /**
     * 来源：MANUAL / LEGACY / PROJECT_DERIVED
     */
    private String source;
    /**
     * 备注
     */
    private String remark;

    public void setValue(String value) {
        this.value = StrUtil.maxLength(StrUtil.trim(value), 1000);
    }

    public void setRemark(String remark) {
        this.remark = StrUtil.maxLength(remark, 240);
    }

    /**
     * 是否启用（空按启用处理，兼容老数据）
     *
     * @return true 启用
     */
    public boolean enabled() {
        return enabled == null || enabled != 0;
    }

    /**
     * 是否覆盖型
     *
     * @return true 覆盖
     */
    public boolean override() {
        return WhitelistConst.MODE_OVERRIDE.equals(mode);
    }
}
