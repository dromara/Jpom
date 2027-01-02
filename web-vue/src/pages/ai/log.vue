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
    <!-- 数据表格：系统标准 CustomTable + FilterBar -->
    <CustomTable
      is-show-tools
      default-auto-refresh
      :auto-refresh-time="30"
      :active-page="activePage"
      table-name="aiCallLog"
      :empty-description="$t('i18n_ai_call_log_empty')"
      :data-source="list"
      :columns="columns"
      :pagination="pagination"
      bordered
      row-key="id"
      :scroll="{ x: 'max-content' }"
      @change="changePage"
      @refresh="loadData"
    >
      <template #title>
        <FilterBar :loading="loading" @search="loadData" @reset="resetFilter">
          <a-select
            v-model:value="listQuery.userId"
            show-search
            allow-clear
            :placeholder="$t('i18n_ai_call_log_user')"
            class="search-input-item"
          >
            <a-select-option
              v-for="item in userList"
              :key="item.id"
              :value="item.id"
              :label="item.name"
            >
              {{ item.name }}
            </a-select-option>
          </a-select>
          <a-select
            v-model:value="listQuery.status"
            allow-clear
            :placeholder="$t('i18n_ai_call_log_status')"
            class="search-input-item"
          >
            <a-select-option value="success">{{ $t('i18n_ai_call_log_status_success') }}</a-select-option>
            <a-select-option value="stopped">{{ $t('i18n_ai_call_log_status_stopped') }}</a-select-option>
            <a-select-option value="failed">{{ $t('i18n_ai_call_log_status_failed') }}</a-select-option>
          </a-select>
          <a-input
            v-model:value="listQuery['%model%']"
            :placeholder="$t('i18n_ai_call_log_model_placeholder')"
            allow-clear
            class="search-input-item"
            @press-enter="loadData"
          />
          <a-range-picker
            allow-clear
            input-read-only
            :show-time="{ format: 'HH:mm:ss' }"
            format="YYYY-MM-DD HH:mm:ss"
            value-format="YYYY-MM-DD HH:mm:ss"
            @change="
              (value, dateString) => {
                if (!dateString[0] || !dateString[1]) {
                  listQuery.createTimeMillis = ''
                } else {
                  listQuery.createTimeMillis = `${dateString[0]} ~ ${dateString[1]}`
                }
              }
            "
          />
        </FilterBar>
      </template>
      <template #tableBodyCell="{ column, text, record }">
        <template v-if="column.dataIndex === 'username'">
          <a-tooltip placement="topLeft" :title="text || record.userId">
            <span>{{ text || record.userId }}</span>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'mode'">
          {{ record.mode === 'operate' ? $t('i18n_ai_assistant_mode_operate') : $t('i18n_ai_assistant_mode_readonly') }}
        </template>
        <template v-else-if="column.dataIndex === 'model'">
          <span>{{ record.providerName ? record.providerName + ' / ' : '' }}{{ record.model }}</span>
        </template>
        <template v-else-if="column.dataIndex === 'tokens'">
          {{ record.inputTokens || 0 }} / {{ record.outputTokens || 0 }}
        </template>
        <template v-else-if="column.dataIndex === 'durationMs'">
          {{ formatDuration(record.durationMs) }}
        </template>
        <template v-else-if="column.dataIndex === 'status'">
          <a-tag :color="statusColor(text)">{{ statusText(text) }}</a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'createTimeMillis'">
          {{ parseTime(text) }}
        </template>
        <template v-else-if="column.dataIndex === 'thinking'">
          {{ text || '-' }}
        </template>
        <template v-else-if="column.tooltip">
          <a-tooltip placement="topLeft" :title="text">
            <span>{{ text }}</span>
          </a-tooltip>
        </template>
      </template>
    </CustomTable>
  </div>
</template>
<script>
import { aiCallLogList } from '@/api/ai'
import { getUserListAll } from '@/api/user/user'
import { CHANGE_PAGE, COMPUTED_PAGINATION, PAGE_DEFAULT_LIST_QUERY, parseTime } from '@/utils/const'

export default {
  name: 'ai-log',
  data() {
    return {
      loading: false,
      list: [],
      userList: [],
      listQuery: Object.assign({}, PAGE_DEFAULT_LIST_QUERY),
      columns: [
        {
          title: this.$t('i18n_ai_call_log_time'),
          dataIndex: 'createTimeMillis',
          sorter: true,
          width: 180
        },
        {
          title: this.$t('i18n_ai_call_log_user'),
          dataIndex: 'username',
          width: 130
        },
        {
          title: this.$t('i18n_ai_call_log_mode'),
          dataIndex: 'mode',
          width: 110
        },
        {
          title: this.$t('i18n_ai_call_log_model'),
          dataIndex: 'model',
          width: 240,
          ellipsis: true,
          tooltip: true
        },
        {
          title: this.$t('i18n_ai_call_log_thinking'),
          dataIndex: 'thinking',
          width: 90
        },
        {
          title: this.$t('i18n_ai_call_log_tokens'),
          dataIndex: 'tokens',
          width: 160
        },
        {
          title: this.$t('i18n_ai_call_log_duration'),
          dataIndex: 'durationMs',
          width: 100
        },
        {
          title: this.$t('i18n_ai_call_log_tools'),
          dataIndex: 'toolCount',
          width: 90
        },
        {
          title: this.$t('i18n_ai_call_log_status'),
          dataIndex: 'status',
          width: 110
        },
        {
          title: this.$t('i18n_ai_call_log_session'),
          dataIndex: 'sessionId',
          width: 180,
          ellipsis: true,
          tooltip: true
        }
      ]
    }
  },
  computed: {
    pagination() {
      return COMPUTED_PAGINATION(this.listQuery)
    },
    activePage() {
      return this.$attrs.routerUrl === this.$route.path
    }
  },
  created() {
    this.loadData()
    this.loadUserList()
  },
  methods: {
    parseTime,
    loadUserList() {
      getUserListAll().then((res) => {
        if (res.code === 200) {
          this.userList = res.data || []
        }
      })
    },
    loadData(pointerEvent) {
      this.loading = true
      this.listQuery.page = pointerEvent?.altKey || pointerEvent?.ctrlKey ? 1 : this.listQuery.page
      aiCallLogList(this.listQuery).then((res) => {
        if (res.code === 200 && res.data) {
          this.list = res.data.result || []
          this.listQuery.total = res.data.total || 0
        }
        this.loading = false
      })
    },
    changePage(pagination, filters, sorter) {
      this.listQuery = CHANGE_PAGE(this.listQuery, { pagination, sorter })
      this.loadData()
    },
    resetFilter() {
      this.listQuery = Object.assign({}, PAGE_DEFAULT_LIST_QUERY)
      this.loadData()
    },
    formatDuration(ms) {
      if (ms === null || ms === undefined) {
        return '-'
      }
      return ms < 1000 ? `${ms} ms` : `${(ms / 1000).toFixed(2)} s`
    },
    statusText(status) {
      if (status === 'success') {
        return this.$t('i18n_ai_call_log_status_success')
      }
      if (status === 'stopped') {
        return this.$t('i18n_ai_call_log_status_stopped')
      }
      return this.$t('i18n_ai_call_log_status_failed')
    },
    statusColor(status) {
      if (status === 'success') {
        return 'success'
      }
      if (status === 'stopped') {
        return 'default'
      }
      return 'error'
    }
  }
}
</script>
