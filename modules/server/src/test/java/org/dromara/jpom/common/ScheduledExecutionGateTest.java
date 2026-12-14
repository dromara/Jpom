/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.common;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * 定时执行闸门判定
 * <p>
 * 语义：EDIT 负责编写，EXECUTE 负责「让它自己跑」。表达式规范化后一致时不校验（EDIT 用户改正文不受影响），
 * 关闭定时（有 → 无）也不校验（降低风险方向），只有「从无到有」与「换成另一个表达式」需要执行权限。
 * </p>
 */
public class ScheduledExecutionGateTest {

    @Test
    public void emptyToEmptyIsNotChanged() {
        Assertions.assertFalse(BaseServerController.isScheduledExecutionChanged(null, null));
        Assertions.assertFalse(BaseServerController.isScheduledExecutionChanged("", ""));
        Assertions.assertFalse(BaseServerController.isScheduledExecutionChanged(null, ""));
        Assertions.assertFalse(BaseServerController.isScheduledExecutionChanged("   ", null));
    }

    @Test
    public void enabledToDisabledIsNotChanged() {
        Assertions.assertFalse(BaseServerController.isScheduledExecutionChanged(null, "0 0 1 * * ?"));
        Assertions.assertFalse(BaseServerController.isScheduledExecutionChanged("", "0 0 1 * * ?"));
        // ! 前缀是关闭语义
        Assertions.assertFalse(BaseServerController.isScheduledExecutionChanged("!0 0 1 * * ?", "0 0 1 * * ?"));
    }

    @Test
    public void sameCronIsNotChanged() {
        Assertions.assertFalse(BaseServerController.isScheduledExecutionChanged("0 0 1 * * ?", "0 0 1 * * ?"));
    }

    @Test
    public void disabledToEnabledRequiresExecute() {
        Assertions.assertTrue(BaseServerController.isScheduledExecutionChanged("0 0 1 * * ?", null));
        Assertions.assertTrue(BaseServerController.isScheduledExecutionChanged("0 0 1 * * ?", ""));
    }

    @Test
    public void changedCronRequiresExecute() {
        Assertions.assertTrue(BaseServerController.isScheduledExecutionChanged("0 0 2 * * ?", "0 0 1 * * ?"));
    }
}
