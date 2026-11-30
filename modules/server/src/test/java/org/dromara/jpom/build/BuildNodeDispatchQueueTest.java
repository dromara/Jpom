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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 构建节点派发配额闸门
 * <p>
 * 背景（2026-11-27 群反馈）：机器资产的「构建并发上限」只是登记值，真正拦并发的只有插件端
 * {@code jpom.build.max-concurrency}，页面上填的值不生效。本用例锁住「服务端配额真正生效」这条契约：
 * 配额满必须等、前一个结束自动放行、取消要能立刻放弃等待、超时给 TIMEOUT、归还是幂等的。
 * </p>
 *
 * @author jpom
 * @since 2026/11/27
 */
public class BuildNodeDispatchQueueTest {

    private static final String MACHINE = "machine-1";

    @AfterEach
    public void cleanup() {
        BuildNodeDispatchQueue.clearForTest();
    }

    @Test
    public void acquireAndReleaseBoundedByLimit() {
        Assertions.assertEquals(BuildNodeDispatchQueue.Result.ACQUIRED,
            BuildNodeDispatchQueue.acquire(MACHINE, 1, 0, null, null));
        Assertions.assertEquals(1, BuildNodeDispatchQueue.running(MACHINE));
        // 配额已满，waitMillis=0 表示不排队，必须直接超时
        Assertions.assertEquals(BuildNodeDispatchQueue.Result.TIMEOUT,
            BuildNodeDispatchQueue.acquire(MACHINE, 1, 0, null, null));
        Assertions.assertEquals(1, BuildNodeDispatchQueue.running(MACHINE), "取不到配额不能占用计数");
        BuildNodeDispatchQueue.release(MACHINE);
        Assertions.assertEquals(0, BuildNodeDispatchQueue.running(MACHINE));
        Assertions.assertEquals(BuildNodeDispatchQueue.Result.ACQUIRED,
            BuildNodeDispatchQueue.acquire(MACHINE, 1, 0, null, null));
    }

    @Test
    public void releaseIsIdempotentAndNeverNegative() {
        BuildNodeDispatchQueue.release(MACHINE);
        Assertions.assertEquals(0, BuildNodeDispatchQueue.running(MACHINE));
        BuildNodeDispatchQueue.release("machine-not-exist");
        Assertions.assertEquals(0, BuildNodeDispatchQueue.running(MACHINE));
    }

    @Test
    public void waiterContinuesAfterReleaseAndLogsOnce() throws Exception {
        Assertions.assertEquals(BuildNodeDispatchQueue.Result.ACQUIRED,
            BuildNodeDispatchQueue.acquire(MACHINE, 1, 0, null, null));
        AtomicInteger waitEvents = new AtomicInteger();
        AtomicReference<BuildNodeDispatchQueue.Result> second = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Thread waiter = new Thread(() -> {
            try {
                second.set(BuildNodeDispatchQueue.acquire(MACHINE, 1, TimeUnit.SECONDS.toMillis(30),
                    (running, limit) -> waitEvents.incrementAndGet(), null));
            } finally {
                done.countDown();
            }
        });
        waiter.start();
        // 等第二个线程真正进入等待
        TimeUnit.MILLISECONDS.sleep(1500);
        Assertions.assertEquals(1, waitEvents.get());
        BuildNodeDispatchQueue.release(MACHINE);
        Assertions.assertTrue(done.await(10, TimeUnit.SECONDS), "释放配额后排队方应立即拿到");
        Assertions.assertEquals(BuildNodeDispatchQueue.Result.ACQUIRED, second.get());
        Assertions.assertEquals(1, BuildNodeDispatchQueue.running(MACHINE));
        BuildNodeDispatchQueue.release(MACHINE);
    }

    @Test
    public void cancelledWaiterGivesUpImmediately() {
        Assertions.assertEquals(BuildNodeDispatchQueue.Result.ACQUIRED,
            BuildNodeDispatchQueue.acquire(MACHINE, 1, 0, null, null));
        long start = System.currentTimeMillis();
        BuildNodeDispatchQueue.Result result = BuildNodeDispatchQueue.acquire(MACHINE, 1,
            TimeUnit.MINUTES.toMillis(30), null, () -> true);
        Assertions.assertEquals(BuildNodeDispatchQueue.Result.CANCELLED, result);
        Assertions.assertTrue(System.currentTimeMillis() - start < TimeUnit.SECONDS.toMillis(5), "取消要立刻返回，不能等满超时");
        Assertions.assertEquals(1, BuildNodeDispatchQueue.running(MACHINE), "取消后不能占着配额");
        BuildNodeDispatchQueue.release(MACHINE);
    }

    @Test
    public void zeroOrNegativeLimitTreatedAsOne() {
        Assertions.assertEquals(BuildNodeDispatchQueue.Result.ACQUIRED,
            BuildNodeDispatchQueue.acquire(MACHINE, 0, 0, null, null));
        Assertions.assertEquals(BuildNodeDispatchQueue.Result.TIMEOUT,
            BuildNodeDispatchQueue.acquire(MACHINE, -3, 0, null, null));
        Assertions.assertEquals(1, BuildNodeDispatchQueue.running(MACHINE));
    }
}