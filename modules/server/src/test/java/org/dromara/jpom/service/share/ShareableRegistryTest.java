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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 适配器注册表：未知类型与不支持共享的类型必须拒绝
 *
 * @author jpom
 */
class ShareableRegistryTest {

    @Test
    void unknownTypeRejected() {
        ShareableRegistry registry = new ShareableRegistry(Collections.emptyList());
        Assertions.assertFalse(registry.supports("repository"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> registry.require("repository"));
    }

    @Test
    void unsupportedTypeRejected() {
        ShareableResource disabled = new ShareableResource() {
            @Override
            public String shareType() {
                return "node";
            }

            @Override
            public boolean supportsShare() {
                return false;
            }

            @Override
            public String ownerWorkspaceId(String resourceId) {
                return null;
            }

            @Override
            public void assertOwner(String resourceId, HttpServletRequest request) {
            }
        };
        ShareableRegistry registry = new ShareableRegistry(Collections.singletonList(disabled));
        Assertions.assertFalse(registry.supports("node"));
        Assertions.assertThrows(IllegalArgumentException.class, () -> registry.require("node"));
    }
}
