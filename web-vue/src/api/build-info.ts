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
import { loadRouterBase } from './config'

/**
 * 支持「版本快照 / 快速回滚」的发布方式（与服务端 BuildVersionService#supportsSnapshot 同一组码值）
 * <p>
 * 1 = 节点分发、2 = 项目、7 = SSH 项目；其余发布方式（SSH / 本地命令 / Docker 镜像 / FTP / 文件中心）
 * 是把产物直接推到任意目标，没有版本落点，前端据此禁用开关与回滚入口。
 * </p>
 */
export const VERSION_SNAPSHOT_RELEASE_METHODS = [1, 2, 7]

/**
 * 构建列表
 * @param {
 *  group: 分组名称
 * } params
 */
export function getBuildList(params, loading) {
  return axios({
    url: '/build/list',
    method: 'post',
    data: params,
    headers: {
      loading: loading === false ? 'no' : ''
    }
  })
}

/**
 * 构建详情
 * @param {
 *
 * } params
 */
export function getBuildGet(params) {
  return axios({
    url: '/build/get',
    method: 'get',
    params
  })
}

/**
 * 构建环境变量
 * @param {
 *
 * } params
 */
export function getBuildEnvironment(params) {
  return axios({
    url: '/build/manage/environment',
    method: 'post',
    data: params
  })
}

/**
 * 构建分组
 */
export function getBuildGroupAll() {
  return axios({
    url: '/build/list_group_all',
    method: 'get'
  })
}

/**
 * 获取仓库分支信息
 * @param {
 *  repositoryId: 仓库id
 * } params
 */
export function getBranchList(params) {
  return axios({
    url: '/build/branch-list',
    method: 'post',
    timeout: 0,
    data: params,
    headers: {}
  })
}

/**
 * 编辑构建信息
 * @param {
 *  id: 构建 ID
 *  name: 构建名称
 *  group: 分组名称
 *  branchName: 分支名称
 *  branchTagName: 标签
 *  script: 构建命令
 *  resultDirFile: 构建产物目录
 *  releaseMethod: 发布方法
 *  extraData: 额外信息 JSON 字符串
 *  repostitoryId: 仓库信息
 * } params
 */
export function editBuild(params) {
  const data = {
    id: params.id,
    name: params.name,
    repositoryId: params.repositoryId,
    resultDirFile: params.resultDirFile,
    script: params.script,
    releaseMethod: params.releaseMethod,
    branchName: params.branchName,
    branchTagName: params.branchTagName,
    group: params.group,
    repoType: params.repoType,
    // 其他参数
    extraData: params.extraData,
    webhook: params.webhook,
    autoBuildCron: params.autoBuildCron,
    buildMode: params.buildMode,
    aliasCode: params.aliasCode,
    resultKeepDay: params.resultKeepDay,
    buildEnvParameter: params.buildEnvParameter,
    // 构建节点：空表示 Server 本机构建（老行为），新增字段，老服务端忽略此参数
    buildNodeId: params.buildNodeId || ''
  }
  return axios({
    url: '/build/edit',
    method: 'post',
    data
  })
}

/**
 * 可作为构建节点的节点列表（当前工作空间 + GLOBAL）
 *
 * 后端未就绪/接口不可用时由调用方降级为「本机（Server）」，因此这里带上 tip: no，
 * 避免每次打开构建编辑页都弹一次接口错误提示。
 *
 * @returns {Promise<IResponse<Array<{
 *  id: string, name: string, machineId: string, engine: string,
 *  online: boolean, buildEnabled: number, buildMaxConcurrency: number
 * }>>>}
 */
export function getBuildNodeList() {
  return axios({
    url: '/build/node/list',
    method: 'get',
    headers: {
      tip: 'no'
    }
  })
}

/**
 * 删除构建信息
 * @param {*} id
 */
export function deleteBuild(id) {
  return axios({
    url: '/build/delete',
    method: 'post',
    data: { id }
  })
}

export function deleteatchBuild(data) {
  return axios({
    url: '/build/batch-delete',
    method: 'post',
    data: data
  })
}

/**
 * 获取触发器地址
 * @param {*} id
 */
export function getTriggerUrl(data) {
  return axios({
    url: '/build/trigger/url',
    method: 'post',
    data: data
  })
}

// /**
//  * 重置触发器
//  * @param {*} id
//  */
// export function resetTrigger(id) {
//   return axios({
//     url: "/build/trigger/rest",
//     method: "post",
//     data: { id },
//   });
// }

/**
 * 清理构建
 * @param {*} id
 */
export function clearBuid(id) {
  return axios({
    url: '/build/clean-source',
    method: 'post',
    data: { id }
  })
}

/**
 * 查看构建日志
 * @param {JSON} params {
 *  id: 构建 ID
 *  buildId: 构建任务 ID
 *  line: 需要获取的行号 1 开始
 * }
 */
export function loadBuildLog(params) {
  return axios({
    url: '/build/manage/get-now-log',
    method: 'post',
    data: params,
    headers: {
      tip: 'no',
      loading: 'no'
    }
  })
}

/**
 * 开始构建
 * @param {*} id
 */
export function startBuild(data) {
  return axios({
    url: '/build/manage/start',
    method: 'post',
    data: data
  })
}

/**
 * 停止构建
 * @param {*} id
 */
export function stopBuild(id) {
  return axios({
    url: '/build/manage/cancel',
    method: 'post',
    data: { id }
  })
}

/**
 * 构建历史
 * @param {
 *  buildDataId: 构建任务 ID
 *  status: 状态
 * } params
 */
export function geteBuildHistory(params) {
  return axios({
    url: '/build/history/history_list.json',
    method: 'post',
    data: params
  })
}

/**
 * 下载构建日志
 * @param {*} logId
 */
export function downloadBuildLog(logId) {
  return loadRouterBase('/build/history/download_log', {
    logId: logId
  })
}

/**
 * 下载构建产物
 * @param {*} logId
 */
export function downloadBuildFile(logId) {
  return loadRouterBase('/build/history/download_file', {
    logId: logId
  })
}

/**
 * 下载构建产物
 * @param {*} logId
 */
export function downloadBuildFileByBuild(id, numberId) {
  return loadRouterBase('/build/history/download_file_by_build', {
    buildId: id,
    buildNumberId: numberId
  })
}

/**
 * 回滚（重新发布）
 * @param {*} logId
 * @returns
 */
export function rollback(logId) {
  return axios({
    url: '/build/manage/reRelease',
    method: 'post',
    data: { logId }
  })
}

/**
 * 查询构建历史在节点的版本快照
 * @param {
 *  logId: 构建历史 ID
 * } params
 */
export function getBuildVersionList(params) {
  return axios({
    url: '/build/manage/version-list',
    method: 'post',
    data: params
  })
}

/**
 * 快速回滚（切换节点本地版本，不重新传输产物）
 * @param {
 *  logId: 构建历史 ID
 *  restart: 切换后是否重启项目
 * } params
 */
export function rollbackBuildVersion(params) {
  return axios({
    url: '/build/manage/rollback-version',
    method: 'post',
    data: params
  })
}

/**
 * 删除构建历史记录
 * @param {*} logId
 */
export function deleteBuildHistory(logId) {
  return axios({
    url: '/build/history/delete_log.json',
    method: 'post',
    data: { logId }
  })
}

export function sortItem(params) {
  return axios({
    url: '/build/sort-item',
    method: 'get',
    params: params
  })
}

export const statusMap = {
  1: t('i18n_32493aeef9'),
  2: t('i18n_641796b655'),
  3: t('i18n_41298f56a3'),
  4: t('i18n_0baa0e3fc4'),
  5: t('i18n_2fff079bc7'),
  6: t('i18n_250688d7c9'),
  7: t('i18n_b4fc1ac02c'),
  8: t('i18n_979b7d10b0'),
  9: t('i18n_81afd9e713'),
  10: t('i18n_8160b4be4e'),
  // 取消中（2.11.16 追加）：已受理取消、等待进程树退出，必须与「已取消」区分展示
  11: t('i18n_2c7b0a61f3')
}
export const statusColor = {
  1: 'orange',
  2: 'green',
  3: 'red',
  4: 'orange',
  5: 'green',
  6: 'red',
  7: '',
  8: 'blue',
  9: 'orange',
  10: 'red',
  11: 'blue'
}

export const releaseMethodMap = {
  0: t('i18n_a189314b9e'),
  1: t('i18n_ae6838c0e6'),
  2: t('i18n_31ecc0e65b'),
  3: 'SSH',
  4: t('i18n_b71a7e6aab'),
  5: t('i18n_9136e1859a'),
  6: 'FTP',
  7: t('i18n_8215da30b4'),
  // 8 = 文件中心（产物存入 系统管理 → 文件中心，不落到节点/项目）
  8: t('i18n_pipeline_target_file_storage')
}

export const triggerBuildTypeMap = {
  0: t('i18n_2a3e7f5c38'),
  1: t('i18n_4696724ed3'),
  2: t('i18n_72ebfe28b0'),
  3: t('i18n_31070fd376')
}

export const buildModeMap = {
  0: t('i18n_69c3b873c1'),
  1: t('i18n_685e5de706'),
  2: t('i18n_c6f399f36c')
}

/**
 * 容器构建依赖插件（uses: java/maven/node/go/gradle/python3）当前可下载的版本
 *
 * 服务端有界并行抓取各插件的版本目录（总预算 10s），单个插件超时降级为内置推荐版本并标记 degraded。
 *
 * @param params { plugin?: string, refresh?: boolean } 不传 plugin 返回全部插件；
 *  refresh=true 时要求服务端清空元数据与版本缓存后重新读取 sources.json（含外部配置）
 */
export function getDockerPluginVersions(params) {
  return axios({
    url: '/build/docker/plugin-versions',
    method: 'get',
    params
  })
}

/**
 * 实时探测某个插件版本在各个镜像源的可用性
 * @param params { plugin: string, version: string }
 */
export function probeDockerPluginVersion(params) {
  return axios({
    url: '/build/docker/plugin-version-probe',
    method: 'get',
    params
  })
}
