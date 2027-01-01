/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.ai.service;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * 每用户每分钟限流回归
 *
 * @author jpom
 */
public class AiRateLimiterTest {

    @Test
    public void testPerUserLimit() {
        AiRateLimiter limiter = new AiRateLimiter();
        Assertions.assertTrue(limiter.tryAcquire("user-1", 2));
        Assertions.assertTrue(limiter.tryAcquire("user-1", 2));
        Assertions.assertFalse(limiter.tryAcquire("user-1", 2));
        // 其他用户互不影响
        Assertions.assertTrue(limiter.tryAcquire("user-2", 2));
    }
}