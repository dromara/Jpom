/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.model.data;

import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.jpom.db.TableName;
import org.dromara.jpom.model.BaseDbModel;

/**
 * 跨工作空间共享关系
 * <p>
 * 一行表示「某个资源被授权给某个工作空间只读引用」，数据本身仍只存在一份。
 * resourceId 指向各资源自己的表，resourceType 与资源适配器注册的类型一致。
 * </p>
 *
 * @author jpom
 */
@TableName(value = "RESOURCE_SHARE", nameKey = "i18n.resource_share.64eb")
@Data
@EqualsAndHashCode(callSuper = true)
public class ResourceShareModel extends BaseDbModel {

    /**
     * 只读引用（当前唯一支持的权限）
     */
    public static final String PERMISSION_READ_ONLY = "RO";

    /**
     * 资源类型，与资源适配器注册的类型一致
     */
    private String resourceType;
    /**
     * 资源 id
     */
    private String resourceId;
    /**
     * 授权时资源归属的工作空间（快照，用于审计与迁移后失效判断）
     */
    private String ownerWorkspaceId;
    /**
     * 被授权的工作空间
     */
    private String targetWorkspaceId;
    /**
     * 权限，默认只读引用
     *
     * @see #PERMISSION_READ_ONLY
     */
    private String permission;
    /**
     * 授权人
     */
    private String createUser;
}
