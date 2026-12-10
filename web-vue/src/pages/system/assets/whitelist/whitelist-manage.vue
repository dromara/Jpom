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
      table-name="whitelistManage"
      :columns="columns"
      :data-source="pagedList"
      :loading="loading"
      :pagination="pagination"
      :row-selection="rowSelection"
      :scroll="{ x: 'max-content' }"
      size="middle"
      bordered
      row-key="key"
      :empty-description="$t('i18n_wl_empty')"
      @refresh="loadList"
      @change="onTableChange"
    >
      <template #toolPrefix>
        <a-space>
          <a-radio-group v-model:value="scope" button-style="solid" @change="loadList">
            <a-radio-button value="space">{{ $t('i18n_wl_current_space') }}</a-radio-button>
            <a-radio-button value="global">{{ $t('i18n_wl_global') }}</a-radio-button>
          </a-radio-group>
          <a-button type="primary" @click="openForm()">{{ $t('i18n_wl_add') }}</a-button>
          <a-button :disabled="!selectedKeys.length" @click="onBatchPush">{{ $t('i18n_wl_push') }}</a-button>
        </a-space>
      </template>
      <template #title>
        <FilterBar :loading="loading" @search="loadList" @reset="resetFilter">
          <a-select
            v-model:value="filterUsage"
            allow-clear
            class="search-input-item"
            :placeholder="$t('i18n_wl_usage')"
            :options="usageOptions"
          />
          <a-select
            v-model:value="filterScope"
            allow-clear
            class="search-input-item"
            :placeholder="$t('i18n_wl_scope')"
            :options="scopeOptions"
          />
          <a-input
            v-model:value="filterKeyword"
            allow-clear
            class="search-input-item"
            :placeholder="$t('i18n_wl_search_value')"
            @press-enter="loadList"
          />
        </FilterBar>
      </template>
      <template #tableBodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'usage'">{{ usageLabel(record.usage) }}</template>
        <template v-else-if="column.dataIndex === 'scope'">
          {{ scopeLabel(record.scopeType) }}
          <span v-if="record.scopeId"> / {{ scopeName(record.scopeType, record.scopeId) }}</span>
        </template>
        <template v-else-if="column.dataIndex === 'values'">
          <div class="wl-values">
            <a-tag v-for="item in record.values" :key="item">{{ item }}</a-tag>
          </div>
        </template>
        <template v-else-if="column.dataIndex === 'mode'">{{ modeLabel(record.mode) }}</template>
        <template v-else-if="column.dataIndex === 'source'">{{ sourceLabel(record.source) }}</template>
        <template v-else-if="column.dataIndex === 'action'">
          <a-space>
            <a-button size="small" type="link" @click="openForm(record)">{{ $t('i18n_wl_edit') }}</a-button>
            <a-popconfirm :title="$t('i18n_wl_delete_confirm')" @confirm="onDelete(record)">
              <a-button size="small" type="link" danger>{{ $t('i18n_wl_delete') }}</a-button>
            </a-popconfirm>
          </a-space>
        </template>
      </template>
    </CustomTable>

    <CustomModal
      v-if="formVisible"
      v-model:open="formVisible"
      destroy-on-close
      width="680px"
      :title="temp.edit ? $t('i18n_wl_edit') : $t('i18n_wl_add')"
      :confirm-loading="saving"
      :mask-closable="false"
      @ok="onSave"
    >
      <a-form
        :model="temp"
        :label-col="{ style: { width: '112px' } }"
        :wrapper-col="{ style: { width: 'calc(100% - 112px)' } }"
        style="margin-top: 12px"
      >
        <a-form-item :label="$t('i18n_wl_usage')" required>
          <a-select v-model:value="temp.usage" :options="usageOptions" @change="onUsageChange" />
        </a-form-item>
        <a-form-item :label="$t('i18n_wl_scope')" required>
          <a-select v-model:value="temp.scopeType" :options="scopeOptions" @change="onScopeChange" />
        </a-form-item>
        <a-form-item v-if="temp.scopeType === 'MACHINE'" :label="$t('i18n_wl_machine')" required>
          <a-select
            v-model:value="temp.scopeId"
            show-search
            option-filter-prop="label"
            :options="machineOptions"
            :placeholder="$t('i18n_wl_select_machine')"
          />
        </a-form-item>
        <a-form-item v-if="temp.scopeType === 'GROUP'" :label="$t('i18n_wl_group')" required>
          <a-select
            v-model:value="temp.scopeId"
            show-search
            :options="groupOptions"
            :placeholder="$t('i18n_wl_select_group')"
          />
        </a-form-item>
        <a-form-item :label="$t('i18n_wl_values')" required>
          <a-select
            v-model:value="temp.valueList"
            mode="tags"
            style="width: 100%"
            :placeholder="$t('i18n_wl_values_placeholder')"
            :token-separators="tokenSeparators"
          />
          <div class="wl-hint">{{ $t('i18n_wl_values_extra') }}</div>
        </a-form-item>
        <a-form-item :label="$t('i18n_wl_mode')">
          <a-select v-model:value="temp.mode" :options="modeOptions" />
        </a-form-item>
        <a-form-item :label="$t('i18n_wl_remark')">
          <a-input v-model:value="temp.remark" />
        </a-form-item>
      </a-form>
    </CustomModal>

    <CustomModal
      v-if="resultRows.length"
      :open="true"
      destroy-on-close
      width="720px"
      :title="$t('i18n_wl_result')"
      :footer="null"
      @cancel="resultRows = []"
    >
      <a-table
        size="small"
        :pagination="false"
        :data-source="resultRows"
        :columns="resultColumns"
        :scroll="{ x: 'max-content' }"
        row-key="machineId"
      >
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'status'">
            <a-tag :color="statusColor(record.status)">{{ statusLabel(record.status) }}</a-tag>
          </template>
        </template>
      </a-table>
    </CustomModal>
  </div>
</template>

<script>
import { CHANGE_PAGE } from '@/utils/const'
import CustomModal from '@/components/customModal'
import CustomTable from '@/components/customTable'
import FilterBar from '@/components/filterBar'
import { machineListData, machineListGroup } from '@/api/system/assets-machine'
import { whitelistDelete, whitelistGrouped, whitelistOptions, whitelistPush, whitelistSave } from '@/api/whitelist'

export default {
  name: 'WhitelistManage',
  components: { CustomModal, CustomTable, FilterBar },
  data() {
    return {
      loading: false,
      saving: false,
      scope: 'space',
      list: [],
      selectedKeys: [],
      usages: [],
      scopes: [],
      machines: [],
      groups: [],
      filterUsage: undefined,
      filterScope: undefined,
      filterKeyword: '',
      formVisible: false,
      resultRows: [],
      temp: {},
      tokenSeparators: [',', '，'],
      pagination: {
        current: 1,
        pageSize: 10,
        pageSizeOptions: ['10', '20', '50', '100'],
        showSizeChanger: true,
        showQuickJumper: true,
        total: 0
      },
      columns: [
        { title: this.$t('i18n_wl_usage'), dataIndex: 'usage', width: 160, ellipsis: true },
        { title: this.$t('i18n_wl_scope'), dataIndex: 'scope', width: 180, ellipsis: true },
        { title: this.$t('i18n_wl_values'), dataIndex: 'values', width: 300 },
        { title: this.$t('i18n_wl_mode'), dataIndex: 'mode', width: 90 },
        { title: this.$t('i18n_wl_source'), dataIndex: 'source', width: 120, ellipsis: true },
        { title: this.$t('i18n_wl_action'), dataIndex: 'action', width: 120, fixed: 'right', align: 'center' }
      ],
      resultColumns: [
        { title: this.$t('i18n_wl_machine'), dataIndex: 'machineName', width: 200, ellipsis: true },
        { title: this.$t('i18n_wl_status'), dataIndex: 'status', width: 120 },
        { title: this.$t('i18n_wl_message'), dataIndex: 'message', width: 420 }
      ]
    }
  },
  computed: {
    usageOptions() {
      return (this.usages || []).map((item) => ({ value: item.value, label: item.label }))
    },
    scopeOptions() {
      return (this.scopes || []).map((item) => ({ value: item.value, label: item.label }))
    },
    machineOptions() {
      return (this.machines || []).map((item) => ({ value: item.id, label: item.name || item.id }))
    },
    groupOptions() {
      return (this.groups || []).map((item) => ({ value: item, label: item }))
    },
    modeOptions() {
      return [
        { value: 'ADD', label: this.$t('i18n_wl_mode_add') },
        { value: 'OVERRIDE', label: this.$t('i18n_wl_mode_override') }
      ]
    },
    filteredList() {
      const keyword = (this.filterKeyword || '').trim().toLowerCase()
      return (this.list || []).filter((item) => {
        if (this.filterUsage && item.usage !== this.filterUsage) {
          return false
        }
        if (this.filterScope && item.scopeType !== this.filterScope) {
          return false
        }
        if (keyword) {
          const text = [item.scopeId, ...(item.values || [])].join(' ').toLowerCase()
          if (text.indexOf(keyword) < 0) {
            return false
          }
        }
        return true
      })
    },
    pagedList() {
      const current = this.pagination.current
      const pageSize = this.pagination.pageSize
      const start = (current - 1) * pageSize
      return this.filteredList.slice(start, start + pageSize)
    },
    rowSelection() {
      return {
        selectedRowKeys: this.selectedKeys,
        onChange: (keys) => (this.selectedKeys = keys)
      }
    }
  },
  watch: {
    'pagination.total'(val) {
      if (this.pagination.current > 1 && (this.pagination.current - 1) * this.pagination.pageSize >= val) {
        this.pagination.current = 1
      }
    }
  },
  mounted() {
    whitelistOptions().then((res) => {
      if (res.code === 200) {
        this.usages = res.data.usages || []
        this.scopes = res.data.scopes || []
      }
    })
    machineListGroup().then((res) => {
      if (res.code === 200) {
        this.groups = res.data || []
      }
    })
    // 列表接口 limit 上限 100（超过会被服务端忽略），下拉最多展示 100 台
    machineListData({ page: 1, limit: 100 }).then((res) => {
      if (res.code === 200) {
        this.machines = (res.data.result || []).map((item) => ({ id: item.id, name: item.name }))
      }
    })
    this.loadList()
  },
  methods: {
    usageLabel(usage) {
      const hit = (this.usages || []).find((item) => item.value === usage)
      return hit ? hit.label : usage
    },
    scopeLabel(scopeType) {
      const hit = (this.scopes || []).find((item) => item.value === scopeType)
      return hit ? hit.label : scopeType
    },
    scopeName(scopeType, scopeId) {
      if (scopeType === 'MACHINE') {
        const hit = (this.machines || []).find((item) => item.id === scopeId)
        return hit ? hit.name || scopeId : scopeId
      }
      return scopeId
    },
    modeLabel(mode) {
      return mode === 'OVERRIDE' ? this.$t('i18n_wl_mode_override') : this.$t('i18n_wl_mode_add')
    },
    sourceLabel(source) {
      if (source === 'LEGACY') return this.$t('i18n_wl_source_legacy')
      if (source === 'PROJECT_DERIVED') return this.$t('i18n_wl_source_project')
      return this.$t('i18n_wl_source_manual')
    },
    statusLabel(status) {
      const map = {
        OK: this.$t('i18n_wl_status_ok'),
        PENDING: this.$t('i18n_wl_status_pending'),
        FAIL: this.$t('i18n_wl_status_fail'),
        OFFLINE: this.$t('i18n_wl_status_offline'),
        DRIFT: this.$t('i18n_wl_status_drift'),
        CONFLICT: this.$t('i18n_wl_status_conflict')
      }
      return map[status] || status
    },
    statusColor(status) {
      if (status === 'OK') return 'green'
      if (status === 'CONFLICT' || status === 'FAIL') return 'red'
      if (status === 'DRIFT' || status === 'OFFLINE') return 'orange'
      return 'blue'
    },
    resetFilter() {
      this.filterUsage = undefined
      this.filterScope = undefined
      this.filterKeyword = ''
      this.loadList()
    },
    onTableChange(pagination) {
      this.pagination = CHANGE_PAGE(this.pagination, { pagination })
    },
    onUsageChange() {
      this.temp.valueList = []
    },
    onScopeChange() {
      this.temp.scopeId = undefined
    },
    loadList() {
      this.loading = true
      const params = {}
      if (this.scope === 'global') {
        params.workspaceId = 'GLOBAL'
      }
      whitelistGrouped(params)
        .then((res) => {
          if (res.code === 200) {
            this.list = res.data || []
            this.pagination = CHANGE_PAGE(this.pagination, {
              pagination: { total: this.list.length, current: this.pagination.current }
            })
          }
        })
        .finally(() => (this.loading = false))
    },
    openForm(record) {
      this.resultRows = []
      if (record) {
        this.temp = {
          edit: true,
          usage: record.usage,
          scopeType: record.scopeType,
          scopeId: record.scopeId,
          mode: record.mode,
          valueList: (record.values || []).slice()
        }
      } else {
        this.temp = { usage: 'PROJECT_PATH', scopeType: 'SPACE', mode: 'ADD', valueList: [] }
      }
      this.formVisible = true
    },
    onSave() {
      this.saving = true
      const params = {
        usage: this.temp.usage,
        scopeType: this.temp.scopeType,
        scopeId: this.temp.scopeId,
        mode: this.temp.mode,
        values: (this.temp.valueList || []).join('\n'),
        remark: this.temp.remark
      }
      if (this.scope === 'global') {
        params.workspaceId = 'GLOBAL'
      }
      whitelistSave(params)
        .then((res) => {
          if (res.code === 200) {
            const failures = res.data.failures || []
            if (failures.length) {
              this.resultRows = failures.map((item) => ({
                machineId: item.machineId,
                machineName: item.machineId || this.scopeLabel(this.temp.scopeType),
                status: 'CONFLICT',
                message: item.message
              }))
            } else {
              $notification.success({ message: res.msg })
              this.formVisible = false
            }
            this.loadList()
          }
        })
        .finally(() => (this.saving = false))
    },
    onDelete(record) {
      whitelistDelete({ ids: (record.ids || []).join(',') }).then((res) => {
        if (res.code === 200) {
          $notification.success({ message: res.msg })
          this.loadList()
        }
      })
    },
    onBatchPush() {
      const machineIds = this.list
        .filter((item) => this.selectedKeys.includes(item.key) && item.scopeType === 'MACHINE')
        .map((item) => item.scopeId)
        .filter((id) => id)
      if (!machineIds.length) {
        $notification.warn({ message: this.$t('i18n_wl_select_machine_first') })
        return
      }
      whitelistPush({ machineIds: machineIds.join(',') }).then((res) => {
        if (res.code === 200) {
          this.resultRows = res.data || []
        }
      })
    }
  }
}
</script>

<style scoped>
.wl-values {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
.wl-hint {
  color: rgba(0, 0, 0, 0.45);
  font-size: 12px;
  margin-top: 4px;
}
</style>
