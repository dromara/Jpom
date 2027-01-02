/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */

import { aiStatus } from '@/api/ai'

/**
 * Jpom 助手入口状态：全部使用服务端显式字段（enabled / configured / permitted）
 * 未加载完成或接口异常时一律按不可用处理（入口隐藏）
 */
export const useAiStore = defineStore('ai', {
  state: () => ({
    status: {
      enabled: false,
      configured: false,
      permitted: false,
      providers: [],
      prompts: [],
      defaultProviderId: '',
      defaultModel: '',
      systemPrompt: '',
      builtinPrompt: '',
      thinking: 'off',
      contextWindow: 32000,
      compressionEnabled: true,
      compressionThreshold: 80,
      compressionKeepMessages: 6,
      historyLimit: 20,
      maxTokens: 1024,
      temperature: 0.7
    },
    loaded: false,
    loading: false,
    requestSeq: 0
  }),
  actions: {
    async loadStatus() {
      const seq = ++this.requestSeq
      this.loading = true
      try {
        const res = await aiStatus()
        if (seq !== this.requestSeq) {
          return
        }
        if (res.code === 200 && res.data) {
          this.status = {
            enabled: res.data.enabled === true,
            configured: res.data.configured === true,
            permitted: res.data.permitted === true,
            providers: Array.isArray(res.data.providers) ? res.data.providers : [],
            prompts: Array.isArray(res.data.prompts) ? res.data.prompts : [],
            defaultProviderId: res.data.defaultProviderId || '',
            defaultModel: res.data.defaultModel || '',
            systemPrompt: res.data.systemPrompt || '',
            builtinPrompt: res.data.builtinPrompt || '',
            thinking: res.data.thinking || 'off',
            contextWindow: res.data.contextWindow || 32000,
            compressionEnabled: res.data.compressionEnabled !== false,
            compressionThreshold: res.data.compressionThreshold || 80,
            compressionKeepMessages: res.data.compressionKeepMessages || 6,
            historyLimit: res.data.historyLimit || 20,
            maxTokens: res.data.maxTokens || 1024,
            temperature: typeof res.data.temperature === 'number' ? res.data.temperature : 0.7
          }
          this.loaded = true
        } else {
          this.status = {
            enabled: false,
            configured: false,
            permitted: false,
            providers: [],
            prompts: [],
            defaultProviderId: '',
            defaultModel: '',
            systemPrompt: '',
            builtinPrompt: '',
            thinking: 'off',
            contextWindow: 32000,
            compressionEnabled: true,
            compressionThreshold: 80,
            compressionKeepMessages: 6,
            historyLimit: 20,
            maxTokens: 1024,
            temperature: 0.7
          }
          this.loaded = false
        }
      } catch {
        if (seq !== this.requestSeq) {
          return
        }
        // 状态未知时不显示入口，服务端仍会独立校验权限
        this.status = { enabled: false, configured: false, permitted: false }
        this.loaded = false
      } finally {
        if (seq === this.requestSeq) {
          this.loading = false
        }
      }
    },
    /**
     * 强制刷新入口状态：登录后、切换工作空间、保存模型配置后调用
     */
    async refreshStatus() {
      this.loaded = false
      await this.loadStatus()
    }
  }
})
