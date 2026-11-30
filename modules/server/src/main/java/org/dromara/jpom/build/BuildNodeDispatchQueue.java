/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.build;

import lombok.extern.slf4j.Slf4j;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * 构建节点派发配额闸门（服务端排队）
 * <p>
 * 机器资产的「构建并发上限」过去只是登记值：真正拦住并发的只有插件端的
 * {@code jpom.build.max-concurrency}（满了返回 409，服务端再盲目重试）。结果是同一件事要维护两份配置、
 * 页面上填的值不生效，多个构建还会在 409 循环里空转。
 * </p>
 * <p>
 * 这里把「服务端派发配额」补齐：按 machineId 计数，取不到配额就排队等，前一个构建结束（
 * {@link #release(String)}）后自动放行；插件端配额继续作为本机硬上限兜底（超了仍走既有 409 重试）。
 * 形态与 {@link ExecutionRegistry} 一致（静态登记表 + 可清理，便于单测）。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
@Slf4j
public final class BuildNodeDispatchQueue {

    /**
     * 取配额结果
     */
    public enum Result {
        /**
         * 已取得配额，用完必须 {@link #release(String)}
         */
        ACQUIRED,
        /**
         * 等待过程中构建被取消
         */
        CANCELLED,
        /**
         * 等待超时
         */
        TIMEOUT
    }

    /**
     * 排队时的回调（用于把等待写进构建日志，避免用户以为卡住）
     */
    @FunctionalInterface
    public interface WaitListener {
        /**
         * @param running 当前已占用数
         * @param limit   配额上限
         */
        void onWait(int running, int limit);
    }

    /**
     * 各构建节点已占用的配额
     */
    private static final Map<String, AtomicInteger> RUNNING = new ConcurrentHashMap<>();

    /**
     * 轮询间隔
     */
    private static final long POLL_MILLIS = 1000L;

    private BuildNodeDispatchQueue() {
    }

    /**
     * 当前已占用的配额数
     *
     * @param machineId 机器资产 id
     * @return 已占用数
     */
    public static int running(String machineId) {
        AtomicInteger counter = RUNNING.get(machineId);
        return counter == null ? 0 : counter.get();
    }

    /**
     * 申请一个派发配额
     *
     * @param machineId 机器资产 id
     * @param limit     配额上限（&lt;= 0 按 1 处理）
     * @param waitMillis 最长等待毫秒（&lt;= 0 表示不排队，取不到直接返回 {@link Result#TIMEOUT}）
     * @param listener  排队回调，可为 null
     * @param cancelled 取消判定，可为 null；返回 true 时立即放弃等待
     * @return 取配额结果
     */
    public static Result acquire(String machineId, int limit, long waitMillis,
                                 WaitListener listener, BooleanSupplier cancelled) {
        int safeLimit = limit <= 0 ? 1 : limit;
        long deadline = System.currentTimeMillis() + Math.max(waitMillis, 0);
        boolean waitLogged = false;
        while (true) {
            AtomicInteger counter = RUNNING.computeIfAbsent(machineId, key -> new AtomicInteger());
            int current = counter.get();
            if (current < safeLimit && counter.compareAndSet(current, current + 1)) {
                return Result.ACQUIRED;
            }
            if (cancelled != null && cancelled.getAsBoolean()) {
                return Result.CANCELLED;
            }
            if (System.currentTimeMillis() >= deadline) {
                return Result.TIMEOUT;
            }
            if (!waitLogged && listener != null) {
                waitLogged = true;
                listener.onWait(current, safeLimit);
            }
            try {
                Thread.sleep(POLL_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                // 线程被中断视为取消（构建取消/服务停机），由调用方决定落什么状态
                return Result.CANCELLED;
            }
        }
    }

    /**
     * 归还配额（幂等：计数不会低于 0）
     *
     * @param machineId 机器资产 id
     */
    public static void release(String machineId) {
        if (machineId == null) {
            return;
        }
        AtomicInteger counter = RUNNING.get(machineId);
        if (counter == null) {
            return;
        }
        int left = counter.decrementAndGet();
        if (left <= 0) {
            counter.set(0);
        }
    }

    /**
     * 清空登记表（仅单测使用）
     */
    public static void clearForTest() {
        RUNNING.clear();
    }
}
