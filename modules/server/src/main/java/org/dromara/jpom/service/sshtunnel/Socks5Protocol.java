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

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;

/**
 * SOCKS5 协议（RFC 1928）最小实现：握手 + CONNECT 请求解析 + 应答
 * <p>
 * 只做 CONNECT（BIND / UDP ASSOCIATE 明确不支持），结构与解析分开便于单测。
 *
 * @author bwcx_jzy
 * @since 2026/11/30
 */
public final class Socks5Protocol {

    public static final int VERSION = 0x05;
    public static final int AUTH_NO_AUTH = 0x00;
    public static final int CMD_CONNECT = 0x01;
    public static final int ATYP_IPV4 = 0x01;
    public static final int ATYP_DOMAIN = 0x03;
    public static final int ATYP_IPV6 = 0x04;

    public static final int REP_SUCCESS = 0x00;
    public static final int REP_FAILURE = 0x01;
    public static final int REP_CONNECTION_REFUSED = 0x05;
    public static final int REP_COMMAND_UNSUPPORTED = 0x07;
    public static final int REP_ADDRESS_UNSUPPORTED = 0x08;

    /**
     * 单次握手可接受的最大方法数（防御异常输入）
     */
    public static final int MAX_METHODS = 16;

    private Socks5Protocol() {
    }

    /**
     * 读取客户端问候并回复「无需认证」
     *
     * @param in  输入
     * @param out 输出
     * @return true 握手成功；false 版本不支持（已按协议回复）
     * @throws IOException 读取失败或方法数异常
     */
    public static boolean handshake(DataInputStream in, DataOutputStream out) throws IOException {
        int version = in.readUnsignedByte();
        int methodCount = in.readUnsignedByte();
        if (methodCount <= 0 || methodCount > MAX_METHODS) {
            throw new IOException("invalid socks5 method count: " + methodCount);
        }
        byte[] methods = new byte[methodCount];
        in.readFully(methods);
        if (version != VERSION) {
            out.write(new byte[]{VERSION, (byte) 0xFF});
            out.flush();
            return false;
        }
        // 固定「无需认证」：代理只对绑定地址开放，认证交给网络边界
        out.write(new byte[]{VERSION, (byte) AUTH_NO_AUTH});
        out.flush();
        return true;
    }

    /**
     * 读取请求
     *
     * @param in 输入
     * @return 请求
     * @throws IOException 协议错误（{@link Socks5Exception} 携带应答码）
     */
    public static Socks5Request readRequest(DataInputStream in) throws IOException {
        int version = in.readUnsignedByte();
        if (version != VERSION) {
            throw new Socks5Exception(REP_FAILURE, "invalid socks5 version: " + version);
        }
        int command = in.readUnsignedByte();
        // RSV
        in.readUnsignedByte();
        int addressType = in.readUnsignedByte();
        String host;
        switch (addressType) {
            case ATYP_IPV4: {
                byte[] address = new byte[4];
                in.readFully(address);
                host = InetAddress.getByAddress(address).getHostAddress();
                break;
            }
            case ATYP_IPV6: {
                byte[] address = new byte[16];
                in.readFully(address);
                host = InetAddress.getByAddress(address).getHostAddress();
                break;
            }
            case ATYP_DOMAIN: {
                int length = in.readUnsignedByte();
                if (length <= 0) {
                    throw new Socks5Exception(REP_ADDRESS_UNSUPPORTED, "empty domain");
                }
                byte[] domain = new byte[length];
                in.readFully(domain);
                host = new String(domain, StandardCharsets.UTF_8);
                break;
            }
            default:
                throw new Socks5Exception(REP_ADDRESS_UNSUPPORTED, "unsupported address type: " + addressType);
        }
        int port = in.readUnsignedShort();
        return new Socks5Request(host, port, command, addressType);
    }

    /**
     * 回写应答（绑定地址固定回 0.0.0.0:0，客户端不使用该字段）
     *
     * @param out 输出
     * @param rep 应答码
     * @throws IOException 写入失败
     */
    public static void writeReply(DataOutputStream out, int rep) throws IOException {
        out.write(new byte[]{VERSION, (byte) rep, 0x00, (byte) ATYP_IPV4, 0, 0, 0, 0, 0, 0});
        out.flush();
    }
}
