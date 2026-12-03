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

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 可共享资源适配器注册表
 * <p>
 * Spring 注入所有 {@link ShareableResource} 实现，按资源类型索引；未知类型直接拒绝，
 * 避免调用方用任意类型字符串探测其它资源。
 * </p>
 *
 * @author jpom
 */
@Component
public class ShareableRegistry {

    private final Map<String, ShareableResource> byType;

    public ShareableRegistry(List<ShareableResource> shareableResources) {
        this.byType = new HashMap<>(Math.max(16, shareableResources.size() * 2));
        shareableResources.forEach(shareable -> this.byType.put(shareable.shareType(), shareable));
    }

    /**
     * 按类型取适配器
     *
     * @param shareType 资源类型
     * @return 适配器
     */
    public ShareableResource require(String shareType) {
        ShareableResource shareableResource = this.byType.get(shareType);
        if (shareableResource == null || !shareableResource.supportsShare()) {
            throw new IllegalArgumentException("unsupported share resource type: " + shareType);
        }
        return shareableResource;
    }

    /**
     * 是否支持该资源类型
     *
     * @param shareType 资源类型
     * @return true 支持
     */
    public boolean supports(String shareType) {
        ShareableResource shareableResource = this.byType.get(shareType);
        return shareableResource != null && shareableResource.supportsShare();
    }
}
