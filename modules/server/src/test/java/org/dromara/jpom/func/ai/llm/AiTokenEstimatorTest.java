/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.ai.llm;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

/**
 * token 估算回归
 *
 * @author jpom
 */
public class AiTokenEstimatorTest {

    @Test
    public void testEstimate() {
        Assertions.assertEquals(0, AiTokenEstimator.estimate(null));
        Assertions.assertEquals(0, AiTokenEstimator.estimate(""));
        Assertions.assertEquals(1, AiTokenEstimator.estimate("abcd"));
        Assertions.assertEquals(4, AiTokenEstimator.estimate("你好世界"));
        int messages = AiTokenEstimator.estimateMessages(Arrays.asList(
            new LlmMessage("system", "abc"), new LlmMessage("user", "你好")));
        Assertions.assertEquals(2 + 4 + 1 + 4 + 2, messages);
    }
}
