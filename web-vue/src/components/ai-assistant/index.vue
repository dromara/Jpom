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
  <div class="ai-assistant">
    <a-button v-if="entryAvailable" @click="openDrawer">
      <template #icon><RobotOutlined /></template>
      {{ $t('i18n_ai_assistant') }}
    </a-button>
    <a-drawer
      v-model:open="drawerOpen"
      :title="$t('i18n_ai_assistant')"
      placement="right"
      :width="720"
      :body-style="drawerBodyStyle"
      destroy-on-close
      @close="handleDrawerClose"
    >
      <div class="ai-drawer-body">
        <div v-if="!configured" class="ai-empty">
          <a-empty :description="$t('i18n_ai_assistant_not_configured')">
            <a-button type="primary" @click="goConfig">{{ $t('i18n_ai_assistant_go_config') }}</a-button>
          </a-empty>
        </div>
        <div v-else class="ai-chat-layout">
          <aside class="ai-sidebar">
            <div class="ai-sidebar-header">
              <a-button type="primary" block @click="newSession">
                <template #icon><PlusOutlined /></template>
                {{ $t('i18n_ai_assistant_new_session') }}
              </a-button>
              <div class="ai-sidebar-title">{{ $t('i18n_ai_assistant_session_list') }}</div>
            </div>
            <div class="ai-session-list">
              <a-spin :spinning="sessionLoading">
                <a-empty v-if="!sessions.length" :description="$t('i18n_ai_assistant_session_empty')" />
                <div
                  v-for="session in sessions"
                  :key="session.id"
                  class="ai-session-item"
                  :class="{ 'ai-session-item--active': session.id === currentSessionId }"
                  @click="openSession(session)"
                >
                  <div class="ai-session-info">
                    <div class="ai-session-title">{{ session.title || $t('i18n_ai_assistant_untitled') }}</div>
                    <div class="ai-session-time">{{ parseTime(session.lastMessageTime) }}</div>
                  </div>
                  <a-button
                    type="text"
                    danger
                    size="small"
                    :title="$t('i18n_ai_assistant_delete_session')"
                    :aria-label="$t('i18n_ai_assistant_delete_session')"
                    @click.stop="deleteSession(session)"
                  >
                    <template #icon><DeleteOutlined /></template>
                  </a-button>
                </div>
              </a-spin>
            </div>
          </aside>
          <section class="ai-chat">
            <div ref="messageListRef" class="ai-message-list">
              <a-empty v-if="!messages.length" :description="$t('i18n_ai_assistant_message_empty')" />
              <div
                v-for="(message, index) in messages"
                :key="message.id || index"
                class="ai-message"
                :class="'ai-message--' + message.role"
              >
                <div class="ai-message-role">
                  {{ message.role === 'user' ? $t('i18n_ai_assistant_role_user') : $t('i18n_ai_assistant') }}
                </div>
                <div
                  v-if="message.role === 'assistant'"
                  class="ai-message-content ai-markdown"
                  v-html="renderMarkdown(message.content)"
                ></div>
                <div v-else class="ai-message-content">{{ message.content }}</div>
                <div v-if="message.role === 'assistant' && message.status === 'streaming'" class="ai-message-status">
                  <a-tag color="processing">{{ $t('i18n_ai_assistant_generating') }}</a-tag>
                </div>
                <div v-else-if="message.role === 'assistant' && message.status === 'stopped'" class="ai-message-status">
                  <a-tag>{{ $t('i18n_ai_assistant_stopped') }}</a-tag>
                </div>
                <div v-else-if="message.role === 'assistant' && message.status === 'failed'" class="ai-message-status">
                  <a-tag color="error">{{ failedText(message) }}</a-tag>
                </div>
              </div>
            </div>
          </section>
        </div>
        <div class="ai-input-area">
          <a-textarea
            v-model:value="inputValue"
            :auto-size="{ minRows: 2, maxRows: 6 }"
            :disabled="inputDisabled"
            :placeholder="$t('i18n_ai_assistant_input_placeholder')"
            @press-enter="handlePressEnter"
          />
          <div class="ai-input-actions">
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
          </div>
        </div>
      </div>
    </a-drawer>
  </div>
</template>
<script lang="ts" setup>
import { useI18n } from 'vue-i18n'
import { useAiStore } from '@/stores/ai'
import { useAppStore } from '@/stores/app'
import { aiSendMessage, aiSessionDelete, aiSessionList, aiSessionMessages, aiStop } from '@/api/ai'
import type { AiSendDoneData, AiSendStartData } from '@/api/ai'
import { parseTime } from '@/utils/const'
import { renderAiMarkdown } from '@/utils/ai-markdown'

const { t: $t } = useI18n()
const aiStore = useAiStore()
const appStore = useAppStore()
const router = useRouter()
const route = useRoute()

const drawerOpen = ref(false)
const sessions = ref<any[]>([])
const sessionLoading = ref(false)
const currentSessionId = ref('')
const messages = ref<any[]>([])
const inputValue = ref('')
const streaming = ref(false)
const messageListRef = ref<HTMLElement | null>(null)

let sendSeq = 0
const activeSendId = ref(0)
let abortController: AbortController | null = null
let currentRequestId = ''
let activeAssistantIndex = -1

const status = computed(() => aiStore.status)
const entryAvailable = computed(() => aiStore.loaded && status.value.enabled && status.value.permitted)
const configured = computed(() => status.value.configured)
const inputDisabled = computed(() => !configured.value || streaming.value)
const canSend = computed(() => configured.value && !streaming.value && inputValue.value.trim().length > 0)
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
        errorMsg: item.errorMsg || ''
      }))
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
  activeSendId.value = sendId
  messages.value.push({ role: 'user', content: text, status: 'success', errorMsg: '' })
  messages.value.push({ role: 'assistant', content: '', status: 'streaming', errorMsg: '' })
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
      { sessionId: currentSessionId.value || undefined, message: text },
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
          const message = messages.value[assistantIndex]
          if (message && data.messageId) {
            message.id = data.messageId
          }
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
        onDone: (data: AiSendDoneData) => {
          if (!isActive()) {
            return
          }
          const message = messages.value[assistantIndex]
          if (message) {
            message.status = data.status || 'success'
            message.errorMsg = data.error || ''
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

const handlePressEnter = (event: KeyboardEvent) => {
  if (event.shiftKey || event.isComposing || event.keyCode === 229) {
    return
  }
  event.preventDefault()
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
}

const openSession = async (session: any) => {
  if (streaming.value) {
    stopStreaming(false)
  }
  currentSessionId.value = session.id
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

const openDrawer = () => {
  if (!entryAvailable.value) {
    return
  }
  drawerOpen.value = true
}

const handleDrawerClose = () => {
  drawerOpen.value = false
}

const goConfig = () => {
  drawerOpen.value = false
  router.push({
    path: '/system/config',
    query: { ...route.query, tab: 'ai' }
  })
}

watch(entryAvailable, (available) => {
  if (!available) {
    drawerOpen.value = false
  }
})

watch(drawerOpen, (open) => {
  if (open) {
    loadSessions()
  } else {
    stopStreaming(false)
  }
})

watch(
  () => appStore.getWorkspaceId(),
  () => {
    aiStore.refreshStatus()
    drawerOpen.value = false
  }
)

onMounted(() => {
  aiStore.refreshStatus()
})

onBeforeUnmount(() => {
  stopStreaming(false)
})
</script>
<style scoped>
.ai-assistant {
  display: inline-flex;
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
.ai-sidebar-header {
  padding: 12px;
}
.ai-sidebar-title {
  margin-top: 12px;
  color: var(--jp-color-text-secondary);
  font-size: var(--jp-font-size-sm);
}
.ai-session-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 0 8px 8px;
}
.ai-session-item {
  display: flex;
  align-items: center;
  gap: 4px;
  padding: 8px;
  border-radius: var(--jp-radius);
  cursor: pointer;
}
.ai-session-item:hover {
  background: var(--jp-color-fill-tertiary);
}
.ai-session-item--active {
  background: var(--jp-color-primary-bg);
}
.ai-session-info {
  flex: 1;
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
  margin-bottom: 4px;
  color: var(--jp-color-text-secondary);
  font-size: var(--jp-font-size-sm);
}
.ai-message-content {
  padding: 8px 12px;
  border-radius: var(--jp-radius);
  background: var(--jp-color-fill-alter);
  white-space: pre-wrap;
  word-break: break-word;
}
.ai-message--user .ai-message-content {
  background: var(--jp-color-primary-bg);
}
.ai-message--assistant .ai-message-content {
  white-space: normal;
}
.ai-message-status {
  margin-top: 4px;
}
.ai-input-area {
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  border-top: 1px solid var(--jp-color-split);
}
.ai-input-actions {
  display: flex;
  justify-content: flex-end;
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
