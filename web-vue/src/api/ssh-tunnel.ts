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
 * SSH 隧道（端口转发）api
 *
 * 接口约定（全部 POST，统一返回 { code: 200, data: ... }）：
 * - /node/ssh-tunnel/list        分页列表
 * - /node/ssh-tunnel/item        单条详情
 * - /node/ssh-tunnel/save        保存（新增/编辑）
 * - /node/ssh-tunnel/delete      删除（先停止）
 * - /node/ssh-tunnel/operate     启动 / 停止 / 重启
 * - /node/ssh-tunnel/status      单条或批量状态
 * - /node/ssh-tunnel/list-group  分组下拉
 */
import { IResponse } from '@/interface/request'
import axios from './config'

/**
 * 转发类型：本机监听 → 远端目标 / 远端监听 → 本机目标 / 本机 SOCKS5
 */
export type SshTunnelType = 'LOCAL' | 'REMOTE' | 'DYNAMIC'

/**
 * 隧道状态
 */
export type SshTunnelStatus = 'RUNNING' | 'STOPPED' | 'ERROR'

/**
 * 隧道实体
 */
export interface SshTunnelModel {
  id: string
  name: string
  group: string
  workspaceId: string
  /**
   * 关联的工作空间 SSH 记录 id
   */
  sshId: string
  /**
   * 机器 SSH 资产 id（服务端按 sshId 解析，前端传值无效）
   */
  machineSshId: string
  type: SshTunnelType
  /**
   * 监听地址（LOCAL / DYNAMIC 为本机绑定地址，REMOTE 由目标机 sshd 决定）
   */
  listenAddress: string
  listenPort: number
  targetHost: string
  targetPort: number
  autoStart: boolean
  remark: string
  lastStatus: SshTunnelStatus
  lastStatusMsg: string
  lastStartTime: number
  lastStopTime: number
  /**
   * SSH 记录名称（服务端回填）
   */
  sshName: string
  modifyTime: number
}

/**
 * 保存参数
 */
export interface SshTunnelSaveParams {
  id?: string
  name: string
  group?: string
  sshId: string
  type: SshTunnelType
  listenAddress?: string
  listenPort: number
  targetHost?: string
  targetPort?: number
  autoStart?: boolean
  remark?: string
}

/**
 * 列表查询条件（名称/分组按 Jpom 通用过滤协议转换为 %field%）
 */
export function toSshTunnelPageQuery(params: {
  page?: number
  limit?: number
  name?: string
  group?: string
}): Record<string, string | number> {
  const data: Record<string, string | number> = {
    page: params.page || 1,
    limit: params.limit || 10
  }
  if (params.name) {
    data['%name%'] = params.name
  }
  if (params.group) {
    data['%group%'] = params.group
  }
  return data
}

/**
 * 隧道列表
 */
export function getSshTunnelList(params: {
  page?: number
  limit?: number
  name?: string
  group?: string
}): Promise<IResponse<{ result: SshTunnelModel[]; total: number }>> {
  return axios({
    url: '/node/ssh-tunnel/list',
    method: 'post',
    data: toSshTunnelPageQuery(params)
  })
}

/**
 * 隧道详情
 */
export function getSshTunnelItem(id: string): Promise<IResponse<SshTunnelModel>> {
  return axios({
    url: '/node/ssh-tunnel/item',
    method: 'post',
    data: { id }
  })
}

/**
 * 保存隧道
 */
export function saveSshTunnel(params: SshTunnelSaveParams): Promise<IResponse<string>> {
  return axios({
    url: '/node/ssh-tunnel/save',
    method: 'post',
    data: params
  })
}

/**
 * 删除隧道（服务端会先停止）
 */
export function deleteSshTunnel(id: string): Promise<IResponse<string>> {
  return axios({
    url: '/node/ssh-tunnel/delete',
    method: 'post',
    data: { id }
  })
}

/**
 * 启动 / 停止 / 重启
 */
export function operateSshTunnel(params: {
  id: string
  opt: 'start' | 'stop' | 'restart'
}): Promise<IResponse<{ status: SshTunnelStatus; message: string; listenPort: number }>> {
  return axios({
    url: '/node/ssh-tunnel/operate',
    method: 'post',
    data: params
  })
}

/**
 * 实时状态（单条 id 或批量 ids）
 */
export function getSshTunnelStatus(params: {
  id?: string
  ids?: string[] | string
}): Promise<IResponse<Record<string, { status: SshTunnelStatus; message: string }>>> {
  const data: { id?: string; ids?: string } = {}
  if (params.id) {
    data.id = params.id
  }
  if (params.ids) {
    data.ids = typeof params.ids === 'string' ? params.ids : JSON.stringify(params.ids)
  }
  return axios({
    url: '/node/ssh-tunnel/status',
    method: 'post',
    data
  })
}

/**
 * 分组列表
 */
export function getSshTunnelGroupList(): Promise<IResponse<string[]>> {
  return axios({
    url: '/node/ssh-tunnel/list-group',
    method: 'post'
  })
}
