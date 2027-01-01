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

import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Jpom 助手每用户滑动窗口限流（每用户每分钟最多 {@code limitPerMinute} 次对话请求）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Component
public class AiRateLimiter {

    private static final long WINDOW_MILLIS = 60_000L;

    private final Map<String, Deque<Long>> records = new ConcurrentHashMap<>();

    /**
     * 尝试获取一次配额
     *
     * @param userId         用户ID
     * @param limitPerMinute 每分钟上限
     * @return true 允许
     */
    public boolean tryAcquire(String userId, int limitPerMinute) {
        long now = System.currentTimeMillis();
        long windowStart = now - WINDOW_MILLIS;
        Deque<Long> deque = records.computeIfAbsent(userId, key -> new ArrayDeque<>());
        synchronized (deque) {
            while (!deque.isEmpty() && deque.peekFirst() <= windowStart) {
                deque.pollFirst();
            }
            if (deque.size() >= limitPerMinute) {
                return false;
            }
            deque.addLast(now);
            return true;
        }
    }
}