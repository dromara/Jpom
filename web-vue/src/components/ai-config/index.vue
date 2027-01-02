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
  <div class="ai-config-panel">
      <a-alert
        v-if="aiConfigLoadError"
        :message="aiConfigLoadError"
        type="error"
        show-icon
        style="margin-bottom: 16px"
      />
      <a-spin :spinning="aiConfigLoading">
        <a-form
          ref="aiConfigForm"
          :model="aiConfig"
          :rules="aiConfigRules"
          :label-col="{ flex: '160px' }"
          :wrapper-col="{ flex: '1 1 0' }"
        >
          <a-form-item :label="$t('i18n_ai_config_enabled')" name="enabled" :help="$t('i18n_ai_config_enabled_help')">
            <a-switch v-model:checked="aiConfig.enabled" />
          </a-form-item>

          <a-divider orientation="left">{{ $t('i18n_ai_config_providers') }}</a-divider>
          <a-table
            :columns="aiProviderColumns"
            :data-source="aiConfig.providers"
            :pagination="false"
            row-key="id"
            size="small"
          >
            <template #bodyCell="{ column, record }">
              <template v-if="column.key === 'protocol'">{{ protocolLabel(record.protocol) }}</template>
              <template v-else-if="column.key === 'apiKey'">
                <a-tag :color="record.apiKeyConfigured ? 'success' : 'default'">
                  {{
                    record.apiKeyConfigured
                      ? $t('i18n_ai_config_api_key_configured_tag')
                      : $t('i18n_ai_config_api_key_unconfigured_tag')
                  }}
                </a-tag>
              </template>
              <template v-else-if="column.key === 'models'">{{ (record.models || []).length }}</template>
              <template v-else-if="column.key === 'enabled'">
                <a-tag :color="record.enabled ? 'success' : 'default'">
                  {{ record.enabled ? $t('i18n_ai_config_enabled') : $t('i18n_ai_config_disabled') }}
                </a-tag>
              </template>
              <template v-else-if="column.key === 'action'">
                <a-space>
                  <a-button size="small" @click="editProvider(record)">{{ $t('i18n_ai_config_edit') }}</a-button>
                  <a-button size="small" danger @click="removeProvider(record)">{{ $t('i18n_ai_config_delete') }}</a-button>
                </a-space>
              </template>
            </template>
          </a-table>
          <a-button type="dashed" block style="margin-top: 8px" @click="addProvider">
            {{ $t('i18n_ai_config_add_provider') }}
          </a-button>
          <a-form-item :label="$t('i18n_ai_config_default_provider')" style="margin-top: 16px">
            <a-select v-model:value="aiConfig.defaultProviderId" style="width: 280px" @change="onDefaultProviderChange">
              <a-select-option v-for="item in aiConfig.providers" :key="item.id" :value="item.id">
                {{ item.name }}
              </a-select-option>
            </a-select>
          </a-form-item>
          <a-form-item :label="$t('i18n_ai_config_default_model')">
            <a-select v-model:value="aiConfig.defaultModel" style="width: 280px">
              <a-select-option v-for="item in defaultProviderModels" :key="item.id" :value="item.id">
                {{ item.name || item.id }}
              </a-select-option>
            </a-select>
          </a-form-item>

          <a-divider orientation="left">{{ $t('i18n_ai_config_context_section') }}</a-divider>
          <a-form-item
            :label="$t('i18n_ai_config_context_window')"
            name="contextWindow"
            :help="$t('i18n_ai_config_context_window_help')"
          >
            <a-input-number v-model:value="aiConfig.contextWindow" :min="1024" :max="2000000" :precision="0" />
          </a-form-item>
          <a-form-item
            :label="$t('i18n_ai_config_compression_enabled')"
            name="compressionEnabled"
            :help="$t('i18n_ai_config_compression_enabled_help')"
          >
            <a-switch v-model:checked="aiConfig.compressionEnabled" />
          </a-form-item>
          <a-form-item
            :label="$t('i18n_ai_config_compression_threshold')"
            name="compressionThreshold"
            :help="$t('i18n_ai_config_compression_threshold_help')"
          >
            <a-input-number v-model:value="aiConfig.compressionThreshold" :min="50" :max="95" :precision="0" />
          </a-form-item>
          <a-form-item
            :label="$t('i18n_ai_config_compression_keep')"
            name="compressionKeepMessages"
            :help="$t('i18n_ai_config_compression_keep_help')"
          >
            <a-input-number v-model:value="aiConfig.compressionKeepMessages" :min="1" :max="50" :precision="0" />
          </a-form-item>
          <a-form-item
            :label="$t('i18n_ai_config_history_limit')"
            name="historyLimit"
            :help="$t('i18n_ai_config_history_limit_help')"
          >
            <a-input-number v-model:value="aiConfig.historyLimit" :min="1" :max="100" :precision="0" />
          </a-form-item>
          <a-form-item
            :label="$t('i18n_ai_config_max_tokens')"
            name="maxTokens"
            :help="$t('i18n_ai_config_max_tokens_help')"
          >
            <a-input-number v-model:value="aiConfig.maxTokens" :min="1" :max="100000" :precision="0" />
          </a-form-item>
          <a-form-item
            :label="$t('i18n_ai_config_temperature')"
            name="temperature"
            :help="$t('i18n_ai_config_temperature_help')"
          >
            <a-input-number v-model:value="aiConfig.temperature" :min="0" :max="2" :step="0.1" />
          </a-form-item>
          <a-form-item
            :label="$t('i18n_ai_config_rate_limit')"
            name="rateLimitPerMinute"
            :help="$t('i18n_ai_config_rate_limit_help')"
          >
            <a-input-number v-model:value="aiConfig.rateLimitPerMinute" :min="1" :max="600" :precision="0" />
          </a-form-item>

          <a-divider orientation="left">{{ $t('i18n_ai_config_prompt_section') }}</a-divider>
          <a-form-item
            :label="$t('i18n_ai_config_system_prompt')"
            name="systemPrompt"
            :help="$t('i18n_ai_config_system_prompt_help')"
          >
            <code-editor
              v-model:content="aiConfig.systemPrompt"
              file-suffix="md"
              height="240px"
              :show-tool="true"
            />
          </a-form-item>
          <a-form-item :label="$t('i18n_ai_config_quick_prompts')" :help="$t('i18n_ai_config_quick_prompts_help')">
            <a-table
              :columns="aiPromptColumns"
              :data-source="aiConfig.prompts"
              :pagination="false"
              row-key="id"
              size="small"
            >
              <template #bodyCell="{ column, record }">
                <template v-if="column.key === 'action'">
                  <a-space>
                    <a-button size="small" @click="editPrompt(record)">{{ $t('i18n_ai_config_edit') }}</a-button>
                    <a-button size="small" danger @click="removePrompt(record)">{{ $t('i18n_ai_config_delete') }}</a-button>
                  </a-space>
                </template>
              </template>
            </a-table>
            <a-button type="dashed" block style="margin-top: 8px" @click="addPrompt">
              {{ $t('i18n_ai_config_add_prompt') }}
            </a-button>
          </a-form-item>
          <a-form-item :label="$t('i18n_ai_config_builtin_prompt')" :help="$t('i18n_ai_config_builtin_prompt_help')">
            <a-collapse>
              <a-collapse-panel key="1" :header="$t('i18n_ai_config_view_builtin_prompt')">
                <pre class="ai-prompt-preview">{{ aiConfig.builtinPrompt }}</pre>
              </a-collapse-panel>
            </a-collapse>
          </a-form-item>
          <a-form-item :label="' '" :colon="false">
            <a-button type="primary" :loading="aiConfigSaving" @click="saveAiConfigHandler">
              {{ $t('i18n_be5fbbe34c') }}
            </a-button>
          </a-form-item>
        </a-form>
      </a-spin>
      <a-modal
        v-model:open="providerModalOpen"
        :title="providerModalTitle"
        :width="880"
        :confirm-loading="providerSaving"
        @ok="saveProviderModal"
        @cancel="providerModalOpen = false"
      >
        <a-form :model="providerForm" layout="vertical">
          <a-row :gutter="12">
            <a-col :span="12">
              <a-form-item :label="$t('i18n_ai_config_provider_name')">
                <a-input v-model:value="providerForm.name" :maxlength="200" />
              </a-form-item>
            </a-col>
            <a-col :span="12">
              <a-form-item :label="$t('i18n_ai_config_protocol')">
                <a-select v-model:value="providerForm.protocol" style="width: 100%">
                  <a-select-option value="openai">{{ $t('i18n_ai_config_protocol_openai') }}</a-select-option>
                  <a-select-option value="anthropic">{{ $t('i18n_ai_config_protocol_anthropic') }}</a-select-option>
                </a-select>
              </a-form-item>
            </a-col>
          </a-row>
          <a-form-item :label="$t('i18n_ai_config_base_url')" :help="$t('i18n_ai_config_base_url_help')">
            <a-input
              v-model:value="providerForm.baseUrl"
              :maxlength="500"
              :placeholder="$t('i18n_ai_config_base_url_placeholder')"
            />
          </a-form-item>
          <a-form-item :label="$t('i18n_ai_config_api_key')" :help="providerApiKeyHelp">
            <a-space>
              <a-input-password
                v-model:value="providerForm.apiKey"
                :disabled="providerForm.clearApiKey"
                :placeholder="$t('i18n_ai_config_api_key_placeholder')"
                autocomplete="new-password"
              />
              <a-button v-if="providerForm.apiKeyConfigured || providerForm.clearApiKey" @click="toggleProviderClearApiKey">
                {{
                  providerForm.clearApiKey
                    ? $t('i18n_ai_config_api_key_clear_cancel')
                    : $t('i18n_ai_config_api_key_clear')
                }}
              </a-button>
            </a-space>
          </a-form-item>
          <a-form-item :label="$t('i18n_ai_config_provider_enabled')">
            <a-switch v-model:checked="providerForm.enabled" />
          </a-form-item>
          <a-divider orientation="left">{{ $t('i18n_ai_config_models') }}</a-divider>
          <a-table
            :columns="aiModelColumns"
            :data-source="providerForm.models"
            :pagination="false"
            row-key="_key"
            size="small"
          >
            <template #bodyCell="{ column, record, index }">
              <template v-if="column.key === 'id'">
                <a-input v-model:value="record.id" :maxlength="200" :placeholder="$t('i18n_ai_config_model_placeholder')" />
              </template>
              <template v-else-if="column.key === 'name'">
                <a-input v-model:value="record.name" :maxlength="200" />
              </template>
              <template v-else-if="column.key === 'contextWindow'">
                <a-input-number v-model:value="record.contextWindow" :min="1024" :max="2000000" :precision="0" style="width: 120px" />
              </template>
              <template v-else-if="column.key === 'maxTokens'">
                <a-input-number v-model:value="record.maxTokens" :min="1" :max="100000" :precision="0" style="width: 110px" />
              </template>
              <template v-else-if="column.key === 'thinkingSupported'">
                <a-switch v-model:checked="record.thinkingSupported" />
              </template>
              <template v-else-if="column.key === 'action'">
                <a-button type="text" danger size="small" @click="removeModelRow(index)">
                  {{ $t('i18n_ai_config_delete') }}
                </a-button>
              </template>
            </template>
          </a-table>
          <a-space style="margin-top: 8px">
            <a-button @click="addModelRow">{{ $t('i18n_ai_config_add_model') }}</a-button>
            <a-button :loading="providerModelsLoading" @click="fetchProviderModels">
              {{ $t('i18n_ai_config_model_fetch') }}
            </a-button>
          </a-space>
        </a-form>
      </a-modal>
      <a-modal
        v-model:open="promptModalOpen"
        :title="promptModalTitle"
        :width="760"
        @ok="savePromptModal"
        @cancel="promptModalOpen = false"
      >
        <a-form layout="vertical">
          <a-form-item :label="$t('i18n_ai_config_prompt_name')">
            <a-input v-model:value="promptForm.name" :maxlength="100" />
          </a-form-item>
          <a-form-item :label="$t('i18n_ai_config_prompt_content')">
            <code-editor v-model:content="promptForm.content" file-suffix="md" height="260px" :show-tool="true" />
          </a-form-item>
        </a-form>
      </a-modal>
  </div>
</template>
<script>
import codeEditor from '@/components/codeEditor'
import { getAiConfig, saveAiConfig, fetchAiModels } from '@/api/ai'
import { useAiStore } from '@/stores/ai'

export default {
  components: {
    codeEditor
  },
  data() {
    return {
      aiConfig: {
        enabled: false,
        systemPrompt: '',
        builtinPrompt: '',
        historyLimit: 20,
        maxTokens: 1024,
        temperature: 0.7,
        rateLimitPerMinute: 20,
        providers: [],
        prompts: [],
        defaultProviderId: '',
        defaultModel: '',
        thinking: 'off',
        contextWindow: 32000,
        compressionEnabled: true,
        compressionThreshold: 80,
        compressionKeepMessages: 6
      },
      aiConfigLoading: false,
      aiConfigSaving: false,
      aiConfigLoadError: '',
      providerModalOpen: false,
      providerSaving: false,
      providerModelsLoading: false,
      providerEditingId: '',
      providerForm: {
        id: '',
        name: '',
        protocol: 'openai',
        baseUrl: '',
        apiKey: '',
        apiKeyConfigured: false,
        clearApiKey: false,
        enabled: true,
        models: []
      },
      promptModalOpen: false,
      promptEditingIndex: -1,
      promptForm: {
        id: '',
        name: '',
        content: ''
      },
      aiConfigRules: {
        systemPrompt: [{ max: 20000, message: this.$t('i18n_ai_config_system_prompt_invalid'), trigger: 'blur' }],
        contextWindow: [
          { required: true, message: this.$t('i18n_ai_config_context_window_invalid'), trigger: 'change' },
          { type: 'number', min: 1024, max: 2000000, message: this.$t('i18n_ai_config_context_window_invalid'), trigger: 'change' }
        ],
        compressionThreshold: [
          { required: true, message: this.$t('i18n_ai_config_compression_threshold_invalid'), trigger: 'change' },
          { type: 'number', min: 50, max: 95, message: this.$t('i18n_ai_config_compression_threshold_invalid'), trigger: 'change' }
        ],
        compressionKeepMessages: [
          { required: true, message: this.$t('i18n_ai_config_compression_keep_invalid'), trigger: 'change' },
          { type: 'number', min: 1, max: 50, message: this.$t('i18n_ai_config_compression_keep_invalid'), trigger: 'change' }
        ],
        historyLimit: [
          { required: true, message: this.$t('i18n_ai_config_history_limit_invalid'), trigger: 'change' },
          { type: 'number', min: 1, max: 100, message: this.$t('i18n_ai_config_history_limit_invalid'), trigger: 'change' }
        ],
        maxTokens: [
          { required: true, message: this.$t('i18n_ai_config_max_tokens_invalid'), trigger: 'change' },
          { type: 'number', min: 1, max: 100000, message: this.$t('i18n_ai_config_max_tokens_invalid'), trigger: 'change' }
        ],
        temperature: [
          { required: true, message: this.$t('i18n_ai_config_temperature_invalid'), trigger: 'change' },
          { type: 'number', min: 0, max: 2, message: this.$t('i18n_ai_config_temperature_invalid'), trigger: 'change' }
        ],
        rateLimitPerMinute: [
          { required: true, message: this.$t('i18n_ai_config_rate_invalid'), trigger: 'change' },
          { type: 'number', min: 1, max: 600, message: this.$t('i18n_ai_config_rate_invalid'), trigger: 'change' }
        ]
      }
    }
  },
  computed: {
    apiKeyHelp() {
      if (this.aiConfig.clearApiKey) {
        return this.$t('i18n_ai_config_api_key_clear_pending')
      }
      if (this.aiConfig.apiKeyConfigured) {
        return this.$t('i18n_ai_config_api_key_configured')
      }
      return this.$t('i18n_ai_config_api_key_help')
    },
    providerApiKeyHelp() {
      if (this.providerForm.clearApiKey) {
        return this.$t('i18n_ai_config_api_key_clear_pending')
      }
      if (this.providerForm.apiKeyConfigured) {
        return this.$t('i18n_ai_config_api_key_configured')
      }
      return this.$t('i18n_ai_config_api_key_help')
    },
    providerModalTitle() {
      return this.providerEditingId ? this.$t('i18n_ai_config_edit_provider') : this.$t('i18n_ai_config_add_provider')
    },
    promptModalTitle() {
      return this.promptEditingIndex >= 0 ? this.$t('i18n_ai_config_edit_prompt') : this.$t('i18n_ai_config_add_prompt')
    },
    defaultProviderModels() {
      const provider = (this.aiConfig.providers || []).find((item) => item.id === this.aiConfig.defaultProviderId)
      return provider && Array.isArray(provider.models) ? provider.models.filter((item) => item.id) : []
    },
    aiProviderColumns() {
      return [
        { title: this.$t('i18n_ai_config_provider_name'), dataIndex: 'name', key: 'name' },
        { title: this.$t('i18n_ai_config_protocol'), key: 'protocol', width: 150 },
        { title: this.$t('i18n_ai_config_base_url'), dataIndex: 'baseUrl', key: 'baseUrl', ellipsis: true },
        { title: this.$t('i18n_ai_config_api_key'), key: 'apiKey', width: 120 },
        { title: this.$t('i18n_ai_config_models'), key: 'models', width: 80 },
        { title: this.$t('i18n_ai_config_enabled'), key: 'enabled', width: 90 },
        { title: this.$t('i18n_ai_config_action'), key: 'action', width: 140 }
      ]
    },
    aiModelColumns() {
      return [
        { title: this.$t('i18n_ai_config_model'), key: 'id', width: 180 },
        { title: this.$t('i18n_ai_config_model_name'), key: 'name', width: 150 },
        { title: this.$t('i18n_ai_config_context_window'), key: 'contextWindow', width: 130 },
        { title: this.$t('i18n_ai_config_max_tokens'), key: 'maxTokens', width: 120 },
        { title: this.$t('i18n_ai_config_thinking_supported'), key: 'thinkingSupported', width: 100 },
        { title: this.$t('i18n_ai_config_action'), key: 'action', width: 80 }
      ]
    },
    aiPromptColumns() {
      return [
        { title: this.$t('i18n_ai_config_prompt_name'), dataIndex: 'name', key: 'name', width: 220 },
        { title: this.$t('i18n_ai_config_prompt_content'), dataIndex: 'content', key: 'content', ellipsis: true },
        { title: this.$t('i18n_ai_config_action'), key: 'action', width: 140 }
      ]
    }
  },
  mounted() {
    this.loadAiConfig()
  },
  methods: {
    validateAiBaseUrl(rule, value) {
      const trimmed = (value || '').trim()
      if (!trimmed) {
        return Promise.resolve()
      }
      if (!/^https?:\/\//i.test(trimmed) || trimmed.length > 500) {
        return Promise.reject(new Error(this.$t('i18n_ai_config_base_url_invalid')))
      }
      return Promise.resolve()
    },
    nextAiKey() {
      return 'k_' + Date.now().toString(36) + Math.random().toString(36).slice(2, 7)
    },
    protocolLabel(code) {
      return code === 'anthropic'
        ? this.$t('i18n_ai_config_protocol_anthropic')
        : this.$t('i18n_ai_config_protocol_openai')
    },
    normalizeProvider(provider) {
      return {
        id: provider.id || '',
        name: provider.name || '',
        protocol: provider.protocol || 'openai',
        baseUrl: provider.baseUrl || '',
        apiKey: '',
        apiKeyConfigured: provider.apiKeyConfigured === true,
        clearApiKey: false,
        enabled: provider.enabled !== false,
        models: (Array.isArray(provider.models) ? provider.models : []).map((model) => ({
          _key: this.nextAiKey(),
          id: model.id || '',
          name: model.name || '',
          contextWindow: model.contextWindow || null,
          maxTokens: model.maxTokens || null,
          thinkingSupported: model.thinkingSupported === true,
          temperature: typeof model.temperature === 'number' ? model.temperature : null
        }))
      }
    },
    applyAiConfig(data) {
      const providers = Array.isArray(data.providers) ? data.providers.map((item) => this.normalizeProvider(item)) : []
      const prompts = Array.isArray(data.prompts)
        ? data.prompts.map((item) => ({ id: item.id || '', name: item.name || '', content: item.content || '' }))
        : []
      this.aiConfig = {
        enabled: data.enabled === true,
        systemPrompt: data.systemPrompt || '',
        builtinPrompt: data.builtinPrompt || '',
        historyLimit: data.historyLimit || 20,
        maxTokens: data.maxTokens || 1024,
        temperature: typeof data.temperature === 'number' ? data.temperature : 0.7,
        rateLimitPerMinute: data.rateLimitPerMinute || 20,
        providers,
        prompts,
        defaultProviderId: data.defaultProviderId || (providers[0] ? providers[0].id : ''),
        defaultModel: data.defaultModel || '',
        thinking: data.thinking || 'off',
        contextWindow: data.contextWindow || 32000,
        compressionEnabled: data.compressionEnabled !== false,
        compressionThreshold: data.compressionThreshold || 80,
        compressionKeepMessages: data.compressionKeepMessages || 6
      }
    },
    // 进入页面加载模型配置（API Key 不回显明文，只回是否已配置）
    loadAiConfig() {
      this.aiConfigLoading = true
      this.aiConfigLoadError = ''
      getAiConfig()
        .then((res) => {
          if (res.code === 200 && res.data) {
            this.applyAiConfig(res.data)
          } else {
            this.aiConfigLoadError = res.msg || this.$t('i18n_ai_config_load_failed')
          }
        })
        .catch(() => {
          this.aiConfigLoadError = this.$t('i18n_ai_config_load_failed')
        })
        .finally(() => {
          this.aiConfigLoading = false
        })
    },
    addProvider() {
      this.providerEditingId = ''
      this.providerForm = {
        id: '',
        name: '',
        protocol: 'openai',
        baseUrl: '',
        apiKey: '',
        apiKeyConfigured: false,
        clearApiKey: false,
        enabled: true,
        models: []
      }
      this.providerModalOpen = true
    },
    editProvider(record) {
      this.providerEditingId = record.id
      this.providerForm = { ...this.normalizeProvider(record), id: record.id }
      this.providerModalOpen = true
    },
    removeProvider(record) {
      $confirm({
        title: this.$t('i18n_ai_config_delete_provider'),
        content: this.$t('i18n_ai_config_delete_provider_confirm'),
        okText: this.$t('i18n_e83a256e4f'),
        cancelText: this.$t('i18n_625fb26b4b'),
        onOk: () => {
          this.aiConfig.providers = this.aiConfig.providers.filter((item) => item.id !== record.id)
          if (this.aiConfig.defaultProviderId === record.id) {
            const first = this.aiConfig.providers[0]
            this.aiConfig.defaultProviderId = first ? first.id : ''
            this.aiConfig.defaultModel = first && first.models && first.models[0] ? first.models[0].id : ''
          }
        }
      })
    },
    onDefaultProviderChange(value) {
      const provider = this.aiConfig.providers.find((item) => item.id === value)
      const models = provider && Array.isArray(provider.models) ? provider.models : []
      this.aiConfig.defaultModel = models[0] ? models[0].id : ''
    },
    addModelRow() {
      this.providerForm.models.push({
        _key: this.nextAiKey(),
        id: '',
        name: '',
        contextWindow: this.aiConfig.contextWindow,
        maxTokens: this.aiConfig.maxTokens,
        thinkingSupported: false,
        temperature: null
      })
    },
    removeModelRow(index) {
      this.providerForm.models.splice(index, 1)
    },
    toggleProviderClearApiKey() {
      this.providerForm.clearApiKey = !this.providerForm.clearApiKey
      if (this.providerForm.clearApiKey) {
        this.providerForm.apiKey = ''
      }
    },
    fetchProviderModels() {
      this.providerModelsLoading = true
      fetchAiModels({
        protocol: this.providerForm.protocol,
        baseUrl: this.providerForm.baseUrl,
        apiKey: this.providerForm.apiKey,
        providerId: this.providerForm.id
      })
        .then((res) => {
          if (res.code === 200) {
            const list = Array.isArray(res.data) ? res.data : []
            if (!list.length) {
              $message.warning(this.$t('i18n_ai_config_model_fetch_empty'))
              return
            }
            const existing = new Set(this.providerForm.models.map((item) => item.id))
            list.forEach((item) => {
              if (!existing.has(item.id)) {
                this.providerForm.models.push({
                  _key: this.nextAiKey(),
                  id: item.id,
                  name: item.name || item.id,
                  contextWindow: this.aiConfig.contextWindow,
                  maxTokens: this.aiConfig.maxTokens,
                  thinkingSupported: false,
                  temperature: null
                })
                existing.add(item.id)
              }
            })
            $message.success(this.$t('i18n_ai_config_model_fetch_ok', { count: list.length }))
          }
        })
        .catch(() => {
          // 失败提示由 axios 拦截器统一给出
        })
        .finally(() => {
          this.providerModelsLoading = false
        })
    },
    saveProviderModal() {
      const form = this.providerForm
      const name = (form.name || '').trim()
      if (!name) {
        $message.warning(this.$t('i18n_ai_config_provider_name_required'))
        return
      }
      const baseUrl = (form.baseUrl || '').trim()
      if (baseUrl && (!/^https?:\/\//i.test(baseUrl) || baseUrl.length > 500)) {
        $message.warning(this.$t('i18n_ai_config_base_url_invalid'))
        return
      }
      const models = (form.models || [])
        .filter((model) => model.id && model.id.trim())
        .map((model) => ({
          ...model,
          id: model.id.trim(),
          name: (model.name || '').trim() || model.id.trim()
        }))
      const provider = {
        ...form,
        id: form.id || 'p_' + Date.now().toString(36) + Math.random().toString(36).slice(2, 7),
        name,
        baseUrl,
        models
      }
      const list = [...this.aiConfig.providers]
      const index = list.findIndex((item) => item.id === this.providerEditingId)
      if (index >= 0) {
        list.splice(index, 1, provider)
      } else {
        list.push(provider)
      }
      this.aiConfig.providers = list
      if (!this.aiConfig.defaultProviderId) {
        this.aiConfig.defaultProviderId = provider.id
        this.aiConfig.defaultModel = models[0] ? models[0].id : ''
      }
      this.providerModalOpen = false
    },
    addPrompt() {
      this.promptEditingIndex = -1
      this.promptForm = { id: '', name: '', content: '' }
      this.promptModalOpen = true
    },
    editPrompt(record) {
      this.promptEditingIndex = this.aiConfig.prompts.findIndex((item) => item.id === record.id)
      this.promptForm = { ...record }
      this.promptModalOpen = true
    },
    removePrompt(record) {
      $confirm({
        title: this.$t('i18n_ai_config_delete_prompt'),
        content: this.$t('i18n_ai_config_delete_prompt_confirm'),
        okText: this.$t('i18n_e83a256e4f'),
        cancelText: this.$t('i18n_625fb26b4b'),
        onOk: () => {
          this.aiConfig.prompts = this.aiConfig.prompts.filter((item) => item.id !== record.id)
        }
      })
    },
    savePromptModal() {
      const name = (this.promptForm.name || '').trim()
      if (!name) {
        $message.warning(this.$t('i18n_ai_config_prompt_name_required'))
        return
      }
      const prompt = {
        ...this.promptForm,
        id: this.promptForm.id || 'q_' + Date.now().toString(36) + Math.random().toString(36).slice(2, 7),
        name
      }
      const list = [...this.aiConfig.prompts]
      if (this.promptEditingIndex >= 0) {
        list.splice(this.promptEditingIndex, 1, prompt)
      } else {
        list.push(prompt)
      }
      this.aiConfig.prompts = list
      this.promptModalOpen = false
    },
    saveAiConfigHandler() {
      const form = this.$refs.aiConfigForm
      if (!form) {
        return
      }
      form
        .validate()
        .then(() => {
          this.aiConfigSaving = true
          const providers = (this.aiConfig.providers || []).map((item) => ({
            id: item.id,
            name: item.name,
            protocol: item.protocol,
            baseUrl: item.baseUrl,
            enabled: item.enabled,
            apiKey: item.apiKey || '',
            clearApiKey: item.clearApiKey === true,
            models: (item.models || [])
              .filter((model) => model.id && model.id.trim())
              .map((model) => ({
                id: model.id.trim(),
                name: (model.name || '').trim() || model.id.trim(),
                contextWindow: model.contextWindow,
                maxTokens: model.maxTokens,
                thinkingSupported: model.thinkingSupported === true,
                temperature: typeof model.temperature === 'number' ? model.temperature : null
              }))
          }))
          const prompts = (this.aiConfig.prompts || []).map((item) => ({
            id: item.id,
            name: item.name,
            content: item.content || ''
          }))
          return saveAiConfig({
            enabled: this.aiConfig.enabled,
            systemPrompt: this.aiConfig.systemPrompt,
            historyLimit: this.aiConfig.historyLimit,
            maxTokens: this.aiConfig.maxTokens,
            temperature: this.aiConfig.temperature,
            rateLimitPerMinute: this.aiConfig.rateLimitPerMinute,
            providers: JSON.stringify(providers),
            prompts: JSON.stringify(prompts),
            defaultProviderId: this.aiConfig.defaultProviderId,
            defaultModel: this.aiConfig.defaultModel,
            thinking: this.aiConfig.thinking,
            contextWindow: this.aiConfig.contextWindow,
            compressionEnabled: this.aiConfig.compressionEnabled,
            compressionThreshold: this.aiConfig.compressionThreshold,
            compressionKeepMessages: this.aiConfig.compressionKeepMessages
          })
            .then((res) => {
              if (res.code === 200) {
                $notification.success({
                  message: res.msg
                })
                if (res.data) {
                  this.applyAiConfig(res.data)
                }
                // 保存后刷新顶栏入口状态（开关 / 是否已配置）
                useAiStore().refreshStatus()
              }
            })
            .finally(() => {
              this.aiConfigSaving = false
            })
        })
        .catch(() => {})
    }
  }
}
</script>
<style scoped>
.ai-config-panel {
  min-height: 0;
}
</style>
