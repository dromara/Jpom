/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
import axios from '@/api/config'

/**
 * 授权条目列表（不传 workspaceId 时取当前工作空间）
 */
export function whitelistList(params) {
  return axios({
    url: '/system/assets/whitelist/list',
    method: 'post',
    data: params
  })
}

/**
 * 聚合列表：按作用域 + 用途把多值合并成一组
 */
export function whitelistGrouped(params) {
  return axios({
    url: '/system/assets/whitelist/grouped',
    method: 'post',
    data: params
  })
}

/**
 * 机器视图：当前空间绑定机器的状态与生效条目计数
 */
export function whitelistMatrix(params) {
  return axios({
    url: '/system/assets/whitelist/matrix',
    method: 'post',
    data: params
  })
}

/**
 * 当前空间的 SSH/FTP 通道及其生效授权
 */
export function whitelistChannels(params) {
  return axios({
    url: '/system/assets/whitelist/channels',
    method: 'post',
    data: params
  })
}

/**
 * 保存授权条目（values 支持多行，按作用域 + 用途整组替换；冲突逐台返回）
 */
export function whitelistSave(params) {
  return axios({
    url: '/system/assets/whitelist/save',
    method: 'post',
    data: params
  })
}

/**
 * 删除授权条目
 */
export function whitelistDelete(params) {
  return axios({
    url: '/system/assets/whitelist/delete',
    method: 'get',
    params: params
  })
}

/**
 * 解析结果（生效条目 + 下发快照）
 */
export function whitelistResolve(params) {
  return axios({
    url: '/system/assets/whitelist/resolve',
    method: 'post',
    data: params
  })
}

/**
 * 下发到机器
 */
export function whitelistPush(params) {
  return axios({
    url: '/system/assets/whitelist/push',
    method: 'post',
    data: params
  })
}

/**
 * 读取插件端现状并标记漂移
 */
export function whitelistRefresh(params) {
  return axios({
    url: '/system/assets/whitelist/refresh',
    method: 'post',
    data: params
  })
}

/**
 * 用途/作用域选项
 */
export function whitelistOptions() {
  return axios({
    url: '/system/assets/whitelist/options',
    method: 'get'
  })
}
