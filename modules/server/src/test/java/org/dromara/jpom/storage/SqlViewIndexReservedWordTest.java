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

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.db.IStorageSqlBuilderService;
import org.dromara.jpom.db.TableViewIndexData;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 索引 DDL 的列名必须加反引号。
 * <p>
 * 事故背景：{@code index.all.v1.3.csv} 给 WHITELIST_GRANT 建 {@code (workspaceId,usage)} 索引，
 * 而 {@code USAGE} 是 MySQL / MariaDB 的保留字；不加引号时 {@code ALTER TABLE ... ADD INDEX (usage)}
 * 直接语法错误，Jpom 在数据库初始化阶段就中断，MySQL 部署升级后服务起不来（H2 不报错所以单测/本地都没暴露）。
 * 本用例遍历 sql-view 里全部索引声明，逐个断言列名被反引号包裹，防止再新增「保留字列」时复现。
 * </p>
 *
 * @author jpom
 * @since 2.11.16.1
 */
public class SqlViewIndexReservedWordTest {

    /**
     * 读取 classpath 下的 sql-view 索引声明文件
     *
     * @return 索引声明行（不含表头）
     */
    private List<String> indexRows() {
        URL url = SqlViewIndexReservedWordTest.class.getResource("/sql-view");
        Assertions.assertNotNull(url, "sql-view 资源目录不存在");
        File dir = FileUtil.file(url);
        List<File> files = new ArrayList<>(FileUtil.loopFiles(dir, file -> StrUtil.startWith(file.getName(), "index.")));
        Assertions.assertFalse(files.isEmpty(), "未找到 index.*.csv");
        List<String> rows = new ArrayList<>();
        for (File file : files) {
            List<String> lines = FileUtil.readLines(file, StandardCharsets.UTF_8);
            for ( String line : lines) {
                if (StrUtil.isBlank(line) || StrUtil.startWith(line, "indexType")) {
                    continue;
                }
                rows.add(line);
            }
        }
        return rows;
    }

    private TableViewIndexData parse(String line) {
        List<String> cells = StrUtil.splitTrim(line, StrUtil.COMMA);
        Assertions.assertEquals(4, cells.size(), "索引声明列数不正确：" + line);
        TableViewIndexData data = new TableViewIndexData();
        data.setIndexType(cells.get(0));
        data.setTableName(cells.get(1));
        data.setName(cells.get(2));
        data.setField(cells.get(3));
        return data;
    }

    private void assertQuoted(String dialect, IStorageSqlBuilderService builder, String line) {
        TableViewIndexData data = this.parse(line);
        String sql = builder.generateIndexSql(Collections.singletonList(data));
        for (String field : StrUtil.splitTrim(data.getField(), "+")) {
            Assertions.assertTrue(sql.contains("`" + field + "`"),
                dialect + " 索引列名未加反引号：" + field + " => " + sql);
        }
        // 保留字裸奔会直接让 MySQL 语法错误，单独点出来，失败信息更直观
        for (String reserved : new String[]{"usage", "value", "order", "group", "key", "desc"}) {
            Assertions.assertFalse(sql.replace("`" + reserved + "`", "").matches("(?is).*[\\(,\\s]" + reserved + "\\s*[,\\)].*"),
                dialect + " 索引 DDL 出现未加引号的保留字 " + reserved + " => " + sql);
        }
    }

    @Test
    public void mysqlAndMariadbIndexFieldsAreQuoted() {
        MysqlTableBuilderImpl mysql = new MysqlTableBuilderImpl();
        MariadbTableBuilderImpl mariadb = new MariadbTableBuilderImpl();
        List<String> rows = this.indexRows();
        Assertions.assertFalse(rows.isEmpty());
        for (String line : rows) {
            this.assertQuoted("MySQL", mysql, line);
            this.assertQuoted("MariaDB", mariadb, line);
        }
    }

    @Test
    public void whitelistSpaceUsageIndexIsQuoted() {
        // 2.11.16.1-beta 的实际事故行：usage 是 MySQL 保留字
        String line = "ADD,WHITELIST_GRANT,WL_GRANT_SPACE_USAGE,workspaceId+usage";
        this.assertQuoted("MySQL", new MysqlTableBuilderImpl(), line);
        this.assertQuoted("MariaDB", new MariadbTableBuilderImpl(), line);
    }

    /**
     * 各方言索引 DDL 对列名的处理必须对「保留字列」安全：
     * MySQL/MariaDB 加反引号、达梦加双引号、PostgreSQL 小写（保留字不受限）、H2 原样（保留字不受限）。
     * 这条用例把口径写死，新增方言或改 DDL 拼接方式时会立刻暴露。
     */
    @Test
    public void allDialectsHandleReservedWordField() {
        String line = "ADD,WHITELIST_GRANT,WL_GRANT_SPACE_USAGE,workspaceId+usage";
        TableViewIndexData data = this.parse(line);

        String mysql = new MysqlTableBuilderImpl().generateIndexSql(Collections.singletonList(data));
        Assertions.assertTrue(mysql.contains("`usage`"), "MySQL 必须用反引号：" + mysql);

        String mariadb = new MariadbTableBuilderImpl().generateIndexSql(Collections.singletonList(data));
        Assertions.assertTrue(mariadb.contains("`usage`"), "MariaDB 必须用反引号：" + mariadb);

        String dameng = new DamengTableBuilderImpl().generateIndexSql(Collections.singletonList(data));
        String damengQuoted = String.valueOf('"') + "usage" + '"';
        Assertions.assertTrue(dameng.contains(damengQuoted), "达梦必须用双引号大写：" + dameng);

        String postgres = new PostgresqlTableBuilderImpl().generateIndexSql(Collections.singletonList(data));
        Assertions.assertTrue(postgres.toLowerCase().contains("usage"), "PostgreSQL 列名应存在：" + postgres);

        String h2 = new H2TableBuilderImpl().generateIndexSql(Collections.singletonList(data));
        Assertions.assertTrue(h2.toLowerCase().contains("usage"), "H2 列名应存在：" + h2);
    }
}
