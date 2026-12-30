/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
import { useAppStore } from '@/stores/app'
import { useUserStore } from '@/stores/user'

/**
 * 当前用户在某工作空间是否持有指定方法能力（服务端 /user/user-basic-info 下发的 capabilities）
 *
 * 返回值：true 具备；false 不具备（界面应置灰并说明原因与出路）；null 能力信息未知
 * （旧缓存或接口未返回，不据此禁用，服务端仍会实时校验）。
 */
export function hasCapability(method, workspaceId) {
  const userInfo = useUserStore().getUserInfo || {}
  if (userInfo.superSystemUser) {
    return true
  }
  const workspaces = userInfo.capabilities && userInfo.capabilities.workspaces
  if (!workspaces) {
    return null
  }
  const wsId = workspaceId || useAppStore().getWorkspaceId() || 'DEFAULT'
  const methods = workspaces[wsId]
  return Array.isArray(methods) && methods.indexOf(method) > -1
}

/**
 * 当前账号是否为系统管理员（含超级管理员）；null 表示用户信息尚未加载。
 * <p>
 * 系统管理入口（如系统备份触发器）只允许系统管理员操作，与后端 TriggerUrlAssembler#issueGlobal 同口径。
 * </p>
 */
export function isSystemAdmin() {
  const userInfo = useUserStore().getUserInfo || {}
  if (!userInfo.id) {
    return null
  }
  return !!userInfo.superSystemUser || !!userInfo.systemUser
}
