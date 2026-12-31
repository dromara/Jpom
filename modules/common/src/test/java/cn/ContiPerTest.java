/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package cn;

import cn.hutool.core.util.IdUtil;
import cn.hutool.http.HttpUtil;
import org.junit.jupiter.api.Test;

import java.util.UUID;

/**
 * @author bwcx_jzy
 * @since 2019/9/3
 */
public class ContiPerTest {

//    @Test
    @Test
    public void test1() throws Exception {
        IdUtil.fastSimpleUUID();
    }


//    @Test
    public void test2() throws Exception {
        UUID.randomUUID().toString();
    }

//    @Test
    public void testHttp() {
        HttpUtil.createGet("https://baidu.com")
                .timeout(2000)
                .execute();
    }
}
