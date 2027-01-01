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
  <a-tabs v-model:active-key="activeKey" @change="tabChange">
    <a-tab-pane key="1">
      <template #tab>
        <span>
          <SettingOutlined />
          {{ $t('i18n_3181790b4b') }}
        </span>
      </template>

      <a-form ref="editForm" :model="temp">
        <a-form-item>
          <code-editor
            v-model:content="temp.content"
            file-suffix="conf.yml"
            :options="{ mode: 'yaml', tabSize: 2 }"
            :show-tool="true"
            height="calc(100vh - 200px)"
          >
            <template #tool_before>
              <a-alert v-if="temp.file" show-icon :message="`${$t('i18n_37c1eb9b23')}:${temp.file}`" />
            </template>
          </code-editor>
        </a-form-item>
        <a-form-item :wrapper-col="{ span: 14, offset: 2 }">
          <a-space>
            <a-button type="primary" class="btn" @click="onSubmit(false)">{{ $t('i18n_be5fbbe34c') }}</a-button>
            <a-button type="primary" danger class="btn" @click="onSubmit(true)">{{ $t('i18n_6aab88d6a3') }}</a-button>
          </a-space>
        </a-form-item>
      </a-form>
    </a-tab-pane>
    <a-tab-pane key="2" class="ip-config-panel">
      <template #tab>
        <span>
          <LockOutlined />
          {{ $t('i18n_decef97c7c') }}
        </span>
      </template>
      <a-alert :message="`${$t('i18n_22cf31df5d')}${ipTemp.ip}`" type="success" />
      <a-alert :message="$t('i18n_578adf7a12')" style="margin-top: 10px" banner />
      <a-alert :message="$t('i18n_49645e398b')" style="margin-top: 10px" banner />
      <a-form
        ref="editIpConfigForm"
        style="margin-top: 10px"
        :model="ipTemp"
        :label-col="{ span: 2 }"
        :wrapper-col="{ span: 20 }"
      >
        <a-form-item name="prohibited">
          <template #label>
            <a-space align="center">
              <a-tooltip>
                <template #title>{{ $t('i18n_02db59c146') }} </template>
                <StopFilled />
                IP{{ $t('i18n_ff1fda9e47') }}
              </a-tooltip>
            </a-space>
          </template>
          <a-textarea
            v-model:value="ipTemp.prohibited"
            :rows="8"
            class="ip-list-config"
            :placeholder="$t('i18n_5569a840c8')"
          />
        </a-form-item>
        <a-form-item name="allowed">
          <template #label>
            <a-space align="center">
              <a-tooltip>
                <template #title> {{ $t('i18n_8e331a52de') }} </template>
                <CheckCircleFilled />
                IP{{ $t('i18n_98a315c0fc') }}
              </a-tooltip>
            </a-space>
          </template>
          <a-textarea
            v-model:value="ipTemp.allowed"
            :rows="8"
            class="ip-list-config"
            :placeholder="$t('i18n_847afa1ff2')"
          />
        </a-form-item>

        <a-form-item :wrapper-col="{ offset: 10 }" class="ip-config-button">
          <a-button type="primary" class="btn" @click="onSubmitIp()">{{ $t('i18n_be5fbbe34c') }}</a-button>
        </a-form-item>
      </a-form>
    </a-tab-pane>

    <!-- 全局代理 -->
    <a-tab-pane key="6">
      <template #tab>
        <span>
          <ApiOutlined />
          {{ $t('i18n_a0d0ebc519') }}
        </span>
      </template>
      <a-alert :message="`${$t('i18n_c9b79a2b4f')}`" style="margin-top: 10px; margin-bottom: 20px" banner />
      <a-row justify="center" type="flex">
        <a-form ref="editProxyForm" :model="proxyConfigData">
          <a-row v-for="(item, index) in proxyConfigData.globalProxy" :key="index">
            <a-space>
              <a-form-item :label="$t('i18n_3ac34faf6d')" name="pattern">
                <a-input
                  v-model:value="item.pattern"
                  style="width: 30vw"
                  :max-length="200"
                  :placeholder="$t('i18n_0a9634edf2')"
                >
                </a-input>
              </a-form-item>
              <a-form-item :label="$t('i18n_fc954d25ec')">
                <a-input v-model:value="item.proxyAddress" style="width: 30vw" :placeholder="$t('i18n_dcf14deb0e')">
                  <template #addonBefore>
                    <a-select v-model:value="item.proxyType" style="width: 100px">
                      <a-select-option value="HTTP">HTTP</a-select-option>
                      <a-select-option value="SOCKS">SOCKS</a-select-option>
                      <a-select-option value="DIRECT">DIRECT</a-select-option>
                    </a-select>
                  </template>
                </a-input>
              </a-form-item>
              <a-form-item>
                <a-button
                  type="primary"
                  danger
                  size="small"
                  :disabled="proxyConfigData.globalProxy && proxyConfigData.globalProxy.length <= 1"
                  @click="
                    () => {
                      proxyConfigData.globalProxy && proxyConfigData.globalProxy.splice(index, 1)
                    }
                  "
                >
                  {{ $t('i18n_2f4aaddde3') }}
                </a-button>
              </a-form-item>
            </a-space>
          </a-row>

          <a-form-item>
            <a-space>
              <a-button
                type="primary"
                @click="
                  () => {
                    proxyConfigData = {
                      ...proxyConfigData,
                      globalProxy: [
                        ...proxyConfigData.globalProxy,
                        {
                          proxyType: 'HTTP'
                        }
                      ]
                    }
                  }
                "
                >{{ $t('i18n_66ab5e9f24') }}</a-button
              >
              <a-button type="primary" @click="saveProxyConfigHannder">{{ $t('i18n_be5fbbe34c') }}</a-button>
            </a-space>
          </a-form-item>
        </a-form>
      </a-row>
    </a-tab-pane>

    <!-- IP 归属地数据库 -->
    <a-tab-pane key="7">
      <template #tab>
        <span>
          <GlobalOutlined />
          {{ $t('i18n_6b49e5b44b') }}
        </span>
      </template>
      <a-alert :message="$t('i18n_d69d8e67c1')" style="margin-top: 10px; margin-bottom: 20px" banner />
      <a-form :model="ipRegionTemp" :label-col="{ span: 4 }" :wrapper-col="{ span: 16 }">
        <a-form-item :label="$t('i18n_6697e4f93d')">
          <a-switch v-model:checked="ipRegionTemp.autoUpdate" />
        </a-form-item>
        <a-form-item :label="$t('i18n_4602f91232')">
          <a-input-number v-model:value="ipRegionTemp.updateIntervalDays" :min="1" :max="365" />
        </a-form-item>
        <a-form-item :label="$t('i18n_6e2c43642e')">
          <a-input v-model:value="ipRegionTemp.v4Url" :placeholder="$t('i18n_f85dbba40c')" />
        </a-form-item>
        <a-form-item :label="$t('i18n_178de31883')">
          <a-input v-model:value="ipRegionTemp.v6Url" :placeholder="$t('i18n_f85dbba40c')" />
        </a-form-item>
        <a-form-item :wrapper-col="{ offset: 4, span: 16 }">
          <a-space>
            <a-button type="primary" @click="saveIpRegionConfigHandler">{{ $t('i18n_be5fbbe34c') }}</a-button>
            <a-button :loading="ipRegionStatus.updating" @click="updateIpRegionNowHandler">
              {{ $t('i18n_2541ca4876') }}
            </a-button>
          </a-space>
        </a-form-item>
      </a-form>
      <a-descriptions bordered size="small" :column="2" style="margin-bottom: 20px">
        <a-descriptions-item :label="$t('i18n_6416724292')">
          <template v-if="ipRegionStatus.v4 && ipRegionStatus.v4.exists">
            {{ formatIpRegionSize(ipRegionStatus.v4.size) }} / {{ parseTime(ipRegionStatus.v4.lastModified) }}
            <a-tag v-if="!ipRegionStatus.v4.valid" color="red">{{ $t('i18n_467b3e0314') }}</a-tag>
          </template>
          <template v-else>{{ $t('i18n_467b3e0314') }}</template>
        </a-descriptions-item>
        <a-descriptions-item :label="$t('i18n_146495d841')">
          <template v-if="ipRegionStatus.v6 && ipRegionStatus.v6.exists">
            {{ formatIpRegionSize(ipRegionStatus.v6.size) }} / {{ parseTime(ipRegionStatus.v6.lastModified) }}
            <a-tag v-if="!ipRegionStatus.v6.valid" color="red">{{ $t('i18n_467b3e0314') }}</a-tag>
          </template>
          <template v-else>{{ $t('i18n_467b3e0314') }}</template>
        </a-descriptions-item>
        <a-descriptions-item :label="$t('i18n_06dc9b387c')" :span="2">
          <template v-if="ipRegionStatus.lastUpdateTime">
            {{ parseTime(ipRegionStatus.lastUpdateTime) }}
            <a-tag :color="ipRegionStatus.lastUpdateSuccess ? 'green' : 'red'">
              {{ ipRegionStatus.lastUpdateSuccess ? $t('i18n_55aa6366c0') : $t('i18n_930442e2f4') }}
            </a-tag>
            <span>{{ ipRegionStatus.lastUpdateMessage }}</span>
          </template>
          <template v-else>-</template>
        </a-descriptions-item>
      </a-descriptions>
      <a-space style="margin-bottom: 20px">
        <a-upload :file-list="[]" accept=".xdb" :before-upload="(file) => beforeIpRegionUpload(file, 'v4')">
          <a-button>{{ $t('i18n_921d064a6a') }} (IPv4)</a-button>
        </a-upload>
        <a-upload :file-list="[]" accept=".xdb" :before-upload="(file) => beforeIpRegionUpload(file, 'v6')">
          <a-button>{{ $t('i18n_921d064a6a') }} (IPv6)</a-button>
        </a-upload>
      </a-space>
      <a-form :model="ipRegionTest" :label-col="{ span: 4 }" :wrapper-col="{ span: 16 }">
        <a-form-item :label="$t('i18n_b6cbe6d3b7')">
          <a-space>
            <a-input v-model:value="ipRegionTest.ip" :placeholder="$t('i18n_9ec8646f06')" style="width: 260px" />
            <a-button @click="lookupIpRegionHandler">{{ $t('i18n_b6cbe6d3b7') }}</a-button>
          </a-space>
        </a-form-item>
        <a-form-item :label="$t('i18n_963b852b7d')">
          <span>{{ ipRegionTest.region }}</span>
        </a-form-item>
      </a-form>
    </a-tab-pane>

    <!-- Jpom 助手 -->
    <a-tab-pane key="ai">
      <template #tab>
        <span>
          <RobotOutlined />
          {{ $t('i18n_ai_assistant') }}
        </span>
      </template>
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
          :label-col="{ flex: '140px' }"
          :wrapper-col="{ flex: '1 1 0' }"
        >
          <a-form-item :label="$t('i18n_ai_config_enabled')" name="enabled" :help="$t('i18n_ai_config_enabled_help')">
            <a-switch v-model:checked="aiConfig.enabled" />
          </a-form-item>
          <a-form-item :label="$t('i18n_ai_config_protocol')" name="protocol" :help="$t('i18n_ai_config_protocol_help')">
            <a-select v-model:value="aiConfig.protocol" style="width: 240px">
              <a-select-option value="openai">{{ $t('i18n_ai_config_protocol_openai') }}</a-select-option>
              <a-select-option value="anthropic">{{ $t('i18n_ai_config_protocol_anthropic') }}</a-select-option>
            </a-select>
          </a-form-item>
          <a-form-item :label="$t('i18n_ai_config_base_url')" name="baseUrl" :help="$t('i18n_ai_config_base_url_help')">
            <a-input
              v-model:value="aiConfig.baseUrl"
              :maxlength="500"
              :placeholder="$t('i18n_ai_config_base_url_placeholder')"
            />
          </a-form-item>
          <a-form-item :label="$t('i18n_ai_config_model')" name="model" :help="$t('i18n_ai_config_model_help')">
            <a-space>
              <a-auto-complete
                v-model:value="aiConfig.model"
                v-model:open="aiModelDropdownOpen"
                :options="aiModelOptions"
                :maxlength="200"
                :placeholder="$t('i18n_ai_config_model_placeholder')"
                style="width: 280px"
                @select="aiModelDropdownOpen = false"
              />
              <a-button :loading="aiModelsLoading" @click="fetchAiModelsHandler">
                {{ $t('i18n_ai_config_model_fetch') }}
              </a-button>
            </a-space>
          </a-form-item>
          <a-form-item :label="$t('i18n_ai_config_api_key')" name="apiKey" :help="apiKeyHelp">
            <a-space>
              <a-input-password
                v-model:value="aiConfig.apiKey"
                :disabled="aiConfig.clearApiKey"
                :placeholder="$t('i18n_ai_config_api_key_placeholder')"
                autocomplete="new-password"
              />
              <a-button v-if="aiConfig.apiKeyConfigured || aiConfig.clearApiKey" @click="toggleClearApiKey">
                {{
                  aiConfig.clearApiKey ? $t('i18n_ai_config_api_key_clear_cancel') : $t('i18n_ai_config_api_key_clear')
                }}
              </a-button>
            </a-space>
          </a-form-item>
          <a-form-item
            :label="$t('i18n_ai_config_system_prompt')"
            name="systemPrompt"
            :help="$t('i18n_ai_config_system_prompt_help')"
          >
            <a-textarea
              v-model:value="aiConfig.systemPrompt"
              :auto-size="{ minRows: 2, maxRows: 6 }"
              :maxlength="4000"
              :placeholder="$t('i18n_ai_config_system_prompt_placeholder')"
            />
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
          <a-form-item :label="' '" :colon="false">
            <a-button type="primary" :loading="aiConfigSaving" @click="saveAiConfigHandler">
              {{ $t('i18n_be5fbbe34c') }}
            </a-button>
          </a-form-item>
        </a-form>
      </a-spin>
    </a-tab-pane>
  </a-tabs>
</template>
<script>
import {
  editConfig,
  editIpConfig,
  getConfigData,
  getIpConfigData,
  getProxyConfig,
  getIpRegionStatus,
  lookupIpRegion,
  saveIpRegionConfig,
  saveProxyConfig,
  systemInfo,
  updateIpRegionNow,
  uploadIpRegionDatabase
} from '@/api/system'
import codeEditor from '@/components/codeEditor'
import { parseTime, RESTART_UPGRADE_WAIT_TIME_COUNT } from '@/utils/const'
import { getAiConfig, saveAiConfig } from '@/api/ai'
import { fetchAiModels } from '@/api/ai'
import { useAiStore } from '@/stores/ai'

export default {
  components: {
    codeEditor
  },
  inject: ['globalLoading'],
  data() {
    return {
      temp: {
        content: ''
      },
      ipTemp: {
        allowed: '',
        prohibited: ''
      },

      checkCount: 0,

      proxyConfigData: {
        globalProxy: [
          {
            proxyType: 'HTTP'
          }
        ]
      },

      ipRegionStatus: {
        v4: {},
        v6: {}
      },
      ipRegionTemp: {
        autoUpdate: true,
        updateIntervalDays: 7,
        v4Url: '',
        v6Url: ''
      },
      ipRegionTest: {
        ip: '',
        region: ''
      },
      activeKey: '1',
      aiConfig: {
        enabled: false,
        baseUrl: '',
        model: '',
        apiKey: '',
        apiKeyConfigured: false,
        clearApiKey: false,
        protocol: 'openai',
        systemPrompt: '',
        historyLimit: 20,
        maxTokens: 1024,
        temperature: 0.7,
        rateLimitPerMinute: 20
      },
      aiConfigLoading: false,
      aiConfigSaving: false,
      aiModelOptions: [],
      aiModelsLoading: false,
      aiModelDropdownOpen: false,
      aiConfigLoadError: '',
      aiConfigRules: {
        baseUrl: [{ validator: this.validateAiBaseUrl, trigger: 'blur' }],
        model: [{ max: 200, message: this.$t('i18n_ai_config_model_invalid'), trigger: 'blur' }],
        systemPrompt: [{ max: 4000, message: this.$t('i18n_ai_config_system_prompt_invalid'), trigger: 'blur' }],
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
    }
  },
  watch: {
    '$route.query.tab'() {
      if (this.applyRouteTab()) {
        this.tabChange(this.activeKey)
      }
    }
  },
  mounted() {
    this.applyRouteTab()
    if (this.activeKey !== 'ai') {
      this.loadAiConfig()
    }
    this.tabChange(this.activeKey)
  },
  activated() {
    if (this.applyRouteTab()) {
      this.tabChange(this.activeKey)
    }
  },
  methods: {
    parseTime,
    // load data
    loadConfitData() {
      getConfigData().then((res) => {
        if (res.code === 200) {
          this.temp.content = res.data.content
          this.temp.file = res.data.file
        }
      })
    },
    // 加载 ip 授权配置
    loadIpConfigData() {
      getIpConfigData().then((res) => {
        if (res.code === 200) {
          if (res.data) {
            this.ipTemp = res.data
          }
        }
      })
    },

    // submit
    onSubmit(restart) {
      $confirm({
        title: this.$t('i18n_c4535759ee'),
        zIndex: 1009,
        content: this.$t('i18n_863a95c914'),
        okText: this.$t('i18n_e83a256e4f'),
        cancelText: this.$t('i18n_625fb26b4b'),
        onOk: () => {
          this.temp.restart = restart
          return editConfig(this.temp).then((res) => {
            if (res.code === 200) {
              // 成功
              $notification.success({
                message: res.msg
              })
              if (this.temp.restart) {
                this.startCheckRestartStatus(res.msg)
              }
            }
          })
        }
      })
    },
    startCheckRestartStatus(msg) {
      this.checkCount = 0

      this.globalLoading({
        spinning: true,
        tip: (msg || this.$t('i18n_85da2e5bb1')) + `,${this.$t('i18n_809b12d6a0')},${this.$t('i18n_af013dd9dc')}`
      })
      setTimeout(() => {
        //
        this.timer = setInterval(() => {
          systemInfo()
            .then((res) => {
              if (res.code === 200) {
                clearInterval(this.timer)
                this.globalLoading({
                  spinning: false
                })
                $notification.success({
                  message: this.$t('i18n_906f6102a7')
                })

                setTimeout(() => {
                  location.reload()
                }, 1000)
              } else {
                if (this.checkCount > RESTART_UPGRADE_WAIT_TIME_COUNT) {
                  $notification.warning({
                    message: this.$t('i18n_953ec2172b') + (res.msg || '')
                  })
                  this.globalLoading({
                    spinning: false
                  })
                  clearInterval(this.timer)
                }
              }
            })
            .catch((error) => {
              console.error(error)
              if (this.checkCount > RESTART_UPGRADE_WAIT_TIME_COUNT) {
                this.globalLoading({
                  spinning: false
                })
                $notification.error({
                  message: this.$t('i18n_0e502fed63')
                })
                clearInterval(this.timer)
              }
            })
          this.checkCount = this.checkCount + 1
        }, 2000)
      }, 6000)
    },
    // submit ip config
    onSubmitIp() {
      $confirm({
        title: this.$t('i18n_c4535759ee'),
        zIndex: 1009,
        content: this.$t('i18n_a2e62165dc'),
        okText: this.$t('i18n_e83a256e4f'),
        cancelText: this.$t('i18n_625fb26b4b'),
        onOk: () => {
          return editIpConfig(this.ipTemp).then((res) => {
            if (res.code === 200) {
              // 成功
              $notification.success({
                message: res.msg
              })
            }
          })
        }
      })
    },

    // 加载
    loadProxyConfig() {
      getProxyConfig().then((res) => {
        if (res.data && res.data.length) {
          this.proxyConfigData = { globalProxy: res.data }
        }
      })
    },
    // 保存
    saveProxyConfigHannder() {
      saveProxyConfig(this.proxyConfigData.globalProxy).then((res) => {
        if (res.code === 200) {
          // 成功
          $notification.success({
            message: res.msg
          })
        }
      })
    },
    // 加载 IP 归属地数据库状态
    loadIpRegionStatus() {
      getIpRegionStatus().then((res) => {
        if (res.code === 200) {
          this.ipRegionStatus = res.data
          this.ipRegionTemp = {
            autoUpdate: res.data.autoUpdate,
            updateIntervalDays: res.data.updateIntervalDays,
            v4Url: res.data.v4Url,
            v6Url: res.data.v6Url
          }
          if (res.data.updating) {
            setTimeout(() => {
              this.loadIpRegionStatus()
            }, 2000)
          }
        }
      })
    },
    // 保存 IP 归属地数据库配置
    saveIpRegionConfigHandler() {
      saveIpRegionConfig(this.ipRegionTemp).then((res) => {
        if (res.code === 200) {
          $notification.success({
            message: res.msg
          })
          this.loadIpRegionStatus()
        }
      })
    },
    // 立即更新 IP 归属地数据库
    updateIpRegionNowHandler() {
      updateIpRegionNow().then((res) => {
        if (res.code === 200) {
          $notification.info({
            message: res.msg
          })
          this.ipRegionStatus.updating = true
          setTimeout(() => {
            this.loadIpRegionStatus()
          }, 2000)
        }
      })
    },
    // 手动上传 IP 归属地数据库
    beforeIpRegionUpload(file, version) {
      const formData = new FormData()
      formData.append('file', file)
      formData.append('version', version)
      uploadIpRegionDatabase(formData).then((res) => {
        if (res.code === 200) {
          $notification.success({
            message: res.msg
          })
          this.loadIpRegionStatus()
        }
      })
      return false
    },
    // 测试查询 IP 归属地
    lookupIpRegionHandler() {
      lookupIpRegion({ ip: this.ipRegionTest.ip }).then((res) => {
        if (res.code === 200) {
          this.ipRegionTest.region = res.data.region
        }
      })
    },
    formatIpRegionSize(size) {
      if (!size) {
        return '0 B'
      }
      if (size < 1024) {
        return size + ' B'
      }
      if (size < 1024 * 1024) {
        return (size / 1024).toFixed(1) + ' KB'
      }
      return (size / 1024 / 1024).toFixed(1) + ' MB'
    },
    // 切换
    tabChange(activeKey) {
      if (activeKey === '1') {
        this.loadConfitData()
      } else if (activeKey === '2') {
        this.loadIpConfigData()
      } else if (activeKey === '6') {
        //
        this.loadProxyConfig()
      } else if (activeKey === '7') {
        this.loadIpRegionStatus()
      } else if (activeKey === 'ai') {
        this.loadAiConfig()
      }
    },
    // 路由参数 tab=ai 时切到 Jpom 助手标签
    applyRouteTab() {
      const tab = this.$route && this.$route.query ? this.$route.query.tab : ''
      if (!tab || tab === this.activeKey) {
        return false
      }
      this.activeKey = tab
      return true
    },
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
    applyAiConfig(data) {
      this.aiConfig = {
        enabled: data.enabled === true,
        baseUrl: data.baseUrl || '',
        model: data.model || '',
        apiKey: '',
        apiKeyConfigured: data.apiKeyConfigured === true,
        clearApiKey: false,
        protocol: data.protocol || 'openai',
        systemPrompt: data.systemPrompt || '',
        historyLimit: data.historyLimit || 20,
        maxTokens: data.maxTokens || 1024,
        temperature: typeof data.temperature === 'number' ? data.temperature : 0.7,
        rateLimitPerMinute: data.rateLimitPerMinute || 20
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
    toggleClearApiKey() {
      this.aiConfig.clearApiKey = !this.aiConfig.clearApiKey
      if (this.aiConfig.clearApiKey) {
        this.aiConfig.apiKey = ''
      }
    },
    // 按当前协议/地址/API Key 拉取模型服务可用模型（OpenAI 兼容 GET /models，Anthropic GET /models）
    fetchAiModelsHandler() {
      this.aiModelsLoading = true
      fetchAiModels({
        protocol: this.aiConfig.protocol,
        baseUrl: this.aiConfig.baseUrl,
        apiKey: this.aiConfig.apiKey
      })
        .then((res) => {
          if (res.code === 200) {
            const list = Array.isArray(res.data) ? res.data : []
            this.aiModelOptions = list.map((item) => ({
              value: item.id,
              label: item.name && item.name !== item.id ? `${item.id}（${item.name}）` : item.id
            }))
            if (!this.aiModelOptions.length) {
              $message.warning(this.$t('i18n_ai_config_model_fetch_empty'))
            } else {
              $message.success(this.$t('i18n_ai_config_model_fetch_ok', { count: this.aiModelOptions.length }))
              this.aiModelDropdownOpen = true
              if (!this.aiConfig.model && this.aiModelOptions.length === 1) {
                this.aiConfig.model = this.aiModelOptions[0].value
              }
            }
          }
        })
        .catch(() => {
          // 失败提示由 axios 拦截器统一给出
        })
        .finally(() => {
          this.aiModelsLoading = false
        })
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
          return saveAiConfig({
            enabled: this.aiConfig.enabled,
            protocol: this.aiConfig.protocol,
            baseUrl: this.aiConfig.baseUrl,
            model: this.aiConfig.model,
            apiKey: this.aiConfig.apiKey,
            clearApiKey: this.aiConfig.clearApiKey,
            systemPrompt: this.aiConfig.systemPrompt,
            historyLimit: this.aiConfig.historyLimit,
            maxTokens: this.aiConfig.maxTokens,
            temperature: this.aiConfig.temperature,
            rateLimitPerMinute: this.aiConfig.rateLimitPerMinute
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
