/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.share;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 可跨工作空间共享的资源适配器
 * <p>
 * 每种资源实现一个，由 {@link ShareableRegistry} 收集；共享内核（授权、撤销、可见性判定）
 * 不感知具体资源表结构，新增资源只需实现本接口。
 * </p>
 *
 * @author jpom
 */
public interface ShareableResource {

    /**
     * 资源类型标识，写入共享关系的 resourceType
     *
     * @return 类型
     */
    String shareType();

    /**
     * 是否允许共享
     *
     * @return true 允许
     */
    default boolean supportsShare() {
        return true;
    }

    /**
     * 资源归属的工作空间
     *
     * @param resourceId 资源 id
     * @return 归属工作空间，资源不存在返回 null
     */
    String ownerWorkspaceId(String resourceId);

    /**
     * 写操作前断言归属：只有归属工作空间（或全局数据的创建人/管理员）可以修改
     *
     * @param resourceId 资源 id
     * @param request    请求
     */
    void assertOwner(String resourceId, HttpServletRequest request);
}
