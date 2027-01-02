/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */

import request from './config'
import { TOKEN_HEADER_KEY, CACHE_WORKSPACE_ID } from '@/utils/const'
import { useAppStore } from '@/stores/app'
import { useUserStore } from '@/stores/user'
import { useGuideStore } from '@/stores/guide'
import { base64Encode } from '@/utils/check-type'
import { GlobalWindow } from '@/interface/common'

const jpomWindow_ = window as unknown as GlobalWindow
const baseURL = import.meta.env.JPOM_BASE_API_URL

const getRouterBase = () => {
  return jpomWindow_.routerBase === '<routerBase>' ? '' : jpomWindow_.routerBase
}

const isBase64Transport = () => {
  const value =
    jpomWindow_.transportEncryption === '<transportEncryption>' ? 'NONE' : jpomWindow_.transportEncryption || 'NONE'
  return value === 'BASE64'
}

const buildUrl = (url: string) => {
  return `${baseURL + getRouterBase() + url}`.replace(new RegExp('//', 'gm'), '/')
}

/**
 * 表单参数编码：与 axios 请求拦截器保持同一口径（传输加密开启时键和值都做 Base64 编码）
 */
const buildFormBody = (params: Record<string, any>) => {
  const search = new URLSearchParams()
  const encode = isBase64Transport()
  Object.keys(params).forEach((key) => {
    const value = params[key]
    if (value === undefined || value === null) {
      return
    }
    const formKey = encode ? base64Encode(String(key)) : String(key)
    const formValue = encode ? base64Encode(String(value)) : String(value)
    search.append(formKey, formValue)
  })
  return search.toString()
}

const buildHeaders = (contentType: string) => {
  const appStore = useAppStore()
  const userStore = useUserStore()
  const guideStore = useGuideStore()
  const headers: Record<string, string> = {
    'Content-Type': contentType,
    'Accept-Language': guideStore.getLocale()
  }
  headers[TOKEN_HEADER_KEY] = userStore.getToken()
  headers[CACHE_WORKSPACE_ID] = appStore.getWorkspaceId()
  return headers
}

/**
 * Jpom 助手入口状态：enabled / configured / permitted 均为服务端显式字段
 */
export function aiStatus() {
  return request({
    url: '/ai/status',
    method: 'post'
  })
}

/**
 * 停止进行中的对话
 * @param requestId 请求 ID（SSE start 事件返回）
 */
export function aiStop(requestId: string) {
  return request({
    url: '/ai/stop',
    method: 'post',
    data: { requestId }
  })
}

/**
 * 当前用户的会话列表（按最近消息时间倒序）
 */
export function aiSessionList() {
  return request({
    url: '/ai/session/list',
    method: 'post'
  })
}

/**
 * 会话内的消息
 * @param sessionId 会话 ID
 */
export function aiSessionMessages(sessionId: string) {
  return request({
    url: '/ai/session/messages',
    method: 'post',
    data: { sessionId }
  })
}

/**
 * 删除会话（会话及全部消息物理删除，不可恢复）
 * @param sessionId 会话 ID
 */
export function aiSessionDelete(sessionId: string) {
  return request({
    url: '/ai/session/delete',
    method: 'post',
    data: { sessionId }
  })
}

/**
 * 更新会话级模型 / 思考模式 / 系统提示词选择
 */
export function aiSessionSettings(params: {
  sessionId: string
  providerId?: string
  model?: string
  thinking?: string
  mode?: string
  systemPrompt?: string
}) {
  return request({
    url: '/ai/session/settings',
    method: 'post',
    data: params
  })
}

/**
 * 读取 Jpom 助手模型配置（API Key 只回是否已配置）
 */
export function getAiConfig() {
  return request({
    url: '/system/ai/config',
    method: 'get'
  })
}

/**
 * 保存 Jpom 助手模型配置
 * @param params enabled / baseUrl / model / apiKey / clearApiKey / rateLimitPerMinute
 */
export function saveAiConfig(params: any) {
  return request({
    url: '/system/ai/save',
    method: 'post',
    data: params
  })
}

/**
 * 拉取模型服务可用模型列表（按协议调用模型服务的 /models 接口；apiKey 为空时使用已保存的密钥）
 * @param params protocol / baseUrl / apiKey
 */
export function fetchAiModels(params: any) {
  return request({
    url: '/system/ai/models',
    method: 'post',
    data: params
  })
}

export interface AiSendStartData {
  requestId: string
  sessionId: string
  messageId: string
  providerId?: string
  model?: string
  thinking?: string
  mode?: string
}

export interface AiSendDoneData {
  requestId: string
  sessionId: string
  messageId: string
  status: string
  error: string
  reasoningContent?: string
  toolCalls?: Array<{
    id: string
    name: string
    arguments: string
    status: string
    result: string
    durationMs?: number
  }>
  inputTokens?: number
  outputTokens?: number
  compressed?: boolean
}

export interface AiSendHandlers {
  signal?: AbortSignal
  onStart?: (data: AiSendStartData) => void
  onReasoning?: (content: string) => void
  onChunk?: (content: string) => void
  onToolCall?: (data: { id: string; name: string; arguments: string }) => void
  onToolResult?: (data: { id: string; name: string; status: string; result: string }) => void
  onCompress?: (data: { summary: string; estimatedTokens: number; inputBudget: number }) => void
  onDone?: (data: AiSendDoneData) => void
}

export interface AiSendResult {
  /**
   * true：服务端返回 text/event-stream；false：返回的是普通 JSON 错误响应
   */
  streamed: boolean
  code?: number
  errorMsg?: string
  done?: AiSendDoneData | null
}

/**
 * 发起对话（原生 fetch + SSE 解析）
 * <p>
 * 该接口必须携带自定义请求头，无法使用 EventSource；按 \n\n 分帧，解析 event / data 行。
 */
export async function aiSendMessage(
  params: {
    sessionId?: string
    message: string
    providerId?: string
    model?: string
    thinking?: string
    mode?: string
    systemPrompt?: string
  },
  handlers: AiSendHandlers = {}
): Promise<AiSendResult> {
  const body: Record<string, any> = { message: params.message }
  if (params.sessionId) {
    body.sessionId = params.sessionId
  }
  if (params.providerId) {
    body.providerId = params.providerId
  }
  if (params.model) {
    body.model = params.model
  }
  if (params.thinking) {
    body.thinking = params.thinking
  }
  if (params.mode) {
    body.mode = params.mode
  }
  if (params.systemPrompt !== undefined) {
    body.systemPrompt = params.systemPrompt
  }
  const response = await fetch(buildUrl('/ai/send'), {
    method: 'POST',
    headers: buildHeaders('application/x-www-form-urlencoded; charset=UTF-8'),
    body: buildFormBody(body),
    signal: handlers.signal
  })
  const contentType = response.headers.get('content-type') || ''
  if (!contentType.includes('text/event-stream')) {
    let data: any = null
    try {
      data = await response.json()
    } catch {
      // 非 JSON 响应体按空处理
    }
    const errorMsg = data?.msg || data?.message || (response.ok ? '' : `HTTP ${response.status}`)
    return { streamed: false, code: data?.code, errorMsg }
  }
  if (!response.body) {
    return { streamed: true, done: null }
  }
  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let doneData: AiSendDoneData | null = null

  const handleFrame = (frame: string) => {
    let eventName = 'message'
    const dataLines: string[] = []
    frame.split(/\r?\n/).forEach((line) => {
      if (!line || line.startsWith(':')) {
        return
      }
      const index = line.indexOf(':')
      const field = index === -1 ? line : line.slice(0, index)
      let value = index === -1 ? '' : line.slice(index + 1)
      if (value.startsWith(' ')) {
        value = value.slice(1)
      }
      if (field === 'event') {
        eventName = value
      } else if (field === 'data') {
        dataLines.push(value)
      }
    })
    if (!dataLines.length) {
      return
    }
    let data: any
    try {
      data = JSON.parse(dataLines.join('\n'))
    } catch {
      return
    }
    if (eventName === 'start') {
      handlers.onStart?.(data)
    } else if (eventName === 'reasoning') {
      if (typeof data.content === 'string') {
        handlers.onReasoning?.(data.content)
      }
    } else if (eventName === 'chunk') {
      if (typeof data.content === 'string') {
        handlers.onChunk?.(data.content)
      }
    } else if (eventName === 'tool_call') {
      handlers.onToolCall?.(data)
    } else if (eventName === 'tool_result') {
      handlers.onToolResult?.(data)
    } else if (eventName === 'compress') {
      handlers.onCompress?.(data)
    } else if (eventName === 'done') {
      doneData = data
      handlers.onDone?.(data)
    }
  }

  for (;;) {
    const { value, done } = await reader.read()
    if (done) {
      break
    }
    buffer += decoder.decode(value, { stream: true })
    let match = /\r?\n\r?\n/.exec(buffer)
    while (match) {
      const frame = buffer.slice(0, match.index)
      buffer = buffer.slice(match.index + match[0].length)
      handleFrame(frame)
      match = /\r?\n\r?\n/.exec(buffer)
    }
  }
  buffer += decoder.decode()
  if (buffer.trim()) {
    handleFrame(buffer)
  }
  return { streamed: true, done: doneData }
}
/**
 * 模型调用日志（超级管理员可查看全部，普通用户仅本人）
 */
export function aiCallLogList(params: any) {
  return request({
    url: '/ai/call/list',
    method: 'post',
    data: params
  })
}
