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

import org.dromara.jpom.db.AbstractMysqlCompatibleTableBuilder;
import org.dromara.jpom.db.DbExtConfig;

/**
 * MySQL 方言：语法实现见 {@link AbstractMysqlCompatibleTableBuilder}。
 *
 * @author bwcx_jzy
 * @since 2023/1/5
 */
public class MysqlTableBuilderImpl extends AbstractMysqlCompatibleTableBuilder {

    @Override
    public DbExtConfig.Mode mode() {
        return DbExtConfig.Mode.MYSQL;
    }
}
