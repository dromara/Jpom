/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.common.i18n;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.context.NoSuchMessageException;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * 国际化取文的降级契约：MessageSource 解析失败不允许把进程「毒死」
 * <p>
 * 背景：历史实现把 {@code SpringUtil.getBean(MessageSource.class)} 放在静态内部类的 final 字段里，首次访问发生在
 * 容器就绪之前（单测混跑、早期静态初始化）时，该内部类初始化异常会被 JVM 永久缓存成
 * {@code NoClassDefFoundError}，之后进程内所有国际化提示到重启前都取不到。修好后：解析失败返回 null，
 * 再退化为返回 key 本身，且下一次调用会重新尝试。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public class I18nMessageUtilFallbackTest {

    private static final String KEY = "i18n.regression.unknown.key.zzz";

    @Test
    public void emptyKeyReturnsEmpty() {
        Assertions.assertEquals("", I18nMessageUtil.get(""));
    }

    @Test
    public void resolutionFailureDoesNotPoisonSubsequentCalls() throws Exception {
        Field field = I18nMessageUtil.class.getDeclaredField("messageSource");
        field.setAccessible(true);
        Object original = field.get(null);
        Method getInstance = I18nMessageUtil.class.getDeclaredMethod("getInstance");
        getInstance.setAccessible(true);
        try {
            // 模拟「容器未就绪」：清掉已解析的 MessageSource，让下次解析重新走失败路径
            field.set(null, null);
            Object first = invoke(getInstance);
            Object second = invoke(getInstance);
            Assertions.assertEquals(first, second, "两次解析结果必须一致（失败不缓存失败，成功缓存实例）");
            // 关键断言：无论有没有容器，取文都不能抛 NoClassDefFoundError（旧实现在这里永久失败）
            try {
                String text = I18nMessageUtil.get(KEY);
                Assertions.assertFalse(text.isEmpty(), "降级时必须返回可读内容（key 本身）");
            } catch (NoSuchMessageException e) {
                // 容器在、且确实没有这个 key：按既有约定抛出业务异常，属正常路径
            }
        } finally {
            field.set(null, original);
        }
    }

    private static Object invoke(Method method) throws Exception {
        try {
            return method.invoke(null);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            Assertions.assertFalse(cause instanceof NoClassDefFoundError,
                "MessageSource 解析不允许抛 NoClassDefFoundError：" + cause);
            throw e;
        }
    }
}
