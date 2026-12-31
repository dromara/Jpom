/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.monitor;

import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.x509.X509V3CertificateGenerator;
import org.dromara.jpom.model.data.MonitorModel;
import org.junit.jupiter.api.Test;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.security.auth.x500.X500Principal;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SSL 证书到期检查器单测（剩余天数纯函数、非 TLS 服务握手失败、本地 TLS 成功握手）
 *
 * @author jpom
 * @since 2026/12/31
 */
public class SslMonitorCheckerTest {

    @Test
    public void testCalculateDaysLeft() {
        long now = 1700000000000L;
        long oneDay = TimeUnit.DAYS.toMillis(1);
        assertEquals(10, SslMonitorChecker.calculateDaysLeft(now + 10 * oneDay, now));
        assertEquals(10, SslMonitorChecker.calculateDaysLeft(now + 10 * oneDay + TimeUnit.HOURS.toMillis(12), now));
        assertEquals(-1, SslMonitorChecker.calculateDaysLeft(now - 1, now));
        assertEquals(-2, SslMonitorChecker.calculateDaysLeft(now - 2 * oneDay, now));
        assertEquals(0, SslMonitorChecker.calculateDaysLeft(now, now));
    }

    @Test
    public void testCertificateResultExpiring() {
        long now = 1700000000000L;
        long notAfter = now + TimeUnit.DAYS.toMillis(10);
        MonitorModel.MonitorTarget target = new MonitorModel.MonitorTarget();
        target.setName("api 证书");
        target.setHost("example.com");
        target.setExpireDays(30);
        MonitorCheckResult result = SslMonitorChecker.certificateResult(target, "example.com", 443, notAfter, now);
        assertFalse(result.isOk());
        assertEquals("example.com:443", result.getTargetKey());
        assertEquals("api 证书", result.getTargetName());
        assertNotNull(result.getTitle());
        assertNotNull(result.getContent());
        assertEquals(10, result.getMetrics().getLongValue("daysLeft"));
        assertEquals(notAfter, result.getMetrics().getLongValue("expireTime"));
    }

    @Test
    public void testCertificateResultOkAndBoundary() {
        long now = 1700000000000L;
        MonitorModel.MonitorTarget target = new MonitorModel.MonitorTarget();
        target.setHost("example.com");
        target.setExpireDays(30);
        long okNotAfter = now + TimeUnit.DAYS.toMillis(31);
        MonitorCheckResult okResult = SslMonitorChecker.certificateResult(target, "example.com", 443, okNotAfter, now);
        assertTrue(okResult.isOk());
        assertEquals(31, okResult.getMetrics().getLongValue("daysLeft"));
        assertEquals("example.com:443", okResult.getTargetName());

        long boundaryNotAfter = now + TimeUnit.DAYS.toMillis(30);
        MonitorCheckResult boundary = SslMonitorChecker.certificateResult(target, "example.com", 443, boundaryNotAfter, now);
        assertFalse(boundary.isOk());
        assertEquals(30, boundary.getMetrics().getLongValue("daysLeft"));
    }

    @Test
    public void testHandshakeFailureAgainstNonTlsServer() throws Exception {
        try (ServerSocket serverSocket = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))) {
            int port = serverSocket.getLocalPort();
            Thread acceptThread = new Thread(() -> {
                try (Socket socket = serverSocket.accept()) {
                    socket.close();
                } catch (Exception e) {
                    // 忽略
                }
            });
            acceptThread.start();
            SslMonitorChecker checker = new SslMonitorChecker();
            MonitorModel.MonitorTarget target = new MonitorModel.MonitorTarget();
            target.setHost("127.0.0.1");
            target.setPort(port);
            target.setExpireDays(30);
            target.setTimeoutSeconds(1);
            MonitorModel model = new MonitorModel();
            model.targets(Collections.singletonList(target));
            List<MonitorCheckResult> results = checker.check(model);
            acceptThread.join(5000);
            assertEquals(1, results.size());
            MonitorCheckResult result = results.get(0);
            assertFalse(result.isOk());
            assertNotNull(result.getTitle());
            assertNotNull(result.getContent());
            assertTrue(result.getContent().length() <= 300);
            assertFalse(result.getContent().contains("\n"));
        }
    }

    @Test
    public void testSuccessfulHandshakeReadsCertificateDaysLeft() throws Exception {
        long now = System.currentTimeMillis();
        Date notBefore = new Date(now - TimeUnit.HOURS.toMillis(1));
        // 证书到期约 10 天后（多留 12 小时，避免处理耗时导致整天数向下取整为 9）
        Date notAfter = new Date(now + TimeUnit.DAYS.toMillis(10) + TimeUnit.HOURS.toMillis(12));
        KeyStore keyStore = createServerKeyStore(notBefore, notAfter);
        KeyManagerFactory keyManagerFactory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keyManagerFactory.init(keyStore, "changeit".toCharArray());
        SSLContext serverContext = SSLContext.getInstance("TLS");
        serverContext.init(keyManagerFactory.getKeyManagers(), null, null);
        SSLServerSocket serverSocket = (SSLServerSocket) serverContext.getServerSocketFactory()
            .createServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        int port = serverSocket.getLocalPort();
        AtomicBoolean running = new AtomicBoolean(true);
        Thread acceptThread = new Thread(() -> {
            while (running.get()) {
                try (SSLSocket socket = (SSLSocket) serverSocket.accept()) {
                    socket.startHandshake();
                    InputStream inputStream = socket.getInputStream();
                    while (inputStream.read() != -1) {
                        // 等待客户端关闭连接
                    }
                } catch (Exception e) {
                    if (!running.get()) {
                        break;
                    }
                }
            }
        });
        acceptThread.start();
        try {
            SslMonitorChecker checker = new SslMonitorChecker();
            MonitorModel okModel = sslModel("127.0.0.1", port, 1);
            MonitorCheckResult okResult = checker.check(okModel).get(0);
            assertTrue(okResult.isOk());
            assertNotNull(okResult.getMetrics());
            assertEquals(10, okResult.getMetrics().getLongValue("daysLeft"));
            assertTrue(okResult.getMetrics().getLongValue("expireTime") > 0);
            assertNotNull(okResult.getContent());
            MonitorModel expiringModel = sslModel("127.0.0.1", port, 30);
            MonitorCheckResult expiringResult = checker.check(expiringModel).get(0);
            assertFalse(expiringResult.isOk());
            assertNotNull(expiringResult.getTitle());
            assertNotNull(expiringResult.getContent());
        } finally {
            running.set(false);
            try {
                serverSocket.close();
            } catch (Exception e) {
                // 忽略
            }
            acceptThread.join(5000);
        }
    }

    private static MonitorModel sslModel(String host, int port, int expireDays) {
        MonitorModel.MonitorTarget target = new MonitorModel.MonitorTarget();
        target.setHost(host);
        target.setPort(port);
        target.setExpireDays(expireDays);
        target.setTimeoutSeconds(1);
        MonitorModel model = new MonitorModel();
        model.targets(Collections.singletonList(target));
        return model;
    }

    private static KeyStore createServerKeyStore(Date notBefore, Date notAfter) throws Exception {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        KeyPairGenerator keyPairGenerator = KeyPairGenerator.getInstance("RSA");
        keyPairGenerator.initialize(2048);
        KeyPair keyPair = keyPairGenerator.generateKeyPair();
        X509V3CertificateGenerator certificateGenerator = new X509V3CertificateGenerator();
        X500Principal dn = new X500Principal("CN=localhost");
        certificateGenerator.setSerialNumber(BigInteger.valueOf(System.currentTimeMillis()));
        certificateGenerator.setIssuerDN(dn);
        certificateGenerator.setSubjectDN(dn);
        certificateGenerator.setNotBefore(notBefore);
        certificateGenerator.setNotAfter(notAfter);
        certificateGenerator.setPublicKey(keyPair.getPublic());
        certificateGenerator.setSignatureAlgorithm("SHA256withRSA");
        certificateGenerator.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
        certificateGenerator.addExtension(Extension.extendedKeyUsage, false, new ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth));
        X509Certificate certificate = certificateGenerator.generate(keyPair.getPrivate(), "BC");
        KeyStore keyStore = KeyStore.getInstance(KeyStore.getDefaultType());
        keyStore.load(null, null);
        keyStore.setKeyEntry("server", keyPair.getPrivate(), "changeit".toCharArray(), new Certificate[]{certificate});
        return keyStore;
    }
}
