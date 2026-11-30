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

/**
 * SOCKS5 请求（仅 CONNECT 语义需要的字段）
 *
 * @author bwcx_jzy
 * @since 2026/11/30
 */
public class Socks5Request {

    private final String host;
    private final int port;
    private final int command;
    private final int addressType;

    public Socks5Request(String host, int port, int command, int addressType) {
        this.host = host;
        this.port = port;
        this.command = command;
        this.addressType = addressType;
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public int getCommand() {
        return command;
    }

    public int getAddressType() {
        return addressType;
    }

    @Override
    public String toString() {
        return host + ":" + port;
    }
}
