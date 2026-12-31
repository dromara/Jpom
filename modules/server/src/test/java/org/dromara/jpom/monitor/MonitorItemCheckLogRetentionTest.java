/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.monitor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 监控检测历史保留天数计算单测（保留天数 <=0 不清理）
 *
 * @author jpom
 * @since 2026/12/31
 */
public class MonitorItemCheckLogRetentionTest {

    @Test
    public void testKeepDaysDisabled() {
        long now = 1700000000000L;
        assertNull(MonitorItem.checkLogCutoffTime(0, now));
        assertNull(MonitorItem.checkLogCutoffTime(-1, now));
    }

    @Test
    public void testKeepDaysSeven() {
        long now = 1700000000000L;
        assertEquals(now - 7 * 86400000L, MonitorItem.checkLogCutoffTime(7, now));
    }
}
