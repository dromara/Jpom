/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.h2db;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 「当前空间 + GLOBAL」资源的分组下拉 SQL 行为级回归测试。
 * <p>
 * 背景：{@link BaseGlobalOrWorkspaceService#listPage(jakarta.servlet.http.HttpServletRequest)} 查的是
 * {@code workspaceId in (当前空间, GLOBAL)}，但分组下拉继承了只查 {@code workspaceId = 当前空间} 的实现，
 * 于是全局仓库、全局项目上的分组「列表里看得见、下拉里选不到」（升级到 2.11.14 后用户反馈「分组少了一个」）。
 * 反证：把 {@code in (?,?)} 改回 {@code workspaceId=?}（或删掉 GLOBAL 参数）时，下面用例必须失败。
 * </p>
 *
 * @author jpom
 */
public class BaseGlobalOrWorkspaceServiceGroupTest {

    private static String sql() {
        return BaseGlobalOrWorkspaceService.buildListGroupSql("REPOSITORY", "`group`");
    }

    @Test
    public void testGroupSqlCoversGlobalWorkspace() {
        String sql = sql();
        assertEquals("select `group` from REPOSITORY where workspaceId in (?,?) group by `group`", sql);
        assertTrue(sql.contains("workspaceId in (?,?)"), "分组下拉必须与列表同口径（当前空间 + GLOBAL）：" + sql);
    }

    @Test
    public void testGroupSqlDoesNotFallBackToSingleWorkspace() {
        String sql = sql();
        assertFalse(sql.contains("workspaceId=?"), "只查当前空间会让全局数据的分组从下拉里消失：" + sql);
        assertFalse(sql.contains("workspaceId =?"), "只查当前空间会让全局数据的分组从下拉里消失：" + sql);
    }

    @Test
    public void testPlaceholderCountMatchesBoundWorkspaceIds() {
        // listGroup 绑定两个参数：当前空间 + GLOBAL，占位符数量必须一致，否则运行期报参数个数不匹配
        long placeholders = sql().chars().filter(c -> c == '?').count();
        assertEquals(2, placeholders);
    }
}
