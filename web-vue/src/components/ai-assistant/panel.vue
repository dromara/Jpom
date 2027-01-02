<!--

    Copyright (c) 2019 Of Him Code Technology Studio
    Jpom is licensed under Mulan PSL v2.
    You can use this software according to the terms and conditions of the Mulan PSL v2.
    You may obtain a copy of Mulan PSL v2 at:
    			http://license.coscl.org.cn/MulanPSL2
    THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
    See the Mulan PSL v2 for more details.

-->
<template>
  <div class="ai-panel" :class="{ 'ai-panel--page': pageMode }">
      <div class="ai-drawer-body">
        <div v-if="!permitted" class="ai-empty">
          <a-empty :description="$t('i18n_ai_assistant_no_permission')" />
        </div>
        <div v-else-if="!configured" class="ai-empty">
          <a-empty :description="$t('i18n_ai_assistant_not_configured')">
            <a-button type="primary" @click="goConfig">{{ $t('i18n_ai_assistant_go_config') }}</a-button>
          </a-empty>
        </div>
        <div v-else class="ai-chat-layout">
          <aside class="ai-sidebar">
            <div class="ai-sidebar-title">{{ $t('i18n_ai_assistant_session_list') }}</div>
            <div class="ai-session-list">
              <a-spin :spinning="sessionLoading">
                <Conversations
                  :items="conversationItems"
                  :active-key="currentSessionId"
                  :menu="conversationMenu"
                  :creation="conversationCreation"
                  @active-change="onConversationActiveChange"
                />
                <a-empty v-if="!sessions.length" :description="$t('i18n_ai_assistant_session_empty')" />
              </a-spin>
            </div>
          </aside>
          <section class="ai-chat">
            <div class="ai-toolbar">
              <a-space wrap>
                <a-select
                  v-model:value="selectedProviderId"
                  :placeholder="$t('i18n_ai_assistant_provider')"
                  style="width: 150px"
                  @change="onProviderChange"
                >
                  <a-select-option v-for="item in providers" :key="item.id" :value="item.id">
                    {{ item.name }}
                  </a-select-option>
                </a-select>
                <a-select
                  v-model:value="selectedModel"
                  :placeholder="$t('i18n_ai_assistant_model')"
                  style="width: 190px"
                  @change="onModelChange"
                >
                  <a-select-option v-for="item in selectedProviderModels" :key="item.id" :value="item.id">
                    {{ item.name || item.id }}
                  </a-select-option>
                </a-select>
                <a-select
                  v-model:value="thinking"
                  style="width: 120px"
                  :disabled="!thinkingSupported"
                  :title="thinkingSupported ? '' : $t('i18n_ai_assistant_thinking_unsupported')"
                  @change="onThinkingChange"
                >
                  <a-select-option value="off">{{ $t('i18n_ai_assistant_thinking_off') }}</a-select-option>
                  <a-select-option value="low">{{ $t('i18n_ai_assistant_thinking_low') }}</a-select-option>
                  <a-select-option value="medium">{{ $t('i18n_ai_assistant_thinking_medium') }}</a-select-option>
                  <a-select-option value="high">{{ $t('i18n_ai_assistant_thinking_high') }}</a-select-option>
                </a-select>
                <a-select v-model:value="mode" style="width: 130px" @change="onModeChange">
                  <a-select-option value="readonly">{{ $t('i18n_ai_assistant_mode_readonly') }}</a-select-option>
                  <a-select-option value="operate">{{ $t('i18n_ai_assistant_mode_operate') }}</a-select-option>
                </a-select>
                <a-button @click="openPromptModal">{{ $t('i18n_ai_assistant_prompt_config') }}</a-button>
              </a-space>
            </div>
            <div ref="messageListRef" class="ai-message-list">
              <a-empty v-if="!messages.length" :description="$t('i18n_ai_assistant_message_empty')" />
              <Bubble
                v-for="(message, index) in messages"
                :key="message.id || index"
                class="ai-message"
                :class="'ai-message--' + message.role"
                :placement="message.role === 'user' ? 'end' : 'start'"
                :variant="message.role === 'user' ? 'filled' : 'outlined'"
                :loading="
                  message.role === 'assistant' &&
                  message.status === 'streaming' &&
                  !message.content &&
                  !message.reasoningContent
                "
                :streaming="message.role === 'assistant' && message.status === 'streaming'"
              >
                <template #header>
                  <div class="ai-message-role">
                    {{ message.role === 'user' ? $t('i18n_ai_assistant_role_user') : $t('i18n_ai_assistant') }}
                    <span v-if="messageTimeText(message)" class="ai-message-time">{{ messageTimeText(message) }}</span>
                    <a-tag v-if="message.compressed" color="blue" style="margin-left: 8px">
                      {{ $t('i18n_ai_assistant_context_compressed') }}
                    </a-tag>
                  </div>
                </template>
                <template #content>
                  <template v-if="message.role === 'assistant'">
                    <ThoughtChain
                      v-if="thoughtItems(message).length"
                      class="ai-thought-chain"
                      :items="thoughtItems(message)"
                      line="dashed"
                    />
                    <div
                      v-if="message.content"
                      class="ai-message-content ai-markdown"
                      v-html="renderMarkdown(message.content)"
                    ></div>
                  </template>
                  <div v-else class="ai-message-content">{{ message.content }}</div>
                </template>
                <template #footer>
                  <div v-if="message.role === 'assistant'" class="ai-message-footer">
                    <a-tag v-if="message.status === 'streaming'" color="processing">
                      {{ $t('i18n_ai_assistant_generating') }}
                    </a-tag>
                    <a-tag v-else-if="message.status === 'stopped'">{{ $t('i18n_ai_assistant_stopped') }}</a-tag>
                    <a-tag v-else-if="message.status === 'failed'" color="error">{{ failedText(message) }}</a-tag>
                    <span v-if="message.model" class="ai-message-meta-item">{{ message.model }}</span>
                    <span v-if="message.durationMs" class="ai-message-meta-item">
                      {{ $t('i18n_ai_assistant_duration', { duration: formatDuration(message.durationMs) }) }}
                    </span>
                    <span v-if="message.inputTokens || message.outputTokens" class="ai-message-meta-item">
                      {{
                        $t('i18n_ai_assistant_message_tokens', {
                          input: formatTokens(message.inputTokens || 0),
                          output: formatTokens(message.outputTokens || 0)
                        })
                      }}
                    </span>
                  </div>
                </template>
              </Bubble>
            </div>
          </section>
        </div>
        <div class="ai-input-area">
          <Sender
            v-model:value="inputValue"
            :loading="streaming"
            :disabled="inputDisabled"
            :placeholder="$t('i18n_ai_assistant_input_placeholder')"
            :auto-size="{ minRows: 2, maxRows: 6 }"
            @submit="onSenderSubmit"
          >
            <template #footer>
              <div class="ai-composer-stats">
                <span v-if="contextUsageText" class="ai-composer-stat">{{ contextUsageText }}</span>
                <span v-if="sessionTokenSummaryText" class="ai-composer-stat">{{ sessionTokenSummaryText }}</span>
              </div>
            </template>
            <template #suffix>
              <a-space>
                <a-button type="primary" :disabled="!canSend" @click="sendMessage">
                  <template #icon><SendOutlined /></template>
                  {{ $t('i18n_ai_assistant_send') }}
                </a-button>
                <a-button v-if="streaming" danger @click="stopGeneration">
                  <template #icon><StopOutlined /></template>
                  {{ $t('i18n_ai_assistant_stop') }}
                </a-button>
              </a-space>
            </template>
          </Sender>
        </div>
      </div>
    <a-modal
      v-model:open="promptModalOpen"
      :title="$t('i18n_ai_assistant_prompt_config_title')"
      :width="760"
      :footer="null"
      @cancel="promptModalOpen = false"
    >
      <a-form layout="vertical">
        <a-form-item :label="$t('i18n_ai_assistant_prompt_preset')">
          <a-select
            v-model:value="selectedPromptId"
            :placeholder="$t('i18n_ai_assistant_prompt_preset_placeholder')"
            style="width: 100%"
            @change="applyPromptPreset"
          >
            <a-select-option v-for="item in prompts" :key="item.id" :value="item.id">
              {{ item.name }}
            </a-select-option>
          </a-select>
        </a-form-item>
        <a-form-item :label="$t('i18n_ai_assistant_session_prompt')" :help="$t('i18n_ai_assistant_session_prompt_help')">
          <code-editor v-model:content="sessionPromptDraft" file-suffix="md" height="220px" :show-tool="true" />
        </a-form-item>
        <a-form-item :label="$t('i18n_ai_assistant_global_prompt')">
          <pre class="ai-prompt-preview">{{ status.systemPrompt || '-' }}</pre>
        </a-form-item>
        <a-form-item :label="$t('i18n_ai_assistant_builtin_prompt')">
          <pre class="ai-prompt-preview">{{ status.builtinPrompt || '-' }}</pre>
        </a-form-item>
        <a-space>
          <a-button type="primary" @click="saveSessionPrompt">{{ $t('i18n_ai_assistant_prompt_apply') }}</a-button>
          <a-button @click="clearSessionPrompt">{{ $t('i18n_ai_assistant_prompt_reset') }}</a-button>
        </a-space>
      </a-form>
    </a-modal>
  </div>
</template>
<script lang="ts" setup>
import { useI18n } from 'vue-i18n'
import { useAiStore } from '@/stores/ai'
import { useAppStore } from '@/stores/app'
import {
  aiSendMessage,
  aiSessionDelete,
  aiSessionList,
  aiSessionMessages,
  aiSessionSettings,
  aiStop
} from '@/api/ai'
import type { AiSendDoneData, AiSendStartData } from '@/api/ai'
import { parseTime } from '@/utils/const'
import { renderAiMarkdown } from '@/utils/ai-markdown'
import codeEditor from '@/components/codeEditor/index.vue'
import { Bubble, Conversations, Sender, ThoughtChain } from 'ant-design-x-vue'
import { h } from 'vue'

const { t: $t } = useI18n()
const aiStore = useAiStore()
const appStore = useAppStore()
const router = useRouter()
const route = useRoute()

const props = defineProps({
  visible: { type: Boolean, default: true },
  pageMode: { type: Boolean, default: false }
})
const sessions = ref<any[]>([])
const sessionLoading = ref(false)
const currentSessionId = ref('')
const messages = ref<any[]>([])
const inputValue = ref('')
const streaming = ref(false)
const messageListRef = ref<HTMLElement | null>(null)
const selectedProviderId = ref('')
const selectedModel = ref('')
const thinking = ref('off')
const mode = ref('readonly')
const sessionPrompt = ref('')
const promptModalOpen = ref(false)
const sessionPromptDraft = ref('')
const selectedPromptId = ref('')
const currentContextTokens = ref(0)

let sendSeq = 0
const activeSendId = ref(0)
let abortController: AbortController | null = null
let currentRequestId = ''
let activeAssistantIndex = -1

const status = computed(() => aiStore.status)
const configured = computed(() => status.value.configured)
const permitted = computed(() => status.value.permitted !== false)
const inputDisabled = computed(() => !configured.value || streaming.value)
const canSend = computed(() => configured.value && !streaming.value && inputValue.value.trim().length > 0)
const providers = computed<any[]>(() => (Array.isArray(status.value.providers) ? status.value.providers : []))
const prompts = computed<any[]>(() => (Array.isArray(status.value.prompts) ? status.value.prompts : []))
const selectedProvider = computed<any>(() => providers.value.find((item) => item.id === selectedProviderId.value) || null)
const selectedProviderModels = computed<any[]>(() => {
  const provider = selectedProvider.value
  return provider && Array.isArray(provider.models) ? provider.models.filter((item: any) => item.id) : []
})
const selectedModelConfig = computed<any>(
  () => selectedProviderModels.value.find((item: any) => item.id === selectedModel.value) || null
)
const thinkingSupported = computed(() => selectedModelConfig.value?.thinkingSupported === true)
const formatTokens = (value: number) => {
  const num = Math.max(0, Math.round(Number(value) || 0))
  return num.toLocaleString('en-US')
}

const formatDuration = (ms: number) => {
  const value = Math.max(0, Number(ms) || 0)
  if (value < 1000) {
    return `${value}ms`
  }
  return `${(value / 1000).toFixed(1)}s`
}

const messageTimeText = (message: any) => {
  const ms = Number(message.createTimeMillis) || 0
  if (!ms) {
    return ''
  }
  const date = new Date(ms)
  const now = new Date()
  const sameDay = date.getFullYear() === now.getFullYear() && date.getMonth() === now.getMonth() && date.getDate() === now.getDate()
  return parseTime(ms, sameDay ? 'HH:mm:ss' : 'MM-DD HH:mm')
}

/** 上下文预算：与后端一致（上下文窗口 - 最大输出，至少 1024），模型级配置优先于全局 */
const contextBudget = computed(() => {
  const modelConfig = selectedModelConfig.value || {}
  const contextWindow = Number(modelConfig.contextWindow) || Number(status.value.contextWindow) || 32000
  const maxTokens = Number(modelConfig.maxTokens) || Number(status.value.maxTokens) || 1024
  return Math.max(1024, contextWindow - maxTokens)
})

const contextUsagePercent = computed(() => {
  if (!currentContextTokens.value || !contextBudget.value) {
    return 0
  }
  return Math.min(100, Math.round((currentContextTokens.value / contextBudget.value) * 100))
})

const contextUsageText = computed(() => {
  if (!currentContextTokens.value || !contextBudget.value) {
    return ''
  }
  return $t('i18n_ai_assistant_context_usage', {
    tokens: formatTokens(currentContextTokens.value),
    budget: formatTokens(contextBudget.value),
    percent: contextUsagePercent.value
  })
})

const sessionTokenSummary = computed(() => {
  let input = 0
  let output = 0
  messages.value.forEach((message: any) => {
    input += Number(message.inputTokens) || 0
    output += Number(message.outputTokens) || 0
  })
  return { input, output }
})

const sessionTokenSummaryText = computed(() => {
  const { input, output } = sessionTokenSummary.value
  if (!input && !output) {
    return ''
  }
  return $t('i18n_ai_assistant_session_tokens', {
    input: formatTokens(input),
    output: formatTokens(output)
  })
})

const conversationItems = computed(() =>
  sessions.value.map((session: any) => ({
    key: session.id,
    className: 'ai-session-item',
    label: h('div', { class: 'ai-session-info' }, [
      h('div', { class: 'ai-session-title' }, session.title || $t('i18n_ai_assistant_untitled')),
      h('div', { class: 'ai-session-time' }, parseTime(session.lastMessageTime))
    ])
  }))
)

const conversationCreation = computed(() => ({
  label: $t('i18n_ai_assistant_new_session'),
  onClick: () => newSession()
}))

const conversationMenu = (item: any) => ({
  items: [
    {
      key: 'delete',
      danger: true,
      label: $t('i18n_ai_assistant_delete_session')
    }
  ],
  onClick: (info: any) => {
    if (info && info.key === 'delete') {
      const session = sessions.value.find((row: any) => row.id === item.key)
      if (session) {
        deleteSession(session)
      }
    }
  }
})

const onConversationActiveChange = (key: string) => {
  const session = sessions.value.find((row: any) => row.id === key)
  if (session) {
    openSession(session)
  }
}
const drawerBodyStyle = {
  padding: '0',
  display: 'flex',
  flexDirection: 'column',
  overflow: 'hidden'
}

const scrollToBottom = () => {
  nextTick(() => {
    const el = messageListRef.value
    if (el) {
      el.scrollTop = el.scrollHeight
    }
  })
}

const renderMarkdown = (content: string) => {
  return renderAiMarkdown(content || '')
}

const failedText = (message: any) => {
  return $t('i18n_ai_assistant_failed', { msg: message.errorMsg || '' })
}

const toolStatusText = (toolStatus: string) => {
  if (toolStatus === 'success') {
    return $t('i18n_ai_assistant_tool_success')
  }
  if (toolStatus === 'failed') {
    return $t('i18n_ai_assistant_tool_failed')
  }
  return $t('i18n_ai_assistant_tool_running')
}

const parseToolCalls = (raw: any) => {
  if (!raw) {
    return []
  }
  if (Array.isArray(raw)) {
    return raw
  }
  try {
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed) ? parsed : []
  } catch {
    return []
  }
}

const toolChainStatus = (toolStatus: string) => {
  if (toolStatus === 'success') {
    return 'success'
  }
  if (toolStatus === 'failed') {
    return 'error'
  }
  return 'loading'
}

const thoughtItems = (message: any) => {
  if (!message || message.role !== 'assistant') {
    return []
  }
  const items: any[] = []
  if (message.reasoningContent) {
    items.push({
      key: 'reasoning',
      title: $t('i18n_ai_assistant_reasoning'),
      content: h('div', { class: 'ai-reasoning-content' }, message.reasoningContent),
      status: message.status === 'streaming' && !message.content ? 'loading' : 'success',
      collapsible: true
    })
  }
  const toolCalls = Array.isArray(message.toolCalls) ? message.toolCalls : []
  toolCalls.forEach((tool: any, index: number) => {
    items.push({
      key: tool.id || 'tool-' + index,
      title: tool.name || $t('i18n_ai_assistant_tool_name'),
      description: toolStatusText(tool.status),
      status: toolChainStatus(tool.status),
      collapsible: true,
      content: h('div', { class: 'ai-tool-call-body' }, [
        h('div', { class: 'ai-tool-call-line' }, [
          h('span', { class: 'ai-tool-call-label' }, $t('i18n_ai_assistant_tool_arguments') + '：'),
          h('code', null, tool.arguments || '')
        ]),
        tool.result
          ? h('div', { class: 'ai-tool-call-line' }, [
              h('span', { class: 'ai-tool-call-label' }, $t('i18n_ai_assistant_tool_result') + '：'),
              h('pre', { class: 'ai-tool-call-result' }, tool.result)
            ])
          : null
      ])
    })
  })
  return items
}

const syncSelection = () => {
  if (!providers.value.length) {
    return
  }
  if (!providers.value.some((item) => item.id === selectedProviderId.value)) {
    selectedProviderId.value =
      status.value.defaultProviderId || (providers.value[0] ? providers.value[0].id : '')
  }
  const provider = providers.value.find((item) => item.id === selectedProviderId.value)
  const models = provider && Array.isArray(provider.models) ? provider.models.filter((item: any) => item.id) : []
  if (!models.some((item: any) => item.id === selectedModel.value)) {
    selectedModel.value =
      (status.value.defaultProviderId === selectedProviderId.value ? status.value.defaultModel : '') ||
      (models[0] ? models[0].id : '')
  }
  if (!thinkingSupported.value) {
    thinking.value = 'off'
  }
}

const onProviderChange = () => {
  const models = selectedProviderModels.value
  selectedModel.value = models[0] ? models[0].id : ''
  if (!thinkingSupported.value) {
    thinking.value = 'off'
  }
  persistSessionSettings()
}

const onModelChange = () => {
  if (!thinkingSupported.value) {
    thinking.value = 'off'
  }
  persistSessionSettings()
}

const onThinkingChange = () => {
  persistSessionSettings()
}

const onModeChange = (value: string) => {
  if (value === 'operate') {
    $confirm({
      title: $t('i18n_ai_assistant_mode_operate'),
      content: $t('i18n_ai_assistant_mode_operate_confirm'),
      okText: $t('i18n_e83a256e4f'),
      cancelText: $t('i18n_625fb26b4b'),
      onOk: () => {
        persistSessionSettings()
      },
      onCancel: () => {
        mode.value = 'readonly'
      }
    })
    return
  }
  persistSessionSettings()
}

const persistSessionSettings = () => {
  if (!currentSessionId.value) {
    return
  }
  aiSessionSettings({
    sessionId: currentSessionId.value,
    providerId: selectedProviderId.value,
    model: selectedModel.value,
    thinking: thinking.value,
    mode: mode.value,
    systemPrompt: sessionPrompt.value
  }).catch(() => {
    // 失败由拦截器提示
  })
}

const openPromptModal = () => {
  sessionPromptDraft.value = sessionPrompt.value || ''
  selectedPromptId.value = ''
  promptModalOpen.value = true
}

const applyPromptPreset = (id: string) => {
  const prompt = prompts.value.find((item) => item.id === id)
  if (prompt) {
    sessionPromptDraft.value = prompt.content || ''
  }
}

const saveSessionPrompt = () => {
  sessionPrompt.value = sessionPromptDraft.value || ''
  if (currentSessionId.value) {
    aiSessionSettings({
      sessionId: currentSessionId.value,
      providerId: selectedProviderId.value,
      model: selectedModel.value,
      thinking: thinking.value,
      mode: mode.value,
      systemPrompt: sessionPrompt.value
    }).then((res) => {
      if (res.code === 200) {
        $message.success($t('i18n_ai_assistant_prompt_saved'))
        promptModalOpen.value = false
      }
    })
  } else {
    $message.success($t('i18n_ai_assistant_prompt_saved'))
    promptModalOpen.value = false
  }
}

const clearSessionPrompt = () => {
  sessionPromptDraft.value = ''
  sessionPrompt.value = ''
  saveSessionPrompt()
}

const loadSessions = async () => {
  sessionLoading.value = true
  try {
    const res = await aiSessionList()
    if (res.code === 200) {
      sessions.value = Array.isArray(res.data) ? res.data : []
    }
  } catch {
    // 请求失败已由 axios 拦截器统一提示
  } finally {
    sessionLoading.value = false
  }
}

const loadMessages = async (sessionId: string) => {
  try {
    const res = await aiSessionMessages(sessionId)
    if (res.code === 200) {
      messages.value = (Array.isArray(res.data) ? res.data : []).map((item: any) => ({
        id: item.id,
        role: item.role,
        content: item.content || '',
        status: item.status || 'success',
        errorMsg: item.errorMsg || '',
        reasoningContent: item.reasoningContent || '',
        toolCalls: parseToolCalls(item.toolCalls),
        compressed: false,
        createTimeMillis: item.createTimeMillis || 0,
        model: item.model || '',
        durationMs: item.durationMs || 0,
        inputTokens: item.inputTokens || 0,
        outputTokens: item.outputTokens || 0
      }))
      // 恢复上下文用量：取最近一条带输入 token 的助手消息（即最后一次请求的上下文大小）
      const lastWithTokens = [...messages.value]
        .reverse()
        .find((message: any) => message.role === 'assistant' && Number(message.inputTokens) > 0)
      currentContextTokens.value = lastWithTokens ? Number(lastWithTokens.inputTokens) : 0
      activeAssistantIndex = -1
      scrollToBottom()
    }
  } catch {
    // 请求失败已由 axios 拦截器统一提示
  }
}

const stopStreaming = (refreshList = false) => {
  if (streaming.value || abortController || currentRequestId) {
    const message = messages.value[activeAssistantIndex]
    if (message && message.role === 'assistant' && message.status === 'streaming') {
      message.status = 'stopped'
      message.errorMsg = ''
    }
  }
  activeSendId.value = 0
  streaming.value = false
  const requestId = currentRequestId
  currentRequestId = ''
  const controller = abortController
  abortController = null
  activeAssistantIndex = -1
  if (controller) {
    try {
      controller.abort()
    } catch {
      // 已经结束
    }
  }
  if (requestId) {
    aiStop(requestId)
      .then(() => {
        if (refreshList) {
          loadSessions()
        }
      })
      .catch(() => {
        if (refreshList) {
          loadSessions()
        }
      })
  } else if (refreshList) {
    loadSessions()
  }
}

const stopGeneration = () => {
  stopStreaming(true)
}

const sendMessage = async () => {
  if (!canSend.value) {
    return
  }
  const text = inputValue.value.trim()
  if (!text) {
    return
  }
  inputValue.value = ''
  const sendId = ++sendSeq
  const sendStartedAt = Date.now()
  activeSendId.value = sendId
  messages.value.push({
    role: 'user',
    content: text,
    status: 'success',
    errorMsg: '',
    createTimeMillis: sendStartedAt
  })
  messages.value.push({
    role: 'assistant',
    content: '',
    status: 'streaming',
    errorMsg: '',
    reasoningContent: '',
    toolCalls: [],
    compressed: false,
    createTimeMillis: sendStartedAt,
    model: selectedModel.value || '',
    durationMs: 0,
    inputTokens: 0,
    outputTokens: 0
  })
  const assistantIndex = messages.value.length - 1
  activeAssistantIndex = assistantIndex
  streaming.value = true
  currentRequestId = ''
  const controller = new AbortController()
  abortController = controller
  scrollToBottom()
  const isActive = () => activeSendId.value === sendId
  try {
    const result = await aiSendMessage(
      {
        sessionId: currentSessionId.value || undefined,
        message: text,
        providerId: selectedProviderId.value || undefined,
        model: selectedModel.value || undefined,
        thinking: thinking.value || undefined,
        mode: mode.value || undefined,
        systemPrompt: sessionPrompt.value
      },
      {
        signal: controller.signal,
        onStart: (data: AiSendStartData) => {
          if (!isActive()) {
            return
          }
          currentRequestId = data.requestId || ''
          if (data.sessionId) {
            currentSessionId.value = data.sessionId
          }
          if (data.providerId) {
            selectedProviderId.value = data.providerId
          }
          if (data.model) {
            selectedModel.value = data.model
          }
          if (data.thinking) {
            thinking.value = data.thinking
          }
          if (data.mode) {
            mode.value = data.mode
          }
          const message = messages.value[assistantIndex]
          if (message && data.messageId) {
            message.id = data.messageId
          }
          if (message && data.model) {
            message.model = data.model
          }
        },
        onReasoning: (delta: string) => {
          if (!isActive()) {
            return
          }
          const message = messages.value[assistantIndex]
          if (!message || message.status !== 'streaming') {
            return
          }
          message.reasoningContent = (message.reasoningContent || '') + delta
          scrollToBottom()
        },
        onChunk: (content: string) => {
          if (!isActive()) {
            return
          }
          const message = messages.value[assistantIndex]
          if (!message || message.status !== 'streaming') {
            return
          }
          message.content = (message.content || '') + content
          scrollToBottom()
        },
        onToolCall: (data: { id: string; name: string; arguments: string }) => {
          if (!isActive()) {
            return
          }
          const message = messages.value[assistantIndex]
          if (!message) {
            return
          }
          if (!Array.isArray(message.toolCalls)) {
            message.toolCalls = []
          }
          message.toolCalls.push({
            id: data.id,
            name: data.name,
            arguments: data.arguments || '',
            status: 'running',
            result: ''
          })
          scrollToBottom()
        },
        onToolResult: (data: { id: string; name: string; status: string; result: string }) => {
          if (!isActive()) {
            return
          }
          const message = messages.value[assistantIndex]
          if (!message) {
            return
          }
          if (!Array.isArray(message.toolCalls)) {
            message.toolCalls = []
          }
          let tool = message.toolCalls.find((item: any) => item.id === data.id)
          if (!tool) {
            tool = message.toolCalls.find((item: any) => item.name === data.name && item.status === 'running')
          }
          if (!tool) {
            tool = { id: data.id, name: data.name, arguments: '', status: data.status, result: data.result || '' }
            message.toolCalls.push(tool)
          }
          tool.status = data.status || 'success'
          tool.result = data.result || ''
          scrollToBottom()
        },
        onCompress: (data: { summary: string; estimatedTokens: number; inputBudget: number }) => {
          if (!isActive()) {
            return
          }
          const message = messages.value[assistantIndex]
          if (message) {
            message.compressed = true
          }
          currentContextTokens.value = data.estimatedTokens || 0
          scrollToBottom()
        },
        onDone: (data: AiSendDoneData) => {
          if (!isActive()) {
            return
          }
          const message = messages.value[assistantIndex]
          if (message) {
            message.status = data.status || 'success'
            message.errorMsg = data.error || ''
            if (data.reasoningContent) {
              message.reasoningContent = data.reasoningContent
            }
            if (Array.isArray(data.toolCalls) && data.toolCalls.length) {
              message.toolCalls = data.toolCalls
            }
            if (data.compressed) {
              message.compressed = true
            }
            if (data.inputTokens) {
              message.inputTokens = data.inputTokens
              currentContextTokens.value = data.inputTokens
            }
            if (data.outputTokens) {
              message.outputTokens = data.outputTokens
            }
            if (!message.durationMs) {
              message.durationMs = Math.max(0, Date.now() - sendStartedAt)
            }
          }
          if (data.sessionId) {
            currentSessionId.value = data.sessionId
          }
        }
      }
    )
    if (!isActive()) {
      return
    }
    if (!result.streamed) {
      const message = messages.value[assistantIndex]
      if (message) {
        message.status = 'failed'
        message.errorMsg = result.errorMsg || $t('i18n_ai_assistant_send_failed')
      }
      $message.error(result.errorMsg || $t('i18n_ai_assistant_send_failed'))
    } else if (!result.done) {
      const message = messages.value[assistantIndex]
      if (message && message.status === 'streaming') {
        message.status = 'failed'
        message.errorMsg = $t('i18n_ai_assistant_stream_interrupted')
      }
    }
  } catch (error: any) {
    if (!isActive()) {
      return
    }
    const message = messages.value[assistantIndex]
    if (message && message.status === 'streaming') {
      message.status = 'failed'
      message.errorMsg = error?.message || $t('i18n_ai_assistant_send_failed')
    }
    $message.error($t('i18n_ai_assistant_send_failed'))
  } finally {
    if (isActive()) {
      activeSendId.value = 0
      streaming.value = false
      currentRequestId = ''
      if (abortController === controller) {
        abortController = null
      }
      activeAssistantIndex = -1
      loadSessions()
    }
  }
}

const onSenderSubmit = (value?: string) => {
  if (typeof value === 'string' && value !== inputValue.value) {
    inputValue.value = value
  }
  if (canSend.value) {
    sendMessage()
  }
}

const newSession = () => {
  if (streaming.value) {
    stopStreaming(false)
  }
  currentSessionId.value = ''
  messages.value = []
  activeAssistantIndex = -1
  inputValue.value = ''
  sessionPrompt.value = ''
  currentContextTokens.value = 0
  mode.value = 'readonly'
  syncSelection()
}

const openSession = async (session: any) => {
  if (streaming.value) {
    stopStreaming(false)
  }
  currentSessionId.value = session.id
  selectedProviderId.value = session.providerId || ''
  selectedModel.value = session.model || ''
  thinking.value = session.thinking || 'off'
  mode.value = session.mode || 'readonly'
  sessionPrompt.value = session.systemPrompt || ''
  syncSelection()
  await loadMessages(session.id)
}

const deleteSession = (session: any) => {
  $confirm({
    title: $t('i18n_ai_assistant_delete_session'),
    content: $t('i18n_ai_assistant_delete_confirm'),
    okText: $t('i18n_e83a256e4f'),
    cancelText: $t('i18n_625fb26b4b'),
    onOk: () => {
      if (currentSessionId.value === session.id && streaming.value) {
        stopStreaming(false)
      }
      return aiSessionDelete(session.id).then(async (res) => {
        if (res.code === 200) {
          if (currentSessionId.value === session.id) {
            currentSessionId.value = ''
            messages.value = []
            activeAssistantIndex = -1
          }
          await loadSessions()
        }
      })
    }
  })
}

const goConfig = () => {
  router.push({
    path: '/system/config',
    query: { ...route.query, tab: 'ai' }
  })
}

watch(
  () => props.visible,
  (open) => {
    if (open) {
      loadSessions()
      syncSelection()
    } else {
      stopStreaming(false)
    }
  }
)

watch(
  () => status.value.providers,
  () => {
    syncSelection()
  },
  { deep: true }
)

watch(
  () => appStore.getWorkspaceId(),
  () => {
    aiStore.refreshStatus()
    stopStreaming(false)
  }
)

onMounted(() => {
  if (props.visible) {
    loadSessions()
    syncSelection()
  }
})

onBeforeUnmount(() => {
  stopStreaming(false)
})
</script>
<style scoped>
.ai-assistant {
  display: inline-flex;
}
.ai-panel {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  /* 抽屉 teleport 到 body，不在 #app 的兜底正文色作用域内；显式取设计 token，暗色下不落到 body 的黑色 */
  color: var(--jp-color-text);
}
.ai-panel--page .ai-drawer-body {
  flex: 1;
  min-height: 0;
}
.ai-drawer-body {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-height: 0;
}
.ai-empty {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
}
.ai-chat-layout {
  flex: 1;
  min-height: 0;
  display: flex;
}
.ai-sidebar {
  flex: 0 0 220px;
  width: 220px;
  min-height: 0;
  display: flex;
  flex-direction: column;
  border-right: 1px solid var(--jp-color-split);
}
.ai-sidebar-title {
  padding: 12px 12px 8px;
  color: var(--jp-color-text-secondary);
  font-size: var(--jp-font-size-sm);
}
.ai-session-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 0 8px 8px;
}
.ai-session-info {
  display: flex;
  flex-direction: column;
  min-width: 0;
}
.ai-session-title {
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}
.ai-session-time {
  color: var(--jp-color-text-tertiary);
  font-size: var(--jp-font-size-sm);
}
.ai-chat {
  flex: 1;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.ai-toolbar {
  padding: 10px 16px;
  border-bottom: 1px solid var(--jp-color-split);
}
.ai-message-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 16px;
}
.ai-message {
  margin-bottom: 16px;
}
.ai-message-role {
  display: flex;
  align-items: center;
  gap: 6px;
  color: var(--jp-color-text-secondary);
  font-size: var(--jp-font-size-sm);
}
.ai-message-time {
  color: var(--jp-color-text-tertiary);
  font-size: var(--jp-font-size-sm);
}
.ai-message-footer {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 10px;
  margin-top: 4px;
}
.ai-message-meta-item {
  color: var(--jp-color-text-secondary);
  font-size: var(--jp-font-size-sm);
}
.ai-message-content {
  word-break: break-word;
}
.ai-message--user .ai-message-content {
  white-space: pre-wrap;
}
.ai-message--assistant .ai-message-content {
  white-space: normal;
}
.ai-thought-chain {
  margin-bottom: 8px;
}
.ai-reasoning-content {
  white-space: pre-wrap;
  word-break: break-word;
  color: var(--jp-color-text-secondary);
  font-size: var(--jp-font-size-sm);
}
.ai-tool-call-line {
  margin-bottom: 4px;
  word-break: break-word;
}
.ai-tool-call-label {
  color: var(--jp-color-text-secondary);
  font-size: var(--jp-font-size-sm);
}
.ai-tool-call-result {
  margin: 4px 0 0;
  padding: 6px 8px;
  max-height: 180px;
  overflow: auto;
  white-space: pre-wrap;
  border-radius: var(--jp-radius);
  background: var(--jp-color-fill-tertiary);
  font-size: var(--jp-font-size-sm);
}
.ai-prompt-preview {
  margin: 0;
  padding: 8px 12px;
  max-height: 200px;
  overflow: auto;
  white-space: pre-wrap;
  border-radius: var(--jp-radius);
  background: var(--jp-color-fill-tertiary);
}
.ai-input-area {
  padding: 0 12px 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.ai-composer-stats {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 12px;
}
.ai-composer-stat {
  color: var(--jp-color-text-secondary);
  font-size: var(--jp-font-size-sm);
}
.ai-markdown :deep(p) {
  margin: 0 0 8px;
}
.ai-markdown :deep(p:last-child) {
  margin-bottom: 0;
}
.ai-markdown :deep(pre) {
  margin: 8px 0;
  padding: 8px 12px;
  overflow-x: auto;
  border-radius: var(--jp-radius);
  background: var(--jp-color-fill-tertiary);
}
.ai-markdown :deep(code) {
  font-size: var(--jp-font-size-sm);
}
.ai-markdown :deep(ul),
.ai-markdown :deep(ol) {
  margin: 0 0 8px;
  padding-left: 20px;
}
.ai-markdown :deep(table) {
  border-collapse: collapse;
}
.ai-markdown :deep(th),
.ai-markdown :deep(td) {
  padding: 4px 8px;
  border: 1px solid var(--jp-color-border-secondary);
}
.ai-markdown :deep(.token.comment),
.ai-markdown :deep(.token.prolog),
.ai-markdown :deep(.token.doctype),
.ai-markdown :deep(.token.cdata) {
  color: var(--jp-color-text-tertiary);
}
.ai-markdown :deep(.token.punctuation) {
  color: var(--jp-color-text-secondary);
}
.ai-markdown :deep(.token.property),
.ai-markdown :deep(.token.tag),
.ai-markdown :deep(.token.constant),
.ai-markdown :deep(.token.symbol),
.ai-markdown :deep(.token.deleted) {
  color: var(--jp-color-error-text);
}
.ai-markdown :deep(.token.boolean),
.ai-markdown :deep(.token.number) {
  color: var(--jp-color-warning-text);
}
.ai-markdown :deep(.token.selector),
.ai-markdown :deep(.token.attr-name),
.ai-markdown :deep(.token.string),
.ai-markdown :deep(.token.char),
.ai-markdown :deep(.token.builtin),
.ai-markdown :deep(.token.inserted) {
  color: var(--jp-color-success-text);
}
.ai-markdown :deep(.token.atrule),
.ai-markdown :deep(.token.attr-value),
.ai-markdown :deep(.token.keyword) {
  color: var(--jp-color-primary);
}
</style>
