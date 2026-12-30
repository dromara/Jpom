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
  <!--
    升级包状态：把「Agent 版本 / 包类型 / 每类包版本与下载入口 / 混合部署提示 / 升级协议」
    收进一个 Popover，工具栏只留一枚状态徽标（缺包数量），避免顶部信息占多行。
  -->
  <a-popover
    v-model:open="open"
    trigger="click"
    placement="bottomRight"
    :overlay-style="{ width: '420px' }"
    destroy-tooltip-on-hide
  >
    <template #title>
      <span>{{ $t('i18n_d02bd59f32') }}</span>
    </template>
    <template #content>
      <div class="agent-package__panel" data-testid="agent-package-panel">
        <!-- 混合部署：两类包缺一不可，说明放在包清单正上方（替代原来占满一行的告警条） -->
        <a-alert v-if="clusterAlert" type="warning" show-icon :message="clusterAlert" class="agent-package__alert" />
        <div v-for="row in rows" :key="row.key" class="agent-package__row" :data-engine="row.engine">
          <div class="agent-package__row-head">
            <span class="agent-package__row-name">{{ row.name }}</span>
            <a-tag :color="row.color" class="agent-package__tag">{{ row.statusText }}</a-tag>
          </div>
          <!-- 旧格式：Go 插件端包此前以 .jar 容器分发，保留兼容但下一个大版本移除 -->
          <div v-if="row.legacyFormat" class="agent-package__row-legacy">{{ $t('i18n_9a80dae6') }}</div>
          <div class="agent-package__row-foot">
            <span class="agent-package__row-meta">
              <template v-if="row.timeStamp">{{ $t('i18n_3f78f88499') }}{{ row.timeStamp }}</template>
            </span>
            <span class="agent-package__row-actions">
              <!-- 手动上传：按这一行的类型/平台选文件，不必先猜槽位 -->
              <a-button type="link" size="small" class="agent-package__upload" @click="onUpload(row)">
                <UploadOutlined />{{ $t('i18n_080b914139') }}
              </a-button>
              <a-button
                v-if="row.needDownload"
                type="link"
                size="small"
                class="agent-package__download"
                :loading="downloading"
                @click="onDownload(row)"
              >
                <DownloadOutlined />{{ row.actionText }}
              </a-button>
            </span>
          </div>
        </div>
        <a-divider class="agent-package__divider" />
        <div class="agent-package__meta">
          <a-tooltip :title="`${$t('i18n_3f78f88499')}${agentTimeStamp || '---'}`">
            <span>Agent{{ $t('i18n_2684c4634d') }}{{ agentVersion || '---' }}</span>
          </a-tooltip>
          <template v-if="packageTypeLabel">
            <span class="agent-package__meta-sep">·</span>
            <span>{{ $t('i18n_52d9520ee1') }}: {{ packageTypeLabel }}</span>
          </template>
        </div>
        <div class="agent-package__protocol">
          <span class="agent-package__protocol-label">{{ $t('i18n_0836332bf6') }}</span>
          <a-select :value="protocol" size="small" style="width: 160px" @change="onProtocolChange">
            <a-select-option value="WebSocket">WebSocket</a-select-option>
            <a-select-option value="Http">Http</a-select-option>
          </a-select>
        </div>
      </div>
    </template>
    <a-button type="text" size="small" class="agent-package__trigger" data-testid="agent-package-trigger">
      <CloudDownloadOutlined />
      <span>{{ $t('i18n_d02bd59f32') }}</span>
      <a-tag :color="summary.color" class="agent-package__trigger-tag">{{ summary.text }}</a-tag>
      <DownOutlined class="agent-package__trigger-arrow" />
    </a-button>
  </a-popover>
</template>
<script>
export default {
  name: 'AgentPackagePanel',
  props: {
    /**
     * 服务端聚合的升级包总览：{ engines: {java, go, unknown}, packages: [], latestVersion }
     */
    overview: {
      type: Object,
      default: () => ({ engines: {}, packages: [], latestVersion: '' })
    },
    /** 服务端已下载好的升级包版本（插件端升级时实际推送的包） */
    agentVersion: {
      type: String,
      default: ''
    },
    agentTimeStamp: {
      type: String,
      default: ''
    },
    /** 本地升级包类型文案，例如「Java 升级包」「Go 插件端包 (linux/amd64)」 */
    packageTypeLabel: {
      type: String,
      default: ''
    },
    /** 升级推送协议 WebSocket / Http */
    protocol: {
      type: String,
      default: undefined
    },
    downloading: {
      type: Boolean,
      default: false
    }
  },
  emits: ['download', 'upload', 'update:protocol'],
  data() {
    return {
      open: false
    }
  },
  computed: {
    /**
     * 集群插件端类型：mixed（Java 与 Go 并存）/ java / go（服务端按资产表统计，不受列表分页影响）
     */
    clusterType() {
      const engines = this.overview.engines || {}
      const java = engines.java || 0
      const go = engines.go || 0
      if (java > 0 && go > 0) {
        return 'mixed'
      }
      return go > 0 ? 'go' : 'java'
    },
    /**
     * 混合部署提示：需要分别准备两类升级包，缺哪类哪类升不了
     */
    clusterAlert() {
      if (this.clusterType !== 'mixed') {
        return ''
      }
      const engines = this.overview.engines || {}
      // 文案随 Go 槽位改名（「Go 升级容器」→「Go 插件端包」）；旧 key 保留兼容，不再引用
      return this.$t('i18n_a1a695b1', { java: engines.java || 0, go: engines.go || 0 })
    },
    /**
     * 按引擎/平台拆出来的升级包行（混合时 Java 与 Go 各一行，Go 按平台各一行）
     */
    rows() {
      const latest = this.overview.latestVersion || ''
      return (this.overview.packages || []).map((item) => {
        // Go 槽位统一叫「Go 插件端包」（旧文案「Go 升级容器」的 key 保留兼容，不再引用）
        const typeText = item.engine === 'go' ? this.$t('i18n_fee79ec1') : this.$t('i18n_6fb5d67e27')
        const platformText = item.engine === 'go' && item.platform ? ` (${item.platform})` : ''
        const actionText = item.engine === 'go' ? this.$t('i18n_032ffd67') : this.$t('i18n_df3f233fb3')
        // 旧格式：仍是 .jar 容器的 Go 插件端包（新格式为 .tar.gz），保留兼容但下一个大版本移除
        const legacyFormat = item.engine === 'go' && /\.jar$/i.test(item.fileName || '')
        let statusText
        let color
        let needDownload = false
        if (item.missing) {
          statusText = this.$t('i18n_7c166a0415')
          color = 'pink'
          needDownload = true
        } else if (item.latestKnown && !item.upToDate) {
          statusText = `${item.version} → ${latest}`
          color = 'orange'
          needDownload = true
        } else {
          statusText = `${item.version || '---'}${item.upToDate ? ' ' + this.$t('i18n_72ac9a729b') : ''}`
          color = 'green'
        }
        return {
          key: `${item.engine}-${item.platform || ''}`,
          engine: item.engine,
          platform: item.platform,
          name: `${typeText}${platformText}`,
          statusText,
          color,
          needDownload,
          actionText,
          legacyFormat,
          timeStamp: item.timeStamp || ''
        }
      })
    },
    /**
     * 工具栏徽标：只暴露「有无待准备的包」，细节留在面板里
     */
    summary() {
      const pending = this.rows.filter((row) => row.needDownload).length
      if (pending > 0) {
        return { text: this.$t('i18n_47a8c16353', { count: pending }), color: 'orange' }
      }
      return { text: this.$t('i18n_pipeline_version_exists'), color: 'green' }
    }
  },
  methods: {
    onDownload(row) {
      // 先收起面板：Popover 层级高于确认框，不收起会挡住「确认/取消」
      this.open = false
      this.$emit('download', row)
    },
    onUpload(row) {
      this.open = false
      this.$emit('upload', { engine: row.engine, platform: row.platform || '' })
    },
    onProtocolChange(value) {
      this.$emit('update:protocol', value)
    }
  }
}
</script>
<style scoped>
.agent-package__trigger {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding-inline: 6px;
}

.agent-package__trigger-tag {
  margin-inline-end: 0;
}

.agent-package__trigger-arrow {
  font-size: 10px;
  color: var(--jp-color-text-tertiary);
}

.agent-package__alert {
  margin-bottom: 10px;
}

.agent-package__row + .agent-package__row {
  margin-top: 10px;
}

.agent-package__row-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: nowrap;
}

.agent-package__row-name {
  flex: 0 0 auto;
  white-space: nowrap;
}

.agent-package__tag {
  margin-inline-end: 0;
  white-space: nowrap;
}

.agent-package__row-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  min-height: 22px;
}

.agent-package__row-actions {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.agent-package__upload,
.agent-package__download {
  padding-inline: 0;
  height: auto;
  white-space: nowrap;
}

.agent-package__row-meta {
  font-size: 12px;
  color: var(--jp-color-text-tertiary);
}

.agent-package__row-legacy {
  margin-top: 2px;
  font-size: 12px;
  color: var(--jp-color-warning-text);
}

.agent-package__divider {
  margin: 12px 0 8px;
}

.agent-package__meta {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--jp-color-text-secondary);
}

.agent-package__meta-sep {
  color: var(--jp-color-text-quaternary);
}

.agent-package__protocol {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: 10px;
}

.agent-package__protocol-label {
  color: var(--jp-color-text-secondary);
}
</style>
