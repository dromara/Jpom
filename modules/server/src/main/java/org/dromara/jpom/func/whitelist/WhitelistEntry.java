/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.whitelist;

import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 解析后的授权条目（含来源信息，用于展示与冲突说明）。
 *
 * @author jpom
 * @since 2.11.17
 */
@Data
@NoArgsConstructor
public class WhitelistEntry {

    /**
     * 条目值（目录 / HOST / 后缀）
     */
    private String value;
    /**
     * 用途
     */
    private String usage;
    /**
     * 作用域
     */
    private String scopeType;
    /**
     * 作用域 id（机器 id / 分组名，空间级为空）
     */
    private String scopeId;
    /**
     * 归属工作空间（GLOBAL 表示跨空间基线）
     */
    private String workspaceId;
    /**
     * 合并方式
     */
    private String mode;
    /**
     * 来源
     */
    private String source;
    /**
     * 后缀编码
     */
    private String charset;

    public WhitelistEntry(String value, String usage, String scopeType, String scopeId, String workspaceId, String mode, String source) {
        this.value = value;
        this.usage = usage;
        this.scopeType = scopeType;
        this.scopeId = scopeId;
        this.workspaceId = workspaceId;
        this.mode = mode;
        this.source = source;
    }

    /**
     * 作用域优先级，数值越大优先级越高
     *
     * @return 优先级
     */
    public int scopePriority() {
        if (WhitelistConst.SCOPE_MACHINE.equals(scopeType)) {
            return 4;
        }
        if (WhitelistConst.SCOPE_ASSET.equals(scopeType)) {
            return 3;
        }
        if (WhitelistConst.SCOPE_GROUP.equals(scopeType)) {
            return 2;
        }
        if (WhitelistConst.SCOPE_SPACE.equals(scopeType)) {
            return 1;
        }
        return 0;
    }

    /**
     * 工作空间优先级：本空间条目优先于全局基线（GLOBAL）
     *
     * @return 优先级
     */
    public int workspacePriority() {
        return "GLOBAL".equalsIgnoreCase(workspaceId) ? 0 : 1;
    }

    /**
     * 综合优先级：作用域优先，作用域相同时本空间优先于全局基线
     *
     * @return 综合优先级
     */
    public int rank() {
        return this.scopePriority() * 2 + this.workspacePriority();
    }

    /**
     * 是否覆盖型条目
     *
     * @return true 覆盖
     */
    public boolean override() {
        return WhitelistConst.MODE_OVERRIDE.equals(mode);
    }
}
