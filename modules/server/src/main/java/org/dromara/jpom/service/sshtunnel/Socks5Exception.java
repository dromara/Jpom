/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.sshtunnel;

import java.io.IOException;

/**
 * SOCKS5 协议异常，携带需要回给客户端的应答码
 *
 * @author bwcx_jzy
 * @since 2026/11/30
 */
public class Socks5Exception extends IOException {

    private final int replyCode;

    public Socks5Exception(int replyCode, String message) {
        super(message);
        this.replyCode = replyCode;
    }

    public int getReplyCode() {
        return replyCode;
    }
}
