/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.ipregion;

import cn.hutool.core.io.FileUtil;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.service.system.SystemParametersServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockMultipartFile;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * IP 归属地服务行为测试（使用 ip2region 官方小样本 xdb）
 *
 * @author jpom
 * @since 2026-12-29
 */
public class IpRegionServiceTest {

    private File tempDir;
    private IpRegionConfig config;
    private SystemParametersServer parametersServer;

    @BeforeEach
    public void setUp() throws IOException {
        tempDir = Files.createTempDirectory("ip-region-test").toFile();
        parametersServer = Mockito.mock(SystemParametersServer.class);
        config = new IpRegionConfig();
        Mockito.when(parametersServer.getConfigDefNewInstance(IpRegionConfig.ID, IpRegionConfig.class)).thenReturn(config);
    }

    @AfterEach
    public void tearDown() {
        FileUtil.del(tempDir);
    }

    private IpRegionService service() {
        return new IpRegionService(parametersServer) {
            @Override
            protected File dataDir() {
                return tempDir;
            }
        };
    }

    private static MockMultipartFile fixture(String name) throws IOException {
        try (InputStream in = IpRegionServiceTest.class.getResourceAsStream("/ip2region/" + name)) {
            assertNotNull(in, "fixture not found: " + name);
            return new MockMultipartFile("file", name, "application/octet-stream", in);
        }
    }

    @Test
    public void testFormatRegion() {
        assertEquals("中国 广东省 深圳市 电信", IpRegionService.formatRegion("中国|广东省|深圳市|电信|CN"));
        assertEquals("Australia Queensland", IpRegionService.formatRegion("Australia|Queensland|0|0|AU"));
        assertEquals("Reserved", IpRegionService.formatRegion("Reserved|Reserved|Reserved|0|0"));
        assertEquals("", IpRegionService.formatRegion(null));
        assertEquals("", IpRegionService.formatRegion(""));
    }

    @Test
    public void testSearchWithoutDatabase() {
        IpRegionService service = service();
        assertEquals("", service.search("1.0.1.1"));
        assertEquals("本机地址", service.search("127.0.0.1"));
        assertEquals("内网地址", service.search("192.168.30.1"));
        assertEquals("内网地址", service.search("10.0.0.1"));
        assertEquals("保留地址", service.search("0.0.0.0"));
        assertEquals("", service.search(null));
        assertEquals("", service.search("not-an-ip"));
        assertFalse(service.status().getBooleanValue("loaded"));
    }

    @Test
    public void testImportAndSearch() throws Exception {
        IpRegionService service = service();
        service.importFile(fixture("ip2region_v4.xdb"), "v4");
        service.importFile(fixture("ip2region_v6.xdb"), "v6");
        assertEquals("中国 福建省 福州市 中国电信", service.search("1.0.1.1"));
        assertEquals("中国 广东省 深圳市 电信", service.search("240e:3b7:3272:d8d0::1"));
        assertEquals("", service.search("8.8.8.8"));
        assertEquals("保留地址", service.search("0.1.2.3"));
        assertEquals("本机地址", service.search("127.0.0.1"));
        assertEquals("内网地址", service.search("192.168.30.1"));
        assertEquals("", service.search("bad-ip"));
        JSONObject status = service.status();
        assertTrue(status.getBooleanValue("loaded"));
        JSONObject v4 = status.getJSONObject("v4");
        assertTrue(v4.getBooleanValue("exists"));
        assertTrue(v4.getBooleanValue("valid"));
        JSONObject v6 = status.getJSONObject("v6");
        assertTrue(v6.getBooleanValue("exists"));
        assertTrue(v6.getBooleanValue("valid"));
    }

    @Test
    public void testImportInvalidKeepsOld() throws Exception {
        IpRegionService service = service();
        service.importFile(fixture("ip2region_v4.xdb"), "v4");
        String before = service.search("1.0.1.1");
        try {
            MockMultipartFile bad = new MockMultipartFile("file", "bad.xdb", "application/octet-stream", "not-xdb".getBytes());
            service.importFile(bad, "v4");
            fail("invalid xdb should be rejected");
        } catch (IllegalArgumentException | IllegalStateException expected) {
            // expected
        }
        assertEquals(before, service.search("1.0.1.1"));
    }

    @Test
    public void testImportWrongVersionKeepsOld() throws Exception {
        IpRegionService service = service();
        service.importFile(fixture("ip2region_v4.xdb"), "v4");
        try {
            service.importFile(fixture("ip2region_v4.xdb"), "v6");
            fail("version mismatch should be rejected");
        } catch (IllegalArgumentException | IllegalStateException expected) {
            // expected
        }
        assertTrue(new File(tempDir, "ip2region_v4.xdb").exists());
        assertFalse(new File(tempDir, "ip2region_v6.xdb").exists());
        assertEquals("中国 福建省 福州市 中国电信", service.search("1.0.1.1"));
    }

    @Test
    public void testImportBackupOld() throws Exception {
        IpRegionService service = service();
        service.importFile(fixture("ip2region_v4.xdb"), "v4");
        service.importFile(fixture("ip2region_v4.xdb"), "v4");
        assertTrue(new File(tempDir, "ip2region_v4.xdb.bak").exists());
        assertEquals("中国 福建省 福州市 中国电信", service.search("1.0.1.1"));
    }

    @Test
    public void testUpdateFailureKeepsOld() throws Exception {
        config.setV4Url("http://127.0.0.1:1/ip2region_v4.xdb");
        config.setV6Url("");
        IpRegionService service = service();
        service.importFile(fixture("ip2region_v4.xdb"), "v4");
        assertTrue(service.updateNow());
        long deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(10);
        while (service.status().getBooleanValue("updating") && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        assertFalse(service.status().getBooleanValue("updating"));
        assertEquals("中国 福建省 福州市 中国电信", service.search("1.0.1.1"));
        JSONObject status = service.status();
        assertFalse(status.getBooleanValue("lastUpdateSuccess"));
        assertTrue(status.getLongValue("lastUpdateTime") > 0);
        assertFalse(status.getString("lastUpdateMessage").isEmpty());
    }

    @Test
    public void testUpdateWithoutUrlRecordsFailure() throws Exception {
        config.setV4Url("");
        config.setV6Url("");
        IpRegionService service = service();
        service.importFile(fixture("ip2region_v4.xdb"), "v4");
        assertTrue(service.updateNow());
        long deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(5);
        while (service.status().getBooleanValue("updating") && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        JSONObject status = service.status();
        assertFalse(status.getBooleanValue("lastUpdateSuccess"));
        assertTrue(status.getLongValue("lastUpdateTime") > 0);
        assertFalse(status.getString("lastUpdateMessage").isEmpty());
        assertEquals("中国 福建省 福州市 中国电信", service.search("1.0.1.1"));
    }
}