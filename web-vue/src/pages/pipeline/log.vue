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
  <CustomDrawer
    v-if="open"
    destroy-on-close
    placement="right"
    width="76vw"
    :open="open"
    @close="handleClose"
  >
    <template #title>
      <a-space>
        <span>{{ $t('i18n_pipeline_run_log') }}</span>
        <a-tag v-if="run">#{{ run.runNumber }}</a-tag>
      </a-space>
    </template>
    <template #extra>
      <a-space>
        <a-tag v-if="status !== null" :color="pipelineStatusColor[status]">
          {{ pipelineStatusMap[status] || $t('i18n_pipeline_status_unknown') }}
        </a-tag>
        <a-tooltip :title="statusMsg">
          <span v-if="statusMsg" class="log-status-msg">{{ statusMsg }}</span>
        </a-tooltip>
        <a-dropdown v-if="logId" :trigger="['click']">
          <a-button type="primary" size="small" data-testid="pipeline-log-download">
            <DownloadOutlined />
            {{ $t('i18n_pipeline_log_download') }}
            <DownOutlined class="download-caret" />
          </a-button>
          <template #overlay>
            <a-menu @click="onDownload">
              <a-menu-item key="run" data-testid="pipeline-log-download-run">
                {{ $t('i18n_pipeline_stage_log_download_all') }}
              </a-menu-item>
              <a-menu-item key="stage" :disabled="!canDownloadStage" data-testid="pipeline-log-download-stage">
                {{ $t('i18n_pipeline_stage_log_download_stage') }}
              </a-menu-item>
            </a-menu>
          </template>
        </a-dropdown>
      </a-space>
    </template>
    <div class="log-body">
      <div class="log-stages" data-testid="pipeline-stage-log-list">
        <div
          class="stage-item"
          :class="{ active: currentStageId === '' }"
          data-testid="pipeline-stage-log-all"
          @click="onSelectStage('')"
        >
          <span class="stage-dot" style="background: var(--jp-color-text-tertiary)"></span>
          <span class="stage-name">{{ $t('i18n_pipeline_stage_log_all') }}</span>
        </div>
        <template v-for="stage in stageList" :key="stage.stageId">
          <a-tooltip placement="right">
            <template #title>
              <div v-for="(tipText, index) in stageTipLines(stage)" :key="index">{{ tipText }}</div>
            </template>
            <div
              class="stage-item"
              :class="{
                active: currentStageId === stage.stageId,
                disabled: !indexAvailable,
                failed: stage.status === 'FAILED'
              }"
              :data-testid="'pipeline-stage-log-' + stage.stageId"
              @click="onSelectStage(stage.stageId)"
            >
              <span
                class="stage-dot"
                :class="{ pulse: stage.status === 'RUNNING' }"
                :style="{ background: stageColor(stage.status) }"
              ></span>
              <span class="stage-name">{{ stage.stageName || stage.stageId }}</span>
              <span class="stage-duration">{{ stageDuration(stage) }}</span>
            </div>
          </a-tooltip>
        </template>
        <div v-if="!indexAvailable" class="stage-hint" data-testid="pipeline-stage-log-no-index">
          {{ $t('i18n_pipeline_stage_log_no_index') }}
        </div>
      </div>
      <div class="log-main">
        <viewPre ref="logView" :height="'calc(92vh - 120px)'" :config="config" />
      </div>
    </div>
  </CustomDrawer>
</template>

<script>
import viewPre from '@/components/logView/view-pre'
import { message } from 'ant-design-vue'
import {
  getPipelineRunLog,
  getPipelineRunStages,
  downloadPipelineRunLog,
  downloadPipelineStageLog,
  pipelineStatusMap,
  pipelineStatusColor
} from '@/api/pipeline'

// 运行中每 2s 拉一次增量；左栏耗时每秒本地递增，不必等服务端刷新
const POLL_INTERVAL = 2000
const TICK_INTERVAL = 1000
// 运行中阶段列表的刷新节流（阶段切换状态要及时，但不必每次轮询都读索引）
const STAGE_LIST_THROTTLE = 5000

export default {
  name: 'PipelineLog',
  components: { viewPre },
  props: {
    open: { type: Boolean, default: false },
    run: { type: Object, default: () => null }
  },
  emits: ['close'],
  data() {
    return {
      pipelineStatusMap,
      pipelineStatusColor,
      config: { logScroll: true, wordBreak: false },
      timer: null,
      tickTimer: null,
      tick: Date.now(),
      // 旧后端兼容用的行号游标
      line: 1,
      // 字节游标（新接口的续读位置）
      byte: 0,
      byteMode: true,
      currentStageId: '',
      stageList: [],
      indexAvailable: false,
      stageLoadTime: 0,
      stageLoading: false,
      logId: '',
      status: null,
      statusMsg: '',
      polling: false,
      userSelected: false,
      autoJumped: false,
      finished: false,
      finishedRefreshed: false,
      // 切换阶段/关闭时会自增，用于丢弃在途响应（避免把上一段的日志贴到新段里）
      requestSeq: 0
    }
  },
  computed: {
    canDownloadStage() {
      return this.indexAvailable && !!this.currentStageId
    }
  },
  watch: {
    open(value) {
      if (value) {
        this.start()
      } else {
        this.stop()
      }
    }
  },
  mounted() {
    if (this.open) {
      this.start()
    }
  },
  beforeUnmount() {
    this.stop()
  },
  methods: {
    start() {
      this.line = 1
      this.byte = 0
      this.byteMode = true
      this.currentStageId = ''
      this.stageList = []
      this.indexAvailable = false
      this.stageLoadTime = 0
      this.logId = ''
      this.status = null
      this.statusMsg = ''
      this.userSelected = false
      this.autoJumped = false
      this.finished = false
      this.finishedRefreshed = false
      this.polling = true
      this.requestSeq++
      this.startTicker()
      // 先取阶段列表：知道有没有索引，才决定首屏用字节区间还是旧行号模式
      this.loadStages().then(() => {
        if (!this.polling || !this.open) return
        this.$nextTick(() => this.requestLog())
      })
    },
    stop() {
      this.polling = false
      this.requestSeq++
      if (this.timer) {
        clearTimeout(this.timer)
        this.timer = null
      }
      this.stopTicker()
    },
    handleClose() {
      this.stop()
      this.$emit('close')
    },
    startTicker() {
      this.stopTicker()
      this.tick = Date.now()
      this.tickTimer = setInterval(() => {
        this.tick = Date.now()
      }, TICK_INTERVAL)
    },
    stopTicker() {
      if (this.tickTimer) {
        clearInterval(this.tickTimer)
        this.tickTimer = null
      }
    },
    nextPull(delay) {
      if (this.timer) {
        clearTimeout(this.timer)
        this.timer = null
      }
      if (!this.polling) return
      const wait = delay === undefined ? POLL_INTERVAL : delay
      this.timer = setTimeout(() => {
        this.timer = null
        this.requestLog()
      }, wait)
    },
    /**
     * 阶段列表
     * <p>
     * 旧服务端没有这个接口：失败时用运行记录里的 stagesResult 兜底展示并置灰，
     * 行为回到改造前的「全部日志」，不叠加全局错误通知。
     * </p>
     */
    loadStages() {
      if (!this.run || !this.run.id) return Promise.resolve()
      this.stageLoading = true
      return getPipelineRunStages({ runId: this.run.id })
        .then((res) => {
          if (res.code === 200 && res.data) {
            this.indexAvailable = res.data.indexAvailable === true
            this.stageList = (res.data.stages || []).map((item) => Object.assign({}, item))
          } else {
            this.applyRunStageFallback()
          }
        })
        .catch(() => {
          this.applyRunStageFallback()
        })
        .finally(() => {
          this.stageLoading = false
          this.stageLoadTime = Date.now()
          // 运行结束后刷新到的失败阶段：用户没手动选过就自动定位过去
          if (this.finished) {
            this.autoLocateFailed()
          }
        })
    },
    applyRunStageFallback() {
      this.indexAvailable = false
      this.stageList = this.parseRunStages()
    },
    parseRunStages() {
      const run = this.run || {}
      let list = []
      try {
        list = JSON.parse(run.stagesResult || '[]') || []
      } catch (e) {
        list = []
      }
      return list
        .filter((item) => item && item.stageId)
        .map((item) => ({
          stageId: item.stageId,
          stageName: item.stageName || item.stageId,
          stageType: item.stageType || '',
          system: false,
          status: item.status,
          message: item.message || '',
          startTime: item.startTime,
          endTime: item.endTime,
          duration: item.duration
        }))
    },
    autoLocateFailed() {
      if (this.autoJumped || this.userSelected) return
      if (!this.indexAvailable) return
      // 只在整次运行确实失败时定位（失败即停为 false 时，阶段失败但运行仍可能成功）
      if ([3, 6, 8, 10].indexOf(this.status) === -1) return
      const failed = this.stageList.find((item) => item.status === 'FAILED' && item.stageId)
      if (!failed) return
      this.autoJumped = true
      this.applyStage(failed.stageId)
      this.requestSeq++
      this.$nextTick(() => {
        this.clearView()
        this.finished = false
        this.requestLog()
      })
    },
    onSelectStage(stageId) {
      // 没有分阶段索引：阶段项不可选，只保留「全部日志」
      if (stageId && !this.indexAvailable) return
      this.userSelected = true
      if (this.currentStageId === stageId) return
      this.applyStage(stageId)
      this.requestSeq++
      this.clearView()
      if (!this.polling && this.run && this.run.id) {
        // 运行已结束：按新游标一次性读完该段（不恢复轮询）
        this.finished = true
        this.requestLog()
        return
      }
      this.nextPull(0)
    },
    applyStage(stageId) {
      this.currentStageId = stageId
      this.byte = 0
      this.line = 1
      if (!this.indexAvailable) return
      const segment = this.stageList.find((item) => item.stageId === stageId)
      if (segment && typeof segment.byteStart === 'number' && segment.byteStart >= 0) {
        this.byte = segment.byteStart
      }
    },
    clearView() {
      this.$refs.logView && this.$refs.logView.clearLogCache()
    },
    appendLines(lines) {
      if (!lines || !lines.length) return
      this.$refs.logView && this.$refs.logView.appendLine(lines)
    },
    requestLog() {
      if (!this.run || !this.run.id) return
      const seq = this.requestSeq
      const cursorBefore = this.byteMode ? this.byte : this.line
      const params = { runId: this.run.id }
      if (this.byteMode) {
        if (this.currentStageId && this.indexAvailable) {
          params.stageId = this.currentStageId
        }
        params.byte = this.byte
      } else {
        params.line = this.line
      }
      getPipelineRunLog(params)
        .then((res) => {
          if (seq !== this.requestSeq) return
          if (res.code === 200) {
            const data = res.data || {}
            this.appendLines(data.dataLines)
            this.applyCursor(data)
            this.status = data.status
            this.statusMsg = data.statusMsg || ''
            this.logId = this.run.id
            if (data.hasMore === true) {
              // 日志超过一页：立即续读，保证一次切换就能看到完整日志；
              // 游标没前进（异常响应）时不再立即续读，避免死循环刷请求
              const cursorAfter = this.byteMode ? this.byte : this.line
              if (cursorAfter <= cursorBefore) {
                this.nextPull()
                return
              }
              this.requestLog()
              return
            }
            if (data.run !== true) {
              this.finish()
              return
            }
            this.refreshStagesIfDue()
          } else if (res.code === 201) {
            // 已开始但还没有日志内容：继续轮询
          } else {
            this.finish()
            if (res.msg) {
              message.warning(res.msg)
              this.appendLines([res.msg])
            }
            return
          }
          this.nextPull()
        })
        .catch((e) => {
          if (seq !== this.requestSeq) return
          this.stop()
          console.warn('[pipeline-log] 日志拉取失败', e)
        })
    },
    /**
     * 推进读取游标
     * <p>
     * 新接口回传 nextByte，按字节续读；旧后端没有该字段时回落行号模式（与改造前行为一致）。
     * </p>
     */
    applyCursor(data) {
      if (data.nextByte !== undefined && data.nextByte !== null) {
        this.byte = data.nextByte
        return
      }
      this.byteMode = false
      this.indexAvailable = false
      this.currentStageId = ''
      if (data.line !== undefined) {
        this.line = data.line || this.line
      }
    },
    refreshStagesIfDue() {
      if (this.stageLoading) return
      if (Date.now() - this.stageLoadTime < STAGE_LIST_THROTTLE) return
      this.loadStages()
    },
    finish() {
      if (this.finished) {
        this.polling = false
        this.stopTicker()
        this.scrollBottom()
        return
      }
      this.finished = true
      this.polling = false
      this.stopTicker()
      // 运行结束只刷新一次阶段列表：拿到最终状态（失败原因/耗时）后再决定是否跳到失败段
      if (this.finishedRefreshed) {
        this.scrollBottom()
        return
      }
      this.finishedRefreshed = true
      this.loadStages()
    },
    scrollBottom() {
      if (!this.autoJumped) return
      this.$nextTick(() => {
        this.$refs.logView && this.$refs.logView.scrollToBottom()
      })
    },
    onDownload({ key }) {
      if (!this.run) return
      if (key === 'stage') {
        if (!this.canDownloadStage) return
        window.open(downloadPipelineStageLog(this.run.id, this.currentStageId), '_blank')
        return
      }
      window.open(downloadPipelineRunLog(this.run.id), '_blank')
    },
    stageColor(status) {
      if (status === 'SUCCESS') return 'var(--jp-color-success-text)'
      if (status === 'FAILED') return 'var(--jp-color-error-text)'
      if (status === 'CANCELLED') return 'var(--jp-color-primary)'
      if (status === 'RUNNING') return 'var(--jp-color-primary)'
      if (status === 'INTERRUPTED') return 'var(--jp-color-warning-text)'
      return 'var(--jp-color-text-quaternary)'
    },
    stageStatusText(status) {
      const map = {
        SUCCESS: 'i18n_pipeline_stage_log_status_success',
        FAILED: 'i18n_pipeline_stage_log_status_failed',
        CANCELLED: 'i18n_pipeline_stage_log_status_cancelled',
        SKIPPED: 'i18n_pipeline_stage_log_status_skipped',
        RUNNING: 'i18n_pipeline_stage_log_status_running',
        INTERRUPTED: 'i18n_pipeline_stage_log_status_interrupted'
      }
      const key = map[status]
      return key ? this.$t(key) : status || ''
    },
    stageDuration(stage) {
      if (!stage) return ''
      if (stage.status === 'RUNNING' && stage.startTime) {
        return this.formatDuration(this.tick - stage.startTime)
      }
      if (stage.startTime && stage.endTime) {
        return this.formatDuration(stage.endTime - stage.startTime)
      }
      if (typeof stage.duration === 'number' && stage.duration > 0) {
        return this.formatDuration(stage.duration)
      }
      return ''
    },
    formatDuration(ms) {
      const total = Math.max(0, Number(ms) || 0)
      const seconds = Math.floor(total / 1000)
      if (seconds < 60) return seconds + 's'
      const minutes = Math.floor(seconds / 60)
      if (minutes < 60) return minutes + 'm ' + (seconds % 60) + 's'
      return Math.floor(minutes / 60) + 'h ' + (minutes % 60) + 'm'
    },
    stageTipLines(stage) {
      const lines = []
      const statusText = this.stageStatusText(stage.status)
      const duration = this.stageDuration(stage)
      if (statusText) lines.push(statusText)
      if (duration) lines.push(this.$t('i18n_pipeline_stage_log_duration') + '：' + duration)
      if (stage.message) lines.push(stage.message)
      if (!this.indexAvailable) lines.push(this.$t('i18n_pipeline_stage_log_no_index'))
      return lines
    }
  }
}
</script>

<style scoped>
.log-status-msg {
  max-width: 320px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--jp-color-text-tertiary);
  font-size: 12px;
}
.download-caret {
  font-size: 10px;
}
.log-body {
  display: flex;
  gap: 8px;
  align-items: stretch;
}
.log-stages {
  flex: 0 0 200px;
  width: 200px;
  max-height: calc(92vh - 120px);
  overflow-y: auto;
  padding-right: 8px;
  border-right: 1px solid var(--jp-color-border);
}
.log-main {
  flex: 1;
  min-width: 0;
}
.stage-item {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 5px 8px;
  border-radius: 4px;
  font-size: 13px;
  cursor: pointer;
  transition: background 0.2s;
}
.stage-item:hover {
  background: var(--jp-color-fill-tertiary);
}
.stage-item.active {
  background: var(--jp-color-primary-bg);
  color: var(--jp-color-primary);
  font-weight: 600;
}
.stage-item.disabled {
  cursor: not-allowed;
  opacity: 0.6;
}
.stage-item.failed .stage-name {
  color: var(--jp-color-error-text);
}
.stage-dot {
  flex: none;
  width: 8px;
  height: 8px;
  border-radius: 50%;
}
.stage-dot.pulse {
  animation: stage-dot-pulse 1.2s ease-in-out infinite;
}
.stage-name {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.stage-duration {
  flex: none;
  font-size: 12px;
  color: var(--jp-color-text-tertiary);
  font-variant-numeric: tabular-nums;
}
.stage-hint {
  margin-top: 8px;
  padding: 0 8px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--jp-color-text-tertiary);
}
@keyframes stage-dot-pulse {
  0%,
  100% {
    opacity: 1;
  }
  50% {
    opacity: 0.35;
  }
}
</style>