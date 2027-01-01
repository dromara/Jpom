/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * H2 旧版本文件格式自动迁移的行为测试。
 */
class H2LegacyMigrationTest {

    @Test
    void migrateLegacyDatabase(@TempDir Path dir) throws Exception {
        File dbFile = dir.resolve("Server.mv.db").toFile();
        String path = dir.resolve("Server").toAbsolutePath().toString();
        String url = "jdbc:h2:" + path + ";CACHE_SIZE=10240;MODE=MYSQL;LOCK_TIMEOUT=10000";
        createLegacyDatabase(url, "jpom", "jpom");

        // 新版 H2 直接打开旧库：必须命中旧文件格式错误（否则迁移逻辑不会被触发）
        SQLException openError = null;
        try (Connection ignored = DriverManager.getConnection(url, "jpom", "jpom")) {
            fail("新版 H2 不应能直接打开 2.1.214 创建的库");
        } catch (SQLException e) {
            openError = e;
        }
        assertTrue(H2LegacyMigration.isLegacyFileFormat(openError), "应识别为旧版本文件格式：" + openError.getMessage());

        H2LegacyMigration.migrate(dbFile, url, "jpom", "jpom");

        // 迁移后新驱动可读，且行数与旧库一致
        try (Connection conn = DriverManager.getConnection(url, "jpom", "jpom");
             Statement statement = conn.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM \"PUBLIC\".\"USER_INFO\"")) {
            rs.next();
            assertEquals(2L, rs.getLong(1));
        }
        // 旧库备份目录存在且含原始文件
        File[] backups = dir.toFile().listFiles((d, name) -> name.startsWith("backup-legacy-"));
        assertTrue(backups != null && backups.length > 0, "应生成旧库备份目录");
        assertTrue(new File(backups[0], "Server.mv.db").exists(), "备份目录应含原始 Server.mv.db");
    }

    @Test
    void nonLegacyExceptionNotTreatedAsLegacy() {
        assertTrue(!H2LegacyMigration.isLegacyFileFormat(new SQLException("some other error")));
    }

    /** 用打包进来的 2.1.214 旧驱动建一个旧格式数据库 */
    private void createLegacyDatabase(String url, String user, String password) throws Exception {
        Path jar = Files.createTempFile("h2-legacy-test-", ".jar");
        try (InputStream in = H2LegacyMigrationTest.class.getClassLoader().getResourceAsStream("h2-legacy/h2-2.1.214.jar")) {
            if (in == null) {
                throw new IllegalStateException("缺少旧版 h2 驱动资源 h2-legacy/h2-2.1.214.jar");
            }
            Files.copy(in, jar, StandardCopyOption.REPLACE_EXISTING);
        }
        try (URLClassLoader loader = new URLClassLoader(new URL[]{jar.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            Driver driver = (Driver) loader.loadClass("org.h2.Driver").getDeclaredConstructor().newInstance();
            Properties props = new Properties();
            props.setProperty("user", user);
            props.setProperty("password", password);
            try (Connection conn = driver.connect(url, props); Statement st = conn.createStatement()) {
                st.execute("CREATE TABLE \"PUBLIC\".\"USER_INFO\" (\"ID\" VARCHAR(50) PRIMARY KEY, \"NAME\" VARCHAR(50))");
                st.execute("INSERT INTO \"PUBLIC\".\"USER_INFO\" (\"ID\",\"NAME\") VALUES ('u1','n1'),('u2','n2')");
                st.execute("CREATE TABLE \"PUBLIC\".\"WORKSPACE_INFO\" (\"ID\" VARCHAR(50) PRIMARY KEY)");
                st.execute("INSERT INTO \"PUBLIC\".\"WORKSPACE_INFO\" (\"ID\") VALUES ('w1')");
            }
        }
    }
}
