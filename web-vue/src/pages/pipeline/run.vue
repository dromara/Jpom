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
  <div>
    <CustomTable
      is-show-tools
      table-name="pipelineRunList"
      :active-page="open"
      :auto-refresh-time="5"
      :columns="columns"
      :data-source="list"
      :loading="loading"
      :pagination="pagination"
      :scroll="{ x: 'max-content' }"
      row-key="id"
      size="middle"
      bordered
      :empty-description="$t('i18n_pipeline_run_empty')"
      @change="handleTableChange"
      @refresh="loadData"
    >
      <template #title>
        <FilterBar :loading="loading" @search="loadData" @reset="resetFilter">
          <span class="run-title">{{ pipelineName }}</span>
          <template #actions>
            <a-button data-testid="pipeline-retention-preview" @click="handleRetentionPreview">
              {{ $t('i18n_pipeline_retention_preview') }}
            </a-button>
          </template>
        </FilterBar>
      </template>
      <template #tableBodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'runNumber'">
          <a-tag color="blue">#{{ record.runNumber }}</a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'status'">
          <a-tooltip :title="record.statusMsg || pipelineStatusMap[record.status]">
            <a-tag :color="pipelineStatusColor[record.status]">
              {{ pipelineStatusMap[record.status] || $t('i18n_pipeline_status_unknown') }}
            </a-tag>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'triggerType'">
          {{ triggerTypeText(record.triggerType) }}
        </template>
        <template v-else-if="column.dataIndex === 'startTime'">
          {{ parseTime(record.startTime) }}
        </template>
        <template v-else-if="column.dataIndex === 'duration'">
          {{ duration(record) }}
        </template>
        <template v-else-if="column.dataIndex === 'stages'">
          <a-tooltip placement="top">
            <template #title>
              <div v-for="(line, index) in stageTipLines(record)" :key="index">{{ line }}</div>
            </template>
            <a-space :size="4" class="stage-inline">
              <a-tag v-for="stage in parseStages(record)" :key="stage.stageId" :color="stageColor(stage.status)">
                {{ stage.stageName }}
                <span v-if="inlineStageDuration(record) && stageDuration(stage)" class="stage-chip-time">
                  {{ stageDuration(stage) }}
                </span>
              </a-tag>
            </a-space>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'operation'">
          <a-space>
            <a-button size="small" type="primary" data-testid="pipeline-run-log" @click="handleLog(record)">
              {{ $t('i18n_pipeline_run_log') }}
            </a-button>
            <a-button
              v-if="record.hasArtifact"
              size="small"
              data-testid="pipeline-run-artifact"
              @click="handleDownloadArtifact(record)"
            >
              {{ $t('i18n_pipeline_run_artifact') }}
            </a-button>
            <a-button
              v-if="isFinished(record)"
              size="small"
              data-testid="pipeline-run-versions"
              @click="handleVersions(record)"
            >
              {{ $t('i18n_pipeline_versions_title') }}
            </a-button>
            <a-button
              v-if="record.hasArtifact && isFinished(record)"
              size="small"
              data-testid="pipeline-run-re-release"
              @click="handleReRelease(record)"
            >
              {{ $t('i18n_pipeline_run_re_release') }}
            </a-button>
            <a-popconfirm
              v-if="isFinished(record)"
              :title="$t('i18n_pipeline_run_delete_confirm')"
              :ok-text="$t('i18n_2f4aaddde3')"
              @confirm="handleDelete(record)"
            >
              <a-button size="small" danger data-testid="pipeline-run-delete">
                {{ $t('i18n_2f4aaddde3') }}
              </a-button>
            </a-popconfirm>
            <a-button
              size="small"
              data-testid="pipeline-run-events"
              :disabled="!hasEvents(record)"
              @click="handleEvents(record)"
            >
              {{ $t('i18n_pipeline_events') }}
            </a-button>
            <a-button
              size="small"
              type="primary"
              danger
              data-testid="pipeline-run-stop"
              :disabled="!isRunning(record)"
              @click="handleCancel(record)"
            >
              {{ $t('i18n_095e938e2a') }}
            </a-button>
          </a-space>
        </template>
      </template>
    </CustomTable>

    <PipelineLog :open="logVisible" :run="logRun" @close="logVisible = false" />

    <!-- 保留策略预览：删除前先告知将清理多少（D2），与真实裁剪共用同一份计划逻辑 -->
    <a-modal v-model:open="retentionVisible" :title="$t('i18n_pipeline_retention_preview')" :footer="null">
      <a-spin :spinning="retentionLoading">
        <a-descriptions v-if="retentionData" :column="1" size="small" bordered>
          <a-descriptions-item :label="$t('i18n_pipeline_retention_enabled')">
            {{ retentionData.enabled ? $t('i18n_pipeline_retention_on') : $t('i18n_pipeline_retention_off') }}
          </a-descriptions-item>
          <a-descriptions-item :label="$t('i18n_pipeline_option_keep_day')">{{
            retentionData.keepDay
          }}</a-descriptions-item>
          <a-descriptions-item :label="$t('i18n_pipeline_option_keep_count')">{{
            retentionData.keepCount
          }}</a-descriptions-item>
          <a-descriptions-item :label="$t('i18n_pipeline_option_max_history')">{{
            retentionData.maxHistoryCount
          }}</a-descriptions-item>
          <a-descriptions-item :label="$t('i18n_pipeline_retention_delete_runs')">{{
            retentionData.deleteRunCount
          }}</a-descriptions-item>
          <a-descriptions-item :label="$t('i18n_pipeline_retention_trim_artifacts')">{{
            retentionData.trimArtifactCount
          }}</a-descriptions-item>
        </a-descriptions>
      </a-spin>
    </a-modal>

    <!-- 版本快照：复用在线构建的版本接口；没有版本落点的发布方式直接给出原因 -->
    <CustomDrawer
      v-if="versionsVisible"
      destroy-on-close
      placement="right"
      width="680px"
      :open="versionsVisible"
      @close="versionsVisible = false"
    >
      <template #title>
        <a-space>
          <span>{{ $t('i18n_pipeline_versions_title') }}</span>
          <a-tag v-if="versionsRun">#{{ versionsRun.runNumber }}</a-tag>
        </a-space>
      </template>
      <a-spin :spinning="versionsLoading">
        <a-alert
          v-if="versionsData && versionsData.supported === false"
          type="info"
          show-icon
          :message="versionsData.message"
        />
        <template v-else>
          <a-empty
            v-if="!versionList.length"
            :image="Empty.PRESENTED_IMAGE_SIMPLE"
            :description="$t('i18n_pipeline_versions_empty')"
          />
          <a-list v-else size="small" bordered :data-source="versionList">
            <template #renderItem="{ item }">
              <a-list-item>
                <a-space wrap>
                  <a-tag color="blue">{{ item.buildNo || item.buildNumberId }}</a-tag>
                  <span>{{ $t('i18n_pipeline_version_project') }}：{{ item.projectId || '-' }}</span>
                  <span>{{ $t('i18n_pipeline_version_node') }}：{{ item.nodeName || item.nodeId || '-' }}</span>
                  <a-tag :color="item.exist ? 'green' : 'orange'">
                    {{ item.exist ? $t('i18n_pipeline_version_exists') : $t('i18n_pipeline_version_missing') }}
                  </a-tag>
                </a-space>
                <template #actions>
                  <a-popconfirm
                    :title="$t('i18n_pipeline_version_rollback_confirm')"
                    :disabled="!item.versionId && !item.projectId"
                    @confirm="handleRollback(item)"
                  >
                    <a-button size="small" :disabled="!item.versionId && !item.projectId">
                      {{ $t('i18n_pipeline_version_rollback') }}
                    </a-button>
                  </a-popconfirm>
                </template>
              </a-list-item>
            </template>
          </a-list>
        </template>
      </a-spin>
    </CustomDrawer>

    <!-- 事件时间线：展示 hooks 触发结果（脚本退出码 / webhook 成败与原因） -->
    <CustomDrawer
      v-if="eventsVisible"
      destroy-on-close
      placement="right"
      width="680px"
      :open="eventsVisible"
      @close="eventsVisible = false"
    >
      <template #title>
        <a-space>
          <span>{{ $t('i18n_pipeline_events_timeline') }}</span>
          <a-tag v-if="eventsRun">#{{ eventsRun.runNumber }}</a-tag>
        </a-space>
      </template>
      <a-empty
        v-if="!eventsList.length"
        :image="Empty.PRESENTED_IMAGE_SIMPLE"
        :description="$t('i18n_pipeline_events_empty')"
      />
      <a-timeline v-else class="event-timeline">
        <a-timeline-item v-for="(item, index) in eventsList" :key="index" :color="eventColor(item.event)">
          <div class="event-head">
            <b>{{ eventLabel(item.event) }}</b>
            <span class="event-time">{{ parseTime(item.time) }}</span>
            <a-tag v-if="item.status !== null && item.status !== undefined" :color="pipelineStatusColor[item.status]">
              {{ pipelineStatusMap[item.status] || $t('i18n_pipeline_status_unknown') }}
            </a-tag>
            <a-tag v-if="item.stageId">{{ item.stageId }}</a-tag>
          </div>
          <div v-if="item.scripts && item.scripts.length" class="event-block">
            <span class="event-label">{{ $t('i18n_pipeline_event_scripts') }}</span>
            <div v-for="(script, si) in item.scripts" :key="si" class="event-row">
              <a-tag :color="script.exitCode === 0 ? 'green' : 'red'">{{ script.name || script.scriptId }}</a-tag>
              <span>{{ $t('i18n_pipeline_event_script_exit') }} {{ script.exitCode }}</span>
              <span v-if="script.duration !== null && script.duration !== undefined" class="event-muted">
                {{ $t('i18n_pipeline_event_script_duration', { duration: script.duration }) }}
              </span>
            </div>
          </div>
          <div v-if="item.webhooks && item.webhooks.length" class="event-block">
            <span class="event-label">{{ $t('i18n_pipeline_event_webhooks') }}</span>
            <div v-for="(hook, wi) in item.webhooks" :key="wi" class="event-row">
              <a-tag :color="hook.success ? 'green' : 'red'">
                {{ hook.success ? $t('i18n_pipeline_event_webhook_ok') : $t('i18n_pipeline_event_webhook_fail') }}
              </a-tag>
              <span class="event-url">{{ hook.url }}</span>
              <span v-if="hook.message" class="event-muted">{{ hook.message }}</span>
            </div>
          </div>
        </a-timeline-item>
      </a-timeline>
    </CustomDrawer>
  </div>
</template>

<script>
import { message, Empty } from 'ant-design-vue'
import {
  getPipelineRuns,
  cancelPipeline,
  deletePipelineRun,
  downloadPipelineArtifact,
  reReleasePipelineRun,
  getPipelineRunVersions,
  rollbackPipelineRunVersion,
  pipelineRetentionPreview,
  pipelineStatusMap,
  pipelineStatusColor,
  pipelineHookEventCodes,
  pipelineHookEventLabelKey
} from '@/api/pipeline'
import { parseTime, COMPUTED_PAGINATION, PAGE_DEFAULT_LIST_QUERY, CHANGE_PAGE } from '@/utils/const'
import PipelineLog from './log.vue'

export default {
  name: 'PipelineRun',
  components: { PipelineLog },
  props: {
    open: { type: Boolean, default: false },
    pipelineId: { type: String, default: '' },
    pipelineName: { type: String, default: '' }
  },
  emits: ['close'],
  data() {
    return {
      Empty,
      pipelineStatusMap,
      pipelineStatusColor,
      loading: false,
      list: [],
      listQuery: Object.assign({ pipelineId: this.pipelineId }, PAGE_DEFAULT_LIST_QUERY),
      logVisible: false,
      logRun: null,
      versionsVisible: false,
      versionsLoading: false,
      versionsRun: null,
      versionsData: null,
      retentionVisible: false,
      retentionLoading: false,
      retentionData: null,
      eventsVisible: false,
      eventsRun: null,
      columns: [
        { title: this.$t('i18n_pipeline_run_number'), dataIndex: 'runNumber', key: 'runNumber', width: 100 },
        { title: this.$t('i18n_3fea7ca76c'), dataIndex: 'status', key: 'status', width: 200 },
        { title: this.$t('i18n_pipeline_trigger_type'), dataIndex: 'triggerType', key: 'triggerType', width: 110 },
        { title: this.$t('i18n_592c595891'), dataIndex: 'startTime', key: 'startTime', width: 170 },
        { title: this.$t('i18n_pipeline_duration'), dataIndex: 'duration', key: 'duration', width: 110 },
        { title: this.$t('i18n_pipeline_stage_result'), dataIndex: 'stages', key: 'stages' },
        {
          title: this.$t('i18n_2b6bc0f293'),
          dataIndex: 'operation',
          key: 'operation',
          width: '1%',
          align: 'center',
          fixed: 'right'
        }
      ]
    }
  },
  computed: {
    versionList() {
      const data = this.versionsData
      if (!data || !Array.isArray(data.list)) return []
      return data.list
    },
    pagination() {
      return COMPUTED_PAGINATION(this.listQuery)
    },
    eventsList() {
      return this.parseEvents(this.eventsRun)
    }
  },
  watch: {
    open(value) {
      if (value) {
        this.listQuery.pipelineId = this.pipelineId
        this.listQuery.page = 1
        this.loadData()
      }
    },
    pipelineId() {
      if (this.open) {
        this.listQuery.pipelineId = this.pipelineId
        this.listQuery.page = 1
        this.loadData()
      }
    }
  },
  mounted() {
    // 抽屉是 v-if 直开（open 初始即为 true），watch 不会触发：挂载时主动拉一次
    if (this.open) {
      this.listQuery.pipelineId = this.pipelineId
      this.loadData()
    }
  },
  methods: {
    /** 重置筛选条件：回到默认分页参数并重新查询（FilterBar 的重置按钮） */
    resetFilter() {
      this.listQuery = Object.assign({}, PAGE_DEFAULT_LIST_QUERY)
      this.loadData()
    },
    parseTime,
    handleTableChange(pagination) {
      this.listQuery = CHANGE_PAGE(this.listQuery, { pagination })
      this.loadData()
    },
    loadData() {
      if (!this.pipelineId) {
        return
      }
      this.loading = true
      getPipelineRuns(this.listQuery)
        .then((res) => {
          if (res.code === 200) {
            this.list = (res.data && res.data.result) || []
            this.listQuery.total = res.data.total || 0
          } else {
            message.warning(res.msg)
          }
        })
        .finally(() => {
          this.loading = false
        })
    },
    parseStages(record) {
      try {
        return JSON.parse(record.stagesResult || '[]')
      } catch {
        return []
      }
    },
    /**
     * 阶段 chip 的 tooltip 逐行内容：名称 + 状态 + 耗时 + 失败原因
     * <p>
     * 耗时用 stagesResult 里的 startTime/endTime 现算：运行记录里没有单独的阶段耗时字段，
     * 旧运行（无分阶段索引）也能看到「哪个阶段慢」。
     * </p>
     */
    stageTipLines(record) {
      return this.parseStages(record).map((stage) => {
        const parts = [stage.stageName]
        if (stage.status) parts.push(stage.status)
        const duration = this.stageDuration(stage)
        if (duration) parts.push(duration)
        if (stage.message) parts.push(stage.message)
        return parts.join(' · ')
      })
    },
    /** 阶段耗时：优先用起止时间，其次用后端已算好的 duration */
    stageDuration(stage) {
      if (!stage) return ''
      if (stage.startTime && stage.endTime) {
        return this.formatDuration(stage.endTime - stage.startTime)
      }
      if (typeof stage.duration === 'number' && stage.duration > 0) {
        return this.formatDuration(stage.duration)
      }
      return ''
    },
    /** 阶段数 ≤3 时 chip 里直接带耗时（多阶段时留给 tooltip，避免一行过长） */
    inlineStageDuration(record) {
      const list = this.parseStages(record)
      return list.length > 0 && list.length <= 3
    },
    stageColor(status) {
      if (status === 'SUCCESS') return 'green'
      if (status === 'FAILED') return 'red'
      if (status === 'CANCELLED') return 'blue'
      if (status === 'SKIPPED') return 'default'
      return ''
    },
    triggerTypeText(type) {
      const map = {
        0: this.$t('i18n_pipeline_trigger_manual'),
        1: this.$t('i18n_pipeline_trigger_cron'),
        2: this.$t('i18n_pipeline_trigger_system'),
        3: this.$t('i18n_pipeline_trigger_rerun')
      }
      return map[type] || '-'
    },
    duration(record) {
      if (!record.startTime || !record.endTime) {
        return '-'
      }
      return this.formatDuration(record.endTime - record.startTime)
    },
    formatDuration(ms) {
      const total = Math.max(0, ms)
      const seconds = Math.floor(total / 1000)
      if (seconds < 60) return seconds + 's'
      const minutes = Math.floor(seconds / 60)
      if (minutes < 60) return minutes + 'm ' + (seconds % 60) + 's'
      return Math.floor(minutes / 60) + 'h ' + (minutes % 60) + 'm'
    },
    isRunning(record) {
      return [1, 4, 9, 11].indexOf(record.status) > -1
    },
    handleLog(record) {
      this.logRun = record
      this.logVisible = true
    },
    parseEvents(record) {
      if (!record || !record.eventsJson) return []
      try {
        return JSON.parse(record.eventsJson) || []
      } catch {
        return []
      }
    },
    hasEvents(record) {
      return this.parseEvents(record).length > 0
    },
    handleEvents(record) {
      this.eventsRun = record
      this.eventsVisible = true
    },
    eventLabel(code) {
      // 未知码值（后端后续新增）直接展示原始码，避免出现 i18n key 字符串
      return pipelineHookEventCodes.indexOf(code) > -1 ? this.$t(pipelineHookEventLabelKey(code)) : code
    },
    eventColor(code) {
      if (code === 'run_failed' || code === 'stage_failed') return 'red'
      if (code === 'run_success' || code === 'stage_success') return 'green'
      if (code === 'run_cancelled' || code === 'stage_cancelled') return 'blue'
      if (code === 'run_finished' || code === 'run_start') return 'gray'
      return ''
    },
    handleDownloadArtifact(record) {
      // 只算出地址不会触发下载：必须交给浏览器打开（与在线构建产物下载同一交互），
      // 服务端用 Content-Disposition: attachment 返回 zip，支持 Range 续传
      window.open(downloadPipelineArtifact(record.id), '_blank')
    },

    handleCancel() {
      // 取消的是当前流水线运行（id 取自页面 pipelineId），不需要行数据
      cancelPipeline({ id: this.pipelineId }).then((res) => {
        message.info(res.data === 'REQUESTED' ? this.$t('i18n_pipeline_cancel_requested') : res.data)
        this.loadData()
      })
    },

    handleReRelease(record) {
      reReleasePipelineRun({ runId: record.id, remark: 're-release' }).then((res) => {
        if (res.code === 200) {
          message.success(res.msg || this.$t('i18n_pipeline_release_started'))
          this.loadData()
        } else {
          message.error(res.msg)
        }
      })
    },

    handleRetentionPreview() {
      this.retentionVisible = true
      this.retentionLoading = true
      this.retentionData = null
      pipelineRetentionPreview({ pipelineId: this.pipelineId })
        .then((res) => {
          if (res.code === 200) {
            this.retentionData = res.data || {}
          } else {
            message.error(res.msg)
          }
        })
        .finally(() => {
          this.retentionLoading = false
        })
    },

    handleVersions(record) {
      this.versionsRun = record
      this.versionsVisible = true
      this.versionsLoading = true
      this.versionsData = null
      getPipelineRunVersions({ runId: record.id })
        .then((res) => {
          if (res.code === 200) {
            this.versionsData = res.data || {}
          } else {
            message.error(res.msg)
          }
        })
        .finally(() => {
          this.versionsLoading = false
        })
    },

    handleRollback(item) {
      const run = this.versionsRun
      if (!run) return
      rollbackPipelineRunVersion({
        runId: run.id,
        versionId: item.versionId,
        projectId: item.projectId
      }).then((res) => {
        if (res.code === 200) {
          message.success(res.msg || this.$t('i18n_pipeline_version_rollback_started'))
          this.handleVersions(run)
        } else {
          message.error(res.msg)
        }
      })
    },

    handleDelete(record) {
      deletePipelineRun({ runId: record.id }).then((res) => {
        if (res.code === 200) {
          message.success(res.msg || this.$t('i18n_2f4aaddde3'))
          this.loadData()
        } else {
          message.error(res.msg)
        }
      })
    },

    isFinished(record) {
      return !this.isRunning(record)
    }
  }
}
</script>

<style scoped>
.run-title {
  font-weight: 600;
}
.stage-inline {
  white-space: nowrap;
}
.stage-chip-time {
  margin-left: 4px;
  opacity: 0.75;
  font-variant-numeric: tabular-nums;
}
.event-timeline {
  padding-top: 4px;
}
.event-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.event-time {
  color: var(--jp-color-text-tertiary);
  font-size: 12px;
}
.event-block {
  margin-top: 6px;
  font-size: 12px;
}
.event-label {
  color: var(--jp-color-text-tertiary);
  margin-right: 4px;
}
.event-row {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  margin-top: 4px;
}
.event-url {
  word-break: break-all;
}
.event-muted {
  color: var(--jp-color-text-tertiary);
}
</style>
