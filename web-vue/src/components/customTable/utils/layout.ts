/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */

import { TableLayoutType } from '../types'

/**
 * 读取某个表格上次使用的视图模式（表格 / 卡片）。
 *
 * 为什么要这个：`CustomTable` 自己会从 localStorage 恢复用户上次切到的视图，
 * 但页面若也维护一份 `layoutType`（用于决定某些按钮渲染），两边就会不同源。
 * 页面初始化时用这个函数取一次真实值，后续再靠 `@change-table-layout` 回写。
 *
 * 存储 key 公式与 `components/customTable/index.vue` 保持一致：`table:catch__<userId>__<tableName>`。
 */
export function readTableLayout(tableName: string, userId?: string | number): TableLayoutType {
  if (typeof localStorage === 'undefined' || !tableName) {
    return 'table'
  }
  try {
    const key = `table:catch__${userId || ''}__${tableName}`
    const raw = localStorage.getItem(key)
    const config = raw ? JSON.parse(raw) : null
    return config && config.layout === 'card' ? 'card' : 'table'
  } catch {
    return 'table'
  }
}
