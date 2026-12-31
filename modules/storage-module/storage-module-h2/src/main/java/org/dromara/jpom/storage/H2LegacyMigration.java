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

import cn.hutool.core.date.DatePattern;
import cn.hutool.core.date.DateTime;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.io.IoUtil;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.system.JpomRuntimeException;
import org.h2.tools.RunScript;

import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * H2 旧版本数据库文件（2.1.x 及更早的 MVStore 文件格式）自动迁移。
 * <p>
 * 背景：H2 2.2+ 提高了 MVStore 文件格式版本，新版驱动打不开 2.1.x 创建的 {@code Server.mv.db}
 * （{@code Unsupported database file version} / {@code The write format 2 is smaller than the supported format 3}）。
 * 这里用打包时附带的旧版驱动（仅迁移用，隔离 ClassLoader 加载）执行 {@code SCRIPT} 导出 SQL，
 * 再用当前驱动 {@code RUNSCRIPT} 导入到新的数据库文件，校验关键表行数一致后原子替换，
 * 原库在 {@code db/backup-legacy-<yyyyMMddHHmmss>/} 留备份，失败则不动原库。
 *
 * @author bwcx_jzy
 */
@Slf4j
public final class H2LegacyMigration {

    /** 打包时复制进 classes 的旧版 H2 驱动（仅用于导出 SQL） */
    private static final String LEGACY_DRIVER_RESOURCE = "h2-legacy/h2-2.1.214.jar";
    private static final String BACKUP_DIR_PREFIX = "backup-legacy-";
    private static final String MV_SUFFIX = ".mv.db";

    private H2LegacyMigration() {
    }

    /**
     * 判断异常是否属于「旧 H2 数据库文件格式」导致的打开失败。
     *
     * @param throwable 打开数据库时的异常
     * @return true 属于旧文件格式（可自动迁移）
     */
    public static boolean isLegacyFileFormat(Throwable throwable) {
        Throwable cause = throwable;
        while (cause != null) {
            String message = cause.getMessage();
            if (message != null
                    && (message.contains("Unsupported database file version")
                    || message.contains("smaller than the supported format"))) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }

    /**
     * 迁移旧版 H2 数据库文件到当前 H2 可读格式。
     * <p>原库文件只有在迁移 + 校验全部成功后才被替换；失败时原库保持不变。</p>
     *
     * @param dbFile   当前数据库文件（如 data/db/Server.mv.db）
     * @param dbUrl    当前数据库 URL（jdbc:h2:...）
     * @param user     数据库账号
     * @param password 数据库密码
     */
    public static void migrate(File dbFile, String dbUrl, String user, String password) {
        File dbDir = dbFile.getParentFile();
        String fileName = dbFile.getName();
        String base = fileName.substring(0, fileName.length() - MV_SUFFIX.length());
        String dbPath = new File(dbDir, base).getAbsolutePath();
        String urlPrefix = "jdbc:h2:" + dbPath;
        if (!StrUtil.startWith(dbUrl, urlPrefix)) {
            throw new JpomRuntimeException(StrUtil.format(I18nMessageUtil.get("i18n.h2_legacy_migration_failed.4b1e"), dbDir.getAbsolutePath()));
        }
        String params = dbUrl.substring(urlPrefix.length());
        String tempPath = dbPath + ".migrate";
        String tempUrl = "jdbc:h2:" + tempPath + params;
        File tempDbFile = new File(dbDir, base + ".migrate" + MV_SUFFIX);
        String timestamp = DateTime.now().toString(DatePattern.PURE_DATETIME_PATTERN);
        File backupDir = new File(dbDir, BACKUP_DIR_PREFIX + timestamp);
        File exportSql = new File(backupDir, base + "-legacy-export.sql");
        File legacyJar = null;
        long begin = System.currentTimeMillis();
        int tableCount;
        try {
            FileUtil.mkdir(backupDir);
            FileUtil.copy(dbFile, new File(backupDir, fileName), true);
            File traceFile = new File(dbDir, base + ".trace.db");
            if (traceFile.exists()) {
                FileUtil.copy(traceFile, new File(backupDir, traceFile.getName()), true);
            }
            legacyJar = extractLegacyDriver();
            try (URLClassLoader legacyLoader = new URLClassLoader(
                    new URL[]{legacyJar.toURI().toURL()}, ClassLoader.getPlatformClassLoader())) {
                // 1) 旧版驱动导出 SQL
                Class<?> scriptClass = legacyLoader.loadClass("org.h2.tools.Script");
                Method main = scriptClass.getMethod("main", String[].class);
                main.invoke(null, (Object) new String[]{"-url", dbUrl, "-user", user, "-password", password, "-script", exportSql.getAbsolutePath()});
                if (!exportSql.exists() || exportSql.length() == 0) {
                    throw new IllegalStateException("legacy script export produced no data");
                }
                // 2) 当前驱动导入到临时数据库文件
                RunScript.execute(tempUrl, user, password, exportSql.getAbsolutePath(), StandardCharsets.UTF_8, false);
                // 3) 校验：旧库可读的表在临时新库里行数一致
                tableCount = verify(legacyLoader, dbUrl, tempUrl, user, password);
            }
            // 4) 原子替换（原库已备份）
            Files.move(tempDbFile.toPath(), dbFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            log.info(StrUtil.format(I18nMessageUtil.get("i18n.h2_legacy_migration_done.8f2a"),
                    tableCount, backupDir.getAbsolutePath(), System.currentTimeMillis() - begin));
        } catch (Exception e) {
            log.error(StrUtil.format(I18nMessageUtil.get("i18n.h2_legacy_migration_failed.4b1e"), backupDir.getAbsolutePath()), e);
            throw new JpomRuntimeException(StrUtil.format(I18nMessageUtil.get("i18n.h2_legacy_migration_failed.4b1e"), backupDir.getAbsolutePath()), e);
        } finally {
            deleteQuietly(new File(dbDir, base + ".migrate" + ".trace.db"));
            deleteQuietly(tempDbFile);
            deleteQuietly(exportSql);
            deleteQuietly(legacyJar);
        }
    }

    /**
     * 抽取随包附带的旧版 H2 驱动到临时文件（隔离加载，避免与当前 H2 冲突）。
     */
    private static File extractLegacyDriver() throws Exception {
        try (InputStream stream = H2LegacyMigration.class.getClassLoader().getResourceAsStream(LEGACY_DRIVER_RESOURCE)) {
            if (stream == null) {
                throw new IllegalStateException("legacy h2 driver resource missing: " + LEGACY_DRIVER_RESOURCE);
            }
            File file = File.createTempFile("jpom-h2-legacy-", ".jar");
            FileUtil.writeFromStream(stream, file, true);
            return file;
        }
    }

    /**
     * 按旧库的结构逐表比对新库行数；返回比较过的表数量。
     */
    private static int verify(URLClassLoader legacyLoader, String oldUrl, String newUrl, String user, String password) throws Exception {
        Class<?> driverClass = legacyLoader.loadClass("org.h2.Driver");
        Driver legacyDriver = (Driver) driverClass.getDeclaredConstructor().newInstance();
        Properties props = new Properties();
        props.setProperty("user", user);
        props.setProperty("password", password);
        Map<String, Long> oldCounts = new LinkedHashMap<>();
        try (Connection oldConn = legacyDriver.connect(oldUrl, props)) {
            List<String> tables = new ArrayList<>();
            try (ResultSet rs = oldConn.getMetaData().getTables(null, "PUBLIC", "%", new String[]{"TABLE"})) {
                while (rs.next()) {
                    tables.add(rs.getString("TABLE_NAME"));
                }
            }
            for (String table : tables) {
                oldCounts.put(table, count(oldConn, table));
            }
        }
        try (Connection newConn = DriverManager.getConnection(newUrl, user, password)) {
            for (Map.Entry<String, Long> entry : oldCounts.entrySet()) {
                long newCount = count(newConn, entry.getKey());
                if (newCount != entry.getValue()) {
                    throw new IllegalStateException(StrUtil.format("table {} row count mismatch: legacy={} migrated={}",
                            entry.getKey(), entry.getValue(), newCount));
                }
            }
        }
        return oldCounts.size();
    }

    private static long count(Connection connection, String table) throws SQLException {
        String sql = "SELECT COUNT(*) FROM \"PUBLIC\".\"" + table + "\"";
        try (Statement statement = connection.createStatement(); ResultSet rs = statement.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private static void deleteQuietly(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        try {
            FileUtil.del(file);
        } catch (Exception ignored) {
            // ignore
        }
    }
}
