/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.controller;

import cn.keepbx.jpom.model.JsonMessage;
import org.dromara.jpom.TestI18nSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.servlet.error.DefaultErrorAttributes;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import javax.servlet.RequestDispatcher;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 错误响应的 HTTP 状态码口径：未匹配路由回 404、服务端异常回 5xx，响应体 code 与状态码同源。
 * <p>
 * 背景：旧实现把所有错误都用 HTTP 200 返回，错误码只写在响应体 {@code code} 里。结果「这个资源不存在」
 * 在链路上表现为「请求成功」——WAF/CDN 的攻击探测成功判据、可用性统计、缓存与监控全部把 404 记成 2xx
 * （线上表现：边缘代理对任意探测路径都判定「攻击疑似成功」）。这是协议层的标准行为，不提供「回退成 200」
 * 的开关。
 *
 * @author jpom
 */
public class MyErrorControllerTest {

    @BeforeEach
    public void setUp() {
        TestI18nSupport.init();
    }

    private ResponseEntity<Map<String, Object>> dispatch(String uri, int status) {
        MyErrorController controller = new MyErrorController(new DefaultErrorAttributes());
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, status);
        request.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, uri);
        return controller.error(request);
    }

    /**
     * 未知路径（探针最常打的一类）：HTTP 404 + code=404 + data 为请求路径。
     */
    @Test
    public void unknownPathAnswersHttp404() {
        ResponseEntity<Map<String, Object>> response = dispatch("/wp-login.php", 404);
        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        Map<String, Object> body = response.getBody();
        assertNotNull(body);
        assertEquals(404, body.get(JsonMessage.CODE));
        assertEquals("/wp-login.php", body.get(JsonMessage.DATA));
        assertNotNull(body.get(JsonMessage.MSG));
    }

    /**
     * 服务端异常：HTTP 500 + code=500，二者同口径。
     */
    @Test
    public void serverErrorAnswersHttp500() {
        ResponseEntity<Map<String, Object>> response = dispatch("/node/project_list", 500);
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        Map<String, Object> body = response.getBody();
        assertNotNull(body);
        assertEquals(500, body.get(JsonMessage.CODE));
    }

    /**
     * 其它 4xx 同样直通：响应体 code 与 HTTP 状态码一致，不再一律回 200。
     */
    @Test
    public void otherClientErrorKeepsStatusCode() {
        ResponseEntity<Map<String, Object>> response = dispatch("/node/project_list", 400);
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        Map<String, Object> body = response.getBody();
        assertNotNull(body);
        assertEquals(400, body.get(JsonMessage.CODE));
    }
}
