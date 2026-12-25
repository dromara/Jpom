/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.dialect;

import cn.hutool.db.sql.Wrapper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * 达梦方言保留字列名包装测试（CONTEXT 为 SERVER_SCRIPT_INFO 的列名）。
 */
public class DialectUtilDamengTest {

    @Test
    public void contextIsQuotedOnDameng() {
        Wrapper wrapper = DialectUtil.getDmDialect().getWrapper();
        Assertions.assertEquals("\"CONTEXT\"", wrapper.wrap("context"));
        Assertions.assertEquals("\"CONTEXT\"", wrapper.wrap("CONTEXT"));
        Assertions.assertEquals("\"CONTEXT\"", wrapper.wrap("\"context\""));
        Assertions.assertEquals("NAME", wrapper.wrap("name"));
    }
}
