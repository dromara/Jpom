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
      table-name="pipelineList"
      :active-page="true"
      default-auto-refresh
      :auto-refresh-time="5"
      :columns="columns"
      :data-source="list"
      :loading="loading"
      :pagination="pagination"
      :scroll="{ x: 'max-content' }"
      row-key="id"
      size="middle"
      bordered
      :empty-description="$t('i18n_pipeline_list_empty')"
      @change="handleTableChange"
      @refresh="loadData"
    >
      <template #title>
        <FilterBar :loading="loading" @search="handleSearch" @reset="resetFilter">
          <a-input
            v-model:value="listQuery['%name%']"
            allow-clear
            class="search-input-item"
            :placeholder="$t('i18n_pipeline_name')"
            @press-enter="handleSearch"
          />
          <!-- 分组：与在线构建 / 项目 / 仓库列表一致，虚拟逻辑分组的候选下拉（精确匹配），不再用模糊输入 -->
          <a-select
            v-model:value="listQuery.groupName"
            data-testid="pipeline-list-group-filter"
            show-search
            allow-clear
            class="search-input-item"
            :placeholder="$t('i18n_829abe5a8d')"
            :filter-option="
              (input, option) => {
                const children = option.children && option.children()
                return (
                  children &&
                  children[0].children &&
                  children[0].children.toLowerCase().indexOf(input.toLowerCase()) >= 0
                )
              }
            "
          >
            <a-select-option v-for="item in groupList" :key="item">{{ item }}</a-select-option>
          </a-select>
          <a-select
            v-model:value="listQuery.status"
            allow-clear
            class="search-input-item"
            :placeholder="$t('i18n_3fea7ca76c')"
            :options="statusOptions"
          />
          <template #actions>
            <a-button type="primary" data-testid="pipeline-add" @click="handleAdd">{{
              $t('i18n_pipeline_add')
            }}</a-button>
          </template>
        </FilterBar>
      </template>
      <template #tableBodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'optionsSummary'">
          <a-space v-if="optionsOf(record).cron || optionsOf(record).cacheBuild" :size="4" wrap>
            <a-tag v-if="optionsOf(record).cron" color="blue">{{ $t('i18n_pipeline_badge_cron') }}</a-tag>
            <a-tag v-if="optionsOf(record).cacheBuild" color="purple">{{ $t('i18n_pipeline_badge_cache') }}</a-tag>
          </a-space>
          <span v-else class="text-muted">-</span>
        </template>
        <template v-if="column.dataIndex === 'name'">
          <a-space :size="4">
            <a-button
              type="link"
              size="small"
              style="padding: 0"
              data-testid="pipeline-row-edit"
              @click="handleEdit(record)"
            >
              {{ record.name }}
            </a-button>
            <a-tooltip v-if="refIssueOf(record).length" :title="refIssueText(record)">
              <a-tag color="red" :bordered="false" data-testid="pipeline-ref-invalid">
                {{ $t('i18n_pipeline_ref_invalid') }}
              </a-tag>
            </a-tooltip>
          </a-space>
        </template>
        <template v-else-if="column.dataIndex === 'status'">
          <a-tooltip :title="record.statusMsg || pipelineStatusMap[record.status]">
            <a-tag :color="pipelineStatusColor[record.status]">
              {{ pipelineStatusMap[record.status] || $t('i18n_pipeline_status_never') }}
            </a-tag>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'stageCount'">
          {{ stageCount(record) }}
        </template>
        <template v-else-if="column.dataIndex === 'sourceCount'">
          {{ sourceCount(record) }}
        </template>
        <template v-else-if="column.dataIndex === 'runNumber'">
          <a-tag>{{ record.runNumber || 0 }}</a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'modifyTimeMillis'">
          {{ parseTime(record.modifyTimeMillis) }}
        </template>
        <template v-else-if="column.dataIndex === 'operation'">
          <a-space>
            <a-button
              v-if="isRunning(record)"
              size="small"
              type="primary"
              danger
              data-testid="pipeline-list-stop"
              @click="handleCancel(record)"
            >
              {{ $t('i18n_095e938e2a') }}
            </a-button>
            <a-button v-else size="small" type="primary" data-testid="pipeline-list-run" @click="handleRun(record)">
              {{ $t('i18n_pipeline_run') }}
            </a-button>
            <a-button size="small" type="primary" data-testid="pipeline-list-runs" @click="handleRuns(record)">
              {{ $t('i18n_pipeline_run_record') }}
            </a-button>
            <a-tooltip :title="$canExecute() === false ? $t('i18n_bbed944a9f') : ''">
              <a-button
                size="small"
                type="primary"
                data-testid="pipeline-list-trigger"
                :disabled="$canExecute() === false"
                @click="handleTrigger(record)"
              >
                {{ $t('i18n_4696724ed3') }}
              </a-button>
            </a-tooltip>
            <a-dropdown>
              <a class="ant-dropdown-link" @click.prevent>
                {{ $t('i18n_pipeline_more') }}
                <DownOutlined />
              </a>
              <template #overlay>
                <a-menu>
                  <a-menu-item>
                    <a-button size="small" type="primary" data-testid="pipeline-list-edit" @click="handleEdit(record)">
                      {{ $t('i18n_95b351c862') }}
                    </a-button>
                  </a-menu-item>
                  <a-menu-item>
                    <a-button
                      size="small"
                      type="primary"
                      danger
                      data-testid="pipeline-delete"
                      @click="openDelete(record)"
                    >
                      {{ $t('i18n_2f4aaddde3') }}
                    </a-button>
                  </a-menu-item>
                </a-menu>
              </template>
            </a-dropdown>
          </a-space>
        </template>
      </template>
    </CustomTable>

    <!-- 编辑：抽屉（与在线构建的编辑入口一致，不再占用整页） -->
    <CustomDrawer
      v-if="editVisible"
      destroy-on-close
      placement="right"
      width="92vw"
      :open="editVisible"
      :body-style="{ padding: '12px' }"
      :footer-style="{ textAlign: 'right' }"
      @close="handleEditClose"
    >
      <template #title>
        <a-space>
          <span>{{ editingId ? $t('i18n_pipeline_edit') : $t('i18n_pipeline_add') }}</span>
          <a-tag v-if="editingName">{{ editingName }}</a-tag>
        </a-space>
      </template>
      <PipelineEdit
        v-if="editVisible"
        :id="editingId"
        ref="pipelineEdit"
        v-model:edit-steps="editSteps"
        @close="handleEditClose"
        @saved="handleSaved"
        @saving-change="(v) => (editSaving = v)"
      />
      <!-- 底部操作固定在各步骤之外（与在线构建编辑一致）：内容再长也不影响按钮位置 -->
      <template #footer>
        <a-space>
          <a-button data-testid="pipeline-cancel" @click="handleEditClose">{{ $t('i18n_625fb26b4b') }}</a-button>
          <a-divider type="vertical" />
          <a-button :disabled="editSteps === 0" data-testid="pipeline-step-prev" @click="editSteps -= 1">
            {{ $t('i18n_eeb6908870') }}
          </a-button>
          <a-button
            type="primary"
            :disabled="editSteps === editStepCount - 1"
            data-testid="pipeline-step-next"
            @click="editSteps += 1"
          >
            {{ $t('i18n_38ce27d846') }}
          </a-button>
          <a-divider type="vertical" />
          <a-button
            type="primary"
            :loading="editSaving"
            data-testid="pipeline-save"
            @click="$refs.pipelineEdit && $refs.pipelineEdit.handleSave()"
          >
            {{ $t('i18n_be5fbbe34c') }}
          </a-button>
        </a-space>
      </template>
    </CustomDrawer>

    <!-- 运行记录：抽屉 -->
    <CustomDrawer
      v-if="runVisible"
      destroy-on-close
      placement="right"
      width="82vw"
      :open="runVisible"
      :body-style="{ padding: '12px' }"
      @close="runVisible = false"
    >
      <template #title>{{ $t('i18n_pipeline_run_record') }}</template>
      <PipelineRun v-if="runVisible" :open="runVisible" :pipeline-id="runningId" :pipeline-name="runningName" />
    </CustomDrawer>

    <!-- 触发器：地址列表 + 复制 + 重置由通用组件负责，调用说明留在本页 -->
    <CustomModal
      v-if="triggerVisible"
      v-model:open="triggerVisible"
      destroy-on-close
      :title="$t('i18n_4696724ed3')"
      width="50%"
      :footer="null"
      :mask-closable="false"
    >
      <TriggerUrlDialog
        v-if="triggerVisible"
        :id="triggerId"
        :api="triggerApi"
        :links="triggerLinks"
        data-testid="pipeline-trigger-dialog"
      >
        <a-alert :message="$t('i18n_947d983961')" type="warning" show-icon>
          <template #description>{{ $t('i18n_pipeline_trigger_tip') }}</template>
        </a-alert>
      </TriggerUrlDialog>
    </CustomModal>

    <!-- 删除流水线：必须输入名称确认，并明确告知会连带删除运行记录与磁盘数据。
         独立挂在页面层：之前嵌在「触发器」弹窗里（v-if="triggerVisible"），删除弹窗永远打不开 -->
    <a-modal
      v-model:open="deleteVisible"
      :title="$t('i18n_pipeline_delete_title')"
      :ok-text="$t('i18n_2f4aaddde3')"
      :ok-button-props="{ danger: true, disabled: !deleteConfirmed }"
      :width="460"
      @ok="handleDelete"
    >
      <a-alert type="warning" show-icon :message="$t('i18n_pipeline_delete_warning')" />
      <p class="delete-hint">{{ $t('i18n_pipeline_delete_type_name', { name: deleteTarget.name }) }}</p>
      <a-input v-model:value="deleteInput" :placeholder="deleteTarget.name" data-testid="pipeline-delete-input" />
    </a-modal>
  </div>
</template>

<script>
import { message } from 'ant-design-vue'
import {
  getPipelineList,
  deletePipeline,
  getTriggerUrl,
  runPipeline,
  cancelPipeline,
  pipelineStatusMap,
  pipelineStatusColor,
  getPipelineGroupAll,
  getPipelineRefIntegrity
} from '@/api/pipeline'
import { parseTime, COMPUTED_PAGINATION, PAGE_DEFAULT_LIST_QUERY, CHANGE_PAGE } from '@/utils/const'
import PipelineEdit from './edit.vue'
import PipelineRun from './run.vue'
import TriggerUrlDialog from '@/components/trigger-url-dialog.vue'

export default {
  name: 'PipelineList',
  components: { PipelineEdit, PipelineRun, TriggerUrlDialog },
  data() {
    return {
      pipelineStatusMap,
      pipelineStatusColor,
      loading: false,
      list: [],
      listQuery: Object.assign({}, PAGE_DEFAULT_LIST_QUERY, {
        '%name%': '',
        // 分组筛选与在线构建列表一致：下拉选已有分组，后端按 groupName 精确匹配
        groupName: undefined,
        status: undefined
      }),
      // 分组候选项（虚拟逻辑分组：后端按当前工作空间去重返回）
      groupList: [],
      editVisible: false,
      editSteps: 0,
      // 编辑步骤数：仓库源 / 阶段编排 / 运行选项 / 事件通知
      editStepCount: 4,
      editSaving: false,
      editingId: '',
      editingName: '',
      runVisible: false,
      runningId: '',
      runningName: '',
      triggerVisible: false,
      triggerId: '',
      // 交给通用组件的取地址接口（组件内部会带 id / rest 参数调用）
      triggerApi: getTriggerUrl,
      deleteVisible: false,
      deleteTarget: {},
      deleteInput: '',
      // 失效引用体检结果：key=流水线 id，value=[{kind,id,where,scope,locator}]
      refIssues: {},
      columns: [
        { title: this.$t('i18n_pipeline_name'), dataIndex: 'name', key: 'name', width: 170, ellipsis: true },
        { title: this.$t('i18n_829abe5a8d'), dataIndex: 'groupName', key: 'groupName', width: 110, ellipsis: true },
        { title: this.$t('i18n_3fea7ca76c'), dataIndex: 'status', key: 'status', width: 120, align: 'center' },
        // dataIndex 必须有值：CustomTable 的列设置以 dataIndex 作唯一标识，缺失会被并成一列
        {
          title: this.$t('i18n_pipeline_col_stage'),
          dataIndex: 'stageCount',
          key: 'stageCount',
          width: 80,
          align: 'center'
        },
        {
          title: this.$t('i18n_pipeline_col_source'),
          dataIndex: 'sourceCount',
          key: 'sourceCount',
          width: 90,
          align: 'center'
        },
        {
          // 运行选项概览：只做展示（定时 / 复用目录），详细配置在编辑页
          title: this.$t('i18n_pipeline_col_options'),
          dataIndex: 'optionsSummary',
          key: 'optionsSummary',
          width: 150,
          align: 'center'
        },
        {
          title: this.$t('i18n_pipeline_run_total'),
          dataIndex: 'runNumber',
          key: 'runNumber',
          width: 80,
          align: 'center'
        },
        {
          title: this.$t('i18n_pipeline_update_time'),
          dataIndex: 'modifyTimeMillis',
          key: 'modifyTimeMillis',
          width: 155
        },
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
    pagination() {
      return COMPUTED_PAGINATION(this.listQuery)
    },
    // 触发器地址：触发运行 / 查询状态（都是 GET，地址里已带 id 与 token）
    triggerLinks() {
      return [
        { label: this.$t('i18n_pipeline_trigger_run'), field: 'triggerUrl', method: 'GET' },
        {
          label: this.$t('i18n_pipeline_trigger_status'),
          field: 'statusUrl',
          method: 'GET',
          // 状态地址必须带 id + token，否则打开只会得到「没有对应数据」（与构建触发器的状态/日志地址同一口径）
          suffix: (res) => '?id=' + ((res.data && res.data.id) || '') + '&token=' + ((res.data && res.data.token) || '')
        }
      ]
    },
    statusOptions() {
      const list = []
      Object.keys(this.pipelineStatusMap).forEach((key) => {
        list.push({ value: Number(key), label: this.pipelineStatusMap[key] })
      })
      return list
    },
    // 输入名称必须与流水线名称完全一致才允许删除（数据安全 D3：批量/含文件删除要求输入确认）
    deleteConfirmed() {
      const name = (this.deleteTarget && this.deleteTarget.name) || ''
      return name !== '' && this.deleteInput.trim() === name
    }
  },
  mounted() {
    this.loadData()
    this.loadGroupList()
  },
  // 列表页被 keep-alive 缓存：从别的页签回来时重新拉分组候选，避免「新建了分组但下拉里没有」
  activated() {
    this.loadGroupList()
  },
  methods: {
    /** 重置筛选条件：回到默认分页参数并重新查询（FilterBar 的重置按钮） */
    resetFilter() {
      this.listQuery = Object.assign({}, PAGE_DEFAULT_LIST_QUERY)
      this.handleSearch()
    },
    parseTime,
    loadGroupList() {
      getPipelineGroupAll().then((res) => {
        if (res.code === 200) {
          this.groupList = res.data || []
        }
      })
    },
    handleTableChange(pagination) {
      this.listQuery = CHANGE_PAGE(this.listQuery, { pagination })
      this.loadData()
    },
    handleSearch() {
      this.listQuery.page = 1
      this.loadData()
    },
    loadData() {
      this.loading = true
      if (!this.listQuery.order_field) {
        // 与在线构建列表一致的默认排序：最近修改在前（表里只有 modifyTimeMillis，没有 modifyTime）
        this.listQuery.order_field = 'modifyTimeMillis'
        this.listQuery.order = 'descend'
      }
      getPipelineList(this.listQuery)
        .then((res) => {
          if (res.code === 200) {
            this.list = (res.data && res.data.result) || []
            this.listQuery.total = (res.data && res.data.total) || 0
            this.loadRefIssues()
          } else {
            message.warning(res.msg)
          }
        })
        .finally(() => {
          this.loading = false
        })
    },
    // 引用体检：一次拿到整个工作空间的失效项，避免「点进去才报无效仓库」
    loadRefIssues() {
      getPipelineRefIntegrity()
        .then((res) => {
          if (res.code === 200) {
            this.refIssues = res.data || {}
          }
        })
        .catch(() => {})
    },
    refIssueOf(record) {
      return this.refIssues[record.id] || []
    },
    refIssueText(record) {
      return this.refIssueOf(record)
        .map((item) => item.where + ' → ' + item.id)
        .join('；')
    },
    stageCount(record) {
      try {
        return (JSON.parse(record.stagesJson || '[]') || []).length
      } catch {
        return 0
      }
    },
    sourceCount(record) {
      try {
        return (JSON.parse(record.sourcesJson || '[]') || []).length
      } catch {
        return 0
      }
    },
    isRunning(record) {
      return [1, 4, 9, 11].indexOf(record.status) > -1
    },
    handleAdd() {
      this.editingId = ''
      this.editingName = ''
      this.editVisible = true
    },
    handleEdit(record) {
      this.editingId = record.id
      this.editingName = record.name
      this.editVisible = true
    },
    handleEditClose() {
      this.editVisible = false
      this.editSteps = 0
      this.editSaving = false
      this.editingId = ''
      this.editingName = ''
    },
    handleSaved() {
      this.loadData()
    },
    handleRuns(record) {
      this.runningId = record.id
      this.runningName = record.name
      this.runVisible = true
    },
    handleTrigger(record) {
      this.triggerId = record.id
      this.triggerVisible = true
    },
    handleRun(record) {
      runPipeline({ id: record.id }).then((res) => {
        if (res.code === 200) {
          message.success(this.$t('i18n_pipeline_run_submitted'))
          this.handleRuns(record)
          this.loadData()
        } else {
          message.warning(res.msg)
        }
      })
    },
    handleCancel(record) {
      cancelPipeline({ id: record.id }).then((res) => {
        if (res.code === 200) {
          // 后端已按三态（已受理/已在取消中/未找到执行体）返回可读文案，直接展示
          message.info(res.data || this.$t('i18n_pipeline_cancel_requested'))
        } else {
          message.warning(res.msg)
        }
        this.loadData()
      })
    },
    optionsOf(record) {
      const empty = { cron: '', cacheBuild: false }
      if (!record || !record.optionsJson) return empty
      try {
        const data = typeof record.optionsJson === 'string' ? JSON.parse(record.optionsJson) : record.optionsJson
        return {
          cron: (data && data.autoBuildCron) || '',
          cacheBuild: !!(data && data.cacheBuild)
        }
      } catch {
        return empty
      }
    },

    openDelete(record) {
      this.deleteTarget = record
      this.deleteInput = ''
      this.deleteVisible = true
    },

    handleDelete() {
      if (!this.deleteConfirmed) {
        message.warning(this.$t('i18n_pipeline_delete_name_mismatch'))
        return
      }
      const record = this.deleteTarget
      deletePipeline({ id: record.id }).then((res) => {
        if (res.code === 200) {
          message.success(res.msg)
          // 删除成功后必须关弹窗：否则遮罩留在页面上，用户什么都点不动，看起来像「删了但没删」
          this.deleteVisible = false
          this.deleteInput = ''
          this.loadData()
        } else {
          // 失败保留弹窗，用户可以直接重试或改输入
          message.warning(res.msg)
        }
      })
    }
  }
}
</script>

<style scoped>
.ant-dropdown-link {
  white-space: nowrap;
}
</style>
