/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */

/**
 * 跳转到「配置管理 → 授权管理」并携带定位参数。
 * <p>
 * 调用方必须先关闭自己所在的弹窗/抽屉，否则跳转后覆盖层仍在，用户会以为没有跳转。
 * 统一入口避免各页面各写一套 query 名称。
 * </p>
 *
 * @param router 路由实例
 * @param options workspaceId / usage / tab
 * @returns {Promise} 路由跳转结果
 */
export function openGrantManage(router, options = {}) {
  const { workspaceId, usage, tab } = options
  const query = {}
  if (workspaceId) {
    query.workspaceId = workspaceId
  }
  if (usage) {
    query.usage = usage
  }
  query.tab = tab || (isChannelUsage(usage) ? 'channels' : 'entries')
  return router.push({ path: '/system/assets/whitelist', query })
}

/**
 * 是否 SSH/FTP 通道用途
 *
 * @param usage 用途
 * @returns {boolean} 通道用途
 */
export function isChannelUsage(usage) {
  return /^(SSH|FTP)_/.test(String(usage || ''))
}
