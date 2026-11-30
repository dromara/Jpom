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
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.springframework.boot.autoconfigure.web.servlet.error.AbstractErrorController;
import org.springframework.boot.web.servlet.error.ErrorAttributes;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import javax.servlet.RequestDispatcher;
import javax.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * @author bwcx_jzy
 * @see org.springframework.boot.autoconfigure.web.servlet.error.BasicErrorController
 * @since 2021/3/17
 */
@Slf4j
public abstract class BaseMyErrorController extends AbstractErrorController {

    public static final Supplier<String> FILE_MAX_SIZE_MSG = () -> I18nMessageUtil.get("i18n.file_too_large.9994");

    public BaseMyErrorController(ErrorAttributes errorAttributes) {
        super(errorAttributes);
    }

    /**
     * 统一错误出口
     * <p>
     * 响应体保持 {@code {"code","msg","data"}} 结构，其中 {@code code} 与 HTTP 状态码同源；HTTP 状态码按
     * 真实原因返回：未匹配的路由 404、请求方式不支持 405、服务端异常 5xx。旧版本把所有错误都用 HTTP 200
     * 返回、错误码只写在响应体里，结果「资源不存在」在链路上表现为「请求成功」——WAF/CDN 的攻击探测成功
     * 判据、可用性统计、缓存策略、外网监控都会把 404 记成 2xx，等于把噪声当成战果、把故障当成正常。
     * <p>
     * 这是协议层的标准行为，不再提供「回退成 200」的开关：调用方读 HTTP 状态或读响应体 {@code code} 都能
     * 得到同一个结论。
     */
    @RequestMapping
    public ResponseEntity<Map<String, Object>> error(HttpServletRequest request) {
        HttpStatus status = getStatus(request);
        if (status == HttpStatus.NO_CONTENT) {
            return new ResponseEntity<>(status);
        }
        Integer statusCode = (Integer) request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        String requestUri = (String) request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
        // 判断异常信息
        Object attribute = request.getAttribute(RequestDispatcher.ERROR_EXCEPTION);
        Map<String, Object> body = new HashMap<>(5);
        // 响应体 code 与真实状态码同一口径：调用方读 code 或读 HTTP 状态都能得到同一个结论
        body.put(JsonMessage.CODE, status.value());
        String msg = I18nMessageUtil.get("i18n.general_error_message.728a");
        if (attribute instanceof MaxUploadSizeExceededException) {
            // 上传文件大小异常
            msg = FILE_MAX_SIZE_MSG.get();
            log.error(I18nMessageUtil.get("i18n.file_upload_exception.a5f6"), statusCode, requestUri);
        } else if (status == HttpStatus.NOT_FOUND) {
            msg = I18nMessageUtil.get("i18n.no_resource_found.dc22");
            // 未知路由必须回 code=404：原来一律写 500，导致「地址写错」与「服务端异常」无法区分
            // （NoHandlerFoundException 那条链路本来就是 404，两条链路口径不一致，BUGS B-028）
            body.put(JsonMessage.DATA, requestUri);
        } else {
            log.error(I18nMessageUtil.get("i18n.unexpected_exception_with_details.247d"), statusCode, requestUri);
        }
        body.put(JsonMessage.MSG, msg);

        return new ResponseEntity<>(body, status);
    }

}
