/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */

import axios, { loadRouterBase } from './config'
import { statusMap, statusColor } from './build-info'
import { NO_NOTIFY_KEY } from '@/utils/const'

/**
 * 流水线列表（分页，与在线构建列表同一套参数：page/limit/%name%/status/order_field）
 */
export function getPipelineList(params) {
  return axios({
    url: '/pipeline/list',
    method: 'post',
    data: params
  })
}

/**
 * 流水线分组（虚拟逻辑分组：返回当前工作空间已存在的分组名）
 * <p>
 * 与在线构建 /build/list_group_all 同一套语义，供编辑页定制下拉框作为候选项。
 * </p>
 */
export function getPipelineGroupAll() {
  return axios({
    url: '/pipeline/list_group_all',
    method: 'get'
  })
}

/**
 * 流水线详情
 */
export function getPipelineGet(params) {
  return axios({
    url: '/pipeline/get',
    method: 'post',
    data: params
  })
}

/**
 * 保存流水线
 */
export function savePipeline(params) {
  return axios({
    url: '/pipeline/save',
    method: 'post',
    data: params
  })
}

/**
 * 取流水线的 YAML 文本
 * <p>
 * 存过原文返回原文（注释与排版不丢），没存过按当前定义生成一份只读预览：
 * 第一次打开 YAML 视图不该看到空白。响应 data：{yaml, fromStore}。
 * </p>
 */
export function pipelineYamlLoad(params) {
  return axios({
    url: '/pipeline/yaml/load',
    method: 'post',
    data: params
  })
}

/**
 * 解析并校验 YAML（保存前的预检，也用于从 YAML 切回编排视图）
 * <p>
 * 校验规则与保存完全同源；成功返回 sourcesJson/stagesJson/hooksJson/optionsJson，
 * 可直接交给 /pipeline/save。
 * </p>
 */
export function pipelineYamlParse(params) {
  return axios({
    url: '/pipeline/yaml/parse',
    method: 'post',
    // 校验失败的文案由调用方就地展示（含行号与位置），不再弹全局错误通知：
    // 同一件事弹两遍会挡住用户正在改的那段文本
    headers: { [NO_NOTIFY_KEY]: 'no' },
    data: params
  })
}

/**
 * 把当前编辑态转成 YAML 文本（不落库）
 */
export function pipelineYamlDump(params) {
  return axios({
    url: '/pipeline/yaml/dump',
    method: 'post',
    data: params
  })
}

/**
 * 从仓库读取配置文件（默认 pipeline.yml）
 * <p>
 * 只读取文本，由用户确认后保存：仓库里改一行不应让线上配置悄悄变化。
 * </p>
 */
export function pipelineYamlPull(params) {
  return axios({
    url: '/pipeline/yaml/pull',
    method: 'post',
    // 失败原因要在导入弹窗里就地说明（仓库/文件/解析各有不同），不叠加全局通知
    headers: { [NO_NOTIFY_KEY]: 'no' },
    data: params
  })
}

/**
 * 删除流水线
 */
export function deletePipeline(params) {
  return axios({
    url: '/pipeline/delete',
    method: 'post',
    data: params
  })
}

/**
 * 流水线触发器地址
 * <p>
 * 响应 data：{ triggerUrl, statusUrl, id, token }；triggerUrl 为相对地址，由前端拼绝对地址。
 * 传 rest='rest' 表示重置（服务端重新生成 token，旧地址立即失效）。
 * </p>
 */
export function getTriggerUrl(params) {
  return axios({
    url: '/pipeline/trigger-url',
    method: 'post',
    data: params
  })
}

/**
 * 运行流水线
 */
export function runPipeline(params) {
  return axios({
    url: '/pipeline/run',
    method: 'post',
    data: params
  })
}

/**
 * 取消运行
 */
export function cancelPipeline(params) {
  return axios({
    url: '/pipeline/cancel',
    method: 'post',
    data: params
  })
}

/**
 * 运行记录（分页）
 */
export function getPipelineRuns(params) {
  return axios({
    url: '/pipeline/run/list',
    method: 'post',
    data: params
  })
}

/**
 * 运行的分阶段信息（阶段列表 + 索引是否可用）
 * <p>
 * 响应 data：{indexAvailable, logFileSize, stages:[{stageId,stageName,stageType,system,order,
 * status,message,startTime,endTime,duration,byteStart,byteEnd}]}。
 * indexAvailable=false 表示这是没有分阶段索引的旧运行：阶段信息从运行记录的 stagesResult 回落，
 * 不带字节区间（前端据此把阶段项置灰，只保留「全部日志」）。
 * </p>
 */
export function getPipelineRunStages(params) {
  return axios({
    url: '/pipeline/run/stage-list',
    method: 'post',
    // 旧服务端没有这个接口：失败要就地降级为「全部日志」，不叠加全局错误通知
    headers: { [NO_NOTIFY_KEY]: 'no' },
    data: params
  })
}

/**
 * 运行日志（增量读取，与在线构建 get-now-log 同一套读取器）
 * <p>
 * 参数：runId 必填；可选 stageId（只看该阶段）、byte（字节游标）、line（旧行号游标）。
 * 传 stageId/byte 时按字节区间读，响应在原有字段上多出 stageId/byte/nextByte/stageEnd/indexAvailable；
 * 不传时保持旧的行号分页行为，响应里的 line 是下一次起始行号。
 * </p>
 */
export function getPipelineRunLog(params) {
  return axios({
    url: '/pipeline/run/log',
    method: 'post',
    data: params
  })
}

/**
 * 下载运行日志（整次运行）
 */
export function downloadPipelineRunLog(runId) {
  return loadRouterBase('/pipeline/run/download-log', {
    runId: runId
  })
}

/**
 * 下载单个阶段的日志
 * <p>
 * 服务端只输出该阶段的字节区间，文件名带上阶段标识；排障时不必先下整包再自己搜。
 * </p>
 */
export function downloadPipelineStageLog(runId, stageId) {
  // 只拼真实存在的参数：undefined 会被序列化成字符串 "undefined"，服务端会当成不存在的阶段
  const params: Record<string, string> = { runId: runId }
  if (stageId) params.stageId = stageId
  return loadRouterBase('/pipeline/run/download-log', params)
}

/**
 * 下载运行产物（有产物时才展示入口；服务端支持 Range 断点续传）
 */
export function downloadPipelineArtifact(runId, stageId) {
  // 只把真实存在的参数拼进 URL：loadRouterBase 会把 undefined 序列化成字符串 "undefined"，
  // 服务端会当成一个不存在的阶段目录 → 明明有产物却报「该运行没有可下载的产物」
  const params: Record<string, string> = { runId: runId }
  if (stageId) params.stageId = stageId
  return loadRouterBase('/pipeline/run/download-artifact', params)
}

/**
 * 按上次产物重新发布（不重新构建）
 */
export function reReleasePipelineRun(params) {
  return axios({
    url: '/pipeline/run/re-release',
    method: 'post',
    data: params
  })
}

/**
 * 删除运行记录（含日志与产物，单条或逗号批量）
 */
export function deletePipelineRun(params) {
  return axios({
    url: '/pipeline/run/delete',
    method: 'post',
    data: params
  })
}

/**
 * 版本快照列表（复用在线构建的版本接口结构）
 */
export function getPipelineRunVersions(params) {
  return axios({
    url: '/pipeline/run/version-list',
    method: 'post',
    data: params
  })
}

/**
 * 快速回滚到该运行的版本
 */
export function rollbackPipelineRunVersion(params) {
  return axios({
    url: '/pipeline/run/rollback-version',
    method: 'post',
    data: params
  })
}

/**
 * 保留策略预览（将清理多少条运行 / 裁剪多少产物）
 */
export function pipelineRetentionPreview(params) {
  return axios({
    url: '/pipeline/run/retention-preview',
    method: 'post',
    data: params
  })
}

/**
 * 引用体检：本工作空间里存在失效引用（仓库/节点/项目/SSH/脚本库/脚本已被删除）的流水线
 * <p>
 * 单独一个只读接口：列表打开时调一次即可把「点进去才报错」变成列表可见；
 * 返回 key=流水线 id，value=[{kind,id,where,scope,locator}]，scope+locator 用于编辑页定位具体位置。
 * </p>
 */
export function getPipelineRefIntegrity() {
  return axios({
    url: '/pipeline/ref_integrity',
    method: 'post'
  })
}

/**
 * 事件通知（Hooks）的事件码：与服务端固定 10 个码值一一对应，顺序即展示顺序
 * <p>
 * 服务端另有 POST /pipeline/hook-events 返回同样的 [{code, desc}]，这里用固定常量便于离线渲染，
 * 码值必须与后端完全一致（run_finished 总是最后触发）。
 * </p>
 */
export const pipelineHookEventCodes = [
  // 「全部事件」：命中当前与以后新增的任何事件（后端 PipelineEvent.ALL 同义），
  // 放在第一位，避免与具体事件逐条选择
  'all',
  'run_start',
  'run_success',
  'run_failed',
  'run_cancelled',
  'run_finished',
  'stage_start',
  'stage_success',
  'stage_failed',
  'stage_skipped',
  'stage_cancelled'
]

/**
 * 事件码 → i18n key（四个语言包必须都有对应文案）
 */
export function pipelineHookEventLabelKey(code) {
  return 'i18n_pipeline_hook_event_' + code
}

/**
 * 运行状态码 → 文案/颜色：与在线构建共用同一份状态字典（不另写一套中文）
 */
export const pipelineStatusMap = statusMap
export const pipelineStatusColor = statusColor
