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

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * SOCKS5 协议编解码
 * <p>
 * 动态转发（ssh -D 等价）没有第三方库可用，握手与请求解析是自研代码，
 * 这里锁住报文格式与错误应答码，避免客户端拿到「连不上」却看不出原因。
 *
 * @author bwcx_jzy
 * @since 2026/11/30
 */
class Socks5ProtocolTest {

    private DataInputStream input(byte[] bytes) {
        return new DataInputStream(new ByteArrayInputStream(bytes));
    }

    private DataInputStream input(int... values) {
        byte[] bytes = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            bytes[i] = (byte) values[i];
        }
        return new DataInputStream(new ByteArrayInputStream(bytes));
    }

    @Test
    void handshakeRepliesNoAuth() throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buffer);
        boolean ok = Socks5Protocol.handshake(this.input(0x05, 0x01, 0x00), out);
        Assertions.assertTrue(ok);
        Assertions.assertArrayEquals(new byte[]{0x05, 0x00}, buffer.toByteArray());
    }

    @Test
    void handshakeRejectsOtherVersion() throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buffer);
        boolean ok = Socks5Protocol.handshake(this.input(0x04, 0x01, 0x00), out);
        Assertions.assertFalse(ok);
        Assertions.assertArrayEquals(new byte[]{0x05, (byte) 0xFF}, buffer.toByteArray());
    }

    @Test
    void handshakeRejectsEmptyMethodList() {
        Assertions.assertThrows(IOException.class, () -> Socks5Protocol.handshake(this.input(0x05, 0x00), new DataOutputStream(new ByteArrayOutputStream())));
    }

    @Test
    void readIpv4ConnectRequest() throws IOException {
        Socks5Request request = Socks5Protocol.readRequest(this.input(0x05, 0x01, 0x00, 0x01, 1, 2, 3, 4, 0x00, 0x50));
        Assertions.assertEquals("1.2.3.4", request.getHost());
        Assertions.assertEquals(80, request.getPort());
        Assertions.assertEquals(Socks5Protocol.CMD_CONNECT, request.getCommand());
    }

    @Test
    void readDomainConnectRequest() throws IOException {
        byte[] domain = "db.internal".getBytes(StandardCharsets.UTF_8);
        byte[] payload = new byte[4 + 1 + domain.length + 2];
        payload[0] = 0x05;
        payload[1] = 0x01;
        payload[2] = 0x00;
        payload[3] = 0x03;
        payload[4] = (byte) domain.length;
        System.arraycopy(domain, 0, payload, 5, domain.length);
        payload[5 + domain.length] = 0x14;
        payload[6 + domain.length] = (byte) 0x33;
        Socks5Request request = Socks5Protocol.readRequest(this.input(payload));
        Assertions.assertEquals("db.internal", request.getHost());
        Assertions.assertEquals(5171, request.getPort());
    }

    @Test
    void readIpv6ConnectRequest() throws IOException {
        byte[] payload = new byte[4 + 16 + 2];
        payload[0] = 0x05;
        payload[1] = 0x01;
        payload[2] = 0x00;
        payload[3] = 0x04;
        // ::1
        payload[4 + 15] = 0x01;
        payload[20] = 0x00;
        payload[21] = 0x16;
        Socks5Request request = Socks5Protocol.readRequest(this.input(payload));
        Assertions.assertEquals("0:0:0:0:0:0:0:1", request.getHost());
        Assertions.assertEquals(22, request.getPort());
    }

    @Test
    void unsupportedAddressTypeCarriesReplyCode() {
        Socks5Exception exception = Assertions.assertThrows(Socks5Exception.class,
            () -> Socks5Protocol.readRequest(this.input(0x05, 0x01, 0x00, 0x09)));
        Assertions.assertEquals(Socks5Protocol.REP_ADDRESS_UNSUPPORTED, exception.getReplyCode());
    }

    @Test
    void bindAndUdpCommandsAreNotConnect() throws IOException {
        // BIND(0x02) 与 UDP ASSOCIATE(0x03) 都要被上层按「不支持」应答
        Socks5Request bind = Socks5Protocol.readRequest(this.input(0x05, 0x02, 0x00, 0x01, 1, 2, 3, 4, 0x00, 0x50));
        Assertions.assertNotEquals(Socks5Protocol.CMD_CONNECT, bind.getCommand());
        Socks5Request udp = Socks5Protocol.readRequest(this.input(0x05, 0x03, 0x00, 0x01, 1, 2, 3, 4, 0x00, 0x50));
        Assertions.assertNotEquals(Socks5Protocol.CMD_CONNECT, udp.getCommand());
    }

    @Test
    void replyLayoutIsFixed() throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        Socks5Protocol.writeReply(new DataOutputStream(buffer), Socks5Protocol.REP_CONNECTION_REFUSED);
        Assertions.assertArrayEquals(new byte[]{0x05, 0x05, 0x00, 0x01, 0, 0, 0, 0, 0, 0}, buffer.toByteArray());
    }
}
