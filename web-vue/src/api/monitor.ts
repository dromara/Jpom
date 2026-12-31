/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */

import { t } from '@/i18n'
import axios from './config'

// 监控列表
export function getMonitorList(params) {
  return axios({
    url: '/monitor/getMonitorList',
    method: 'post',
    data: params
  })
}

/**
 * 编辑监控
 * @param {
 *  id: 监控 ID
 *  name: 监控名称
 *  status: 状态
 *  autoRestart: 是否自动重启
 *  cycle: 监控周期
 *  projects: 监控项目
 *  notifyUser: 报警联系人
 * } params
 */
export function editMonitor(params) {
  return axios({
    url: '/monitor/updateMonitor',
    method: 'post',
    data: params
  })
}

/**
 * 修改监控状态
 * @param {
 *  id: 监控 ID
 *  status: 状态 true | false
 *  type: 状态类型 status | restart
 * } params
 */
export function changeMonitorStatus(params) {
  return axios({
    url: '/monitor/changeStatus',
    method: 'post',
    data: params
  })
}

/**
 * 删除监控
 * @param {*} id
 */
export function deleteMonitor(id) {
  return axios({
    url: '/monitor/deleteMonitor',
    method: 'post',
    data: { id }
  })
}

/**
 * 监控日志
 * @param {
 *  page: 页码
 *  limit: 每页条数
 *  nodeId: 节点 ID
 *  notifyStatus: 通知状态
 * } params
 */
export function getMonitorLogList(params) {
  return axios({
    url: '/monitor/list_data.json',
    method: 'post',
    data: params
  })
}

/**
 * 立即检测单个监控目标（不入库、不改告警状态）
 * @param {
 *  monitorType: 监控类型 project/http/ssl/port/node
 *  target: 单个目标 JSON 字符串
 * } params
 */
export function testMonitorTarget(params) {
  return axios({
    url: '/monitor/testMonitorTarget',
    method: 'post',
    data: params
  })
}

/**
 * 监控检测历史（分页）
 * @param {
 *  page: 页码
 *  limit: 每页条数
 *  monitorId: 监控 ID
 *  monitorType: 监控类型
 *  targetKey: 目标标识
 *  status: 状态 1 正常 0 异常
 *  startTime: 开始时间（毫秒时间戳）
 *  endTime: 结束时间（毫秒时间戳）
 * } params
 */
export function getMonitorCheckLog(params) {
  return axios({
    url: '/monitor/getMonitorCheckLog',
    method: 'post',
    data: params
  })
}

/**
 * 监控检测曲线数据（按时间升序）
 * @param {
 *  monitorId: 监控 ID
 *  targetKey: 目标标识（可选）
 *  hours: 最近 N 小时（默认 24，最大 168）
 * } params
 */
export function getMonitorCheckChart(params) {
  return axios({
    url: '/monitor/getMonitorCheckChart',
    method: 'post',
    data: params
  })
}

/** 监控类型与展示文案的 i18n key 映射（空/未知按 project 处理） */
export const MONITOR_TYPE_I18N = {
  project: 'i18n_d2ff1a1655',
  http: 'i18n_f6f8c2221d',
  ssl: 'i18n_bcbdb02617',
  port: 'i18n_4bc3fb4b21',
  node: 'i18n_45215e93e2'
}

/** 归一化监控类型：空/未知返回 project */
export function normalizeMonitorType(monitorType) {
  return MONITOR_TYPE_I18N[monitorType] ? monitorType : 'project'
}

/** 解析目标 JSON（非法或空返回空数组） */
export function parseMonitorTargets(targets) {
  if (!targets) {
    return []
  }
  try {
    const list = typeof targets === 'string' ? JSON.parse(targets) : targets
    return Array.isArray(list) ? list : []
  } catch (e) {
    return []
  }
}

/** 计算目标标识（与检测历史记录里的 targetKey 对齐） */
export function monitorTargetKey(monitorType, target) {
  if (!target) {
    return ''
  }
  switch (normalizeMonitorType(monitorType)) {
    case 'http':
      return target.url || ''
    case 'ssl':
      return `${target.host || ''}:${target.port || 443}`
    case 'port':
      return `${target.host || ''}:${target.port || 80}`
    case 'node':
      return target.nodeId || ''
    default:
      return ''
  }
}

/**
 * 操作监控日志列表
 */
export function getMonitorOperateLogList() {
  return axios({
    url: '/monitor_user_opt/list_data',
    method: 'post'
  })
}

/**
 * 操作类型列表
 * @returns
 */
export function getMonitorOperateTypeList() {
  return axios({
    url: '/monitor_user_opt/type_data',
    method: 'post'
  })
}

/**
 * 编辑操作监控
 * @param {
 *  id: ID
 *  name: 名称
 *  status: 状态 => on 表示开启
 *  notifyUser: 通知用户 json 字符串
 *  monitorUser： 监控用户 json 字符串
 *  monitorOpt: 监控操作 json 字符串
 * } params
 * @returns
 */
export function editMonitorOperate(params) {
  return axios({
    url: '/monitor_user_opt/update',
    method: 'post',
    data: params
  })
}

/**
 * 删除操作监控
 * @param {*} id
 * @returns
 */
export function deleteMonitorOperate(id) {
  return axios({
    url: '/monitor_user_opt/delete',
    method: 'post',
    data: { id }
  })
}

export const notifyStyle = {
  0: t('i18n_4a0e9142e7'),
  1: t('i18n_3bc5e602b2'),
  2: t('i18n_ff17b9f9cd'),
  3: 'webhook',
  4: t('i18n_feishu')
}
