/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
import cn.hutool.core.net.NetUtil;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;

/**
 * @author bwcx_jzy
 * @since 2019/12/27
 */
public class TestIp {

    @Test
    public void test() {
        String ipByHost = NetUtil.getIpByHost("jpom.top");
        System.out.println(ipByHost);
    }

    @Test
    public void testAll() {
        LinkedHashSet<String> strings = NetUtil.localIpv4s();
        System.out.println(strings);
    }
}
