/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.transport;

import cn.hutool.core.net.url.UrlBuilder;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * 插件端请求地址：基址不带尾斜杠，addPath 追加后不能出现 /info/ 这样的尾斜杠
 * （Spring Framework 7 / Spring Boot 4 已移除尾斜杠匹配，带尾斜杠会 404）。
 */
public class HttpTransportServerUrlTest {

    @Test
    public void urlPathHasNoTrailingSlash() {
        UrlBuilder builder = HttpTransportServer.buildUrlBuilder("http", "127.0.0.1:2137", "/info");
        Assertions.assertEquals("/info", builder.getPathStr());
        Assertions.assertEquals("http://127.0.0.1:2137/info", builder.build());
    }

    @Test
    public void nestedPathKeptAsIs() {
        UrlBuilder builder = HttpTransportServer.buildUrlBuilder("https", "127.0.0.1:2123", "/manage/project/list");
        Assertions.assertEquals("/manage/project/list", builder.getPathStr());
    }
}
