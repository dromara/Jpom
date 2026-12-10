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
    <a-alert type="info" show-icon :message="$t('i18n_wl_space_view_hint')">
      <template #action>
        <a-button v-if="systemUser" size="small" type="primary" @click="openManage">
          {{ $t('i18n_wl_go_manage') }}
        </a-button>
      </template>
    </a-alert>

    <a-tabs v-model:active-key="activeTab" style="margin-top: 8px">
      <a-tab-pane key="entries" :tab="$t('i18n_wl_space_entries')">
        <a-table
          size="small"
          :pagination="false"
          :loading="loading"
          :data-source="entries"
          :columns="entryColumns"
          :scroll="{ x: 'max-content' }"
          row-key="key"
        >
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'usage'">{{ usageLabel(record.usage) }}</template>
            <template v-else-if="column.dataIndex === 'scope'">
              {{ scopeLabel(record.scopeType) }}
            </template>
            <template v-else-if="column.dataIndex === 'values'">
              <div class="wl-values">
                <a-tag v-for="item in record.values" :key="item">{{ item }}</a-tag>
              </div>
            </template>
            <template v-else-if="column.dataIndex === 'source'">{{ sourceLabel(record.source) }}</template>
          </template>
        </a-table>
      </a-tab-pane>

      <a-tab-pane key="machines" :tab="$t('i18n_wl_effective_machines')">
        <a-table
          size="small"
          :pagination="false"
          :loading="machineLoading"
          :data-source="machines"
          :columns="machineColumns"
          :scroll="{ x: 'max-content' }"
          row-key="machineId"
          :empty-description="$t('i18n_wl_machine_empty')"
        >
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'status'">
              <a-tooltip :title="record.message || ''">
                <a-tag :color="statusColor(record.status)">{{ statusLabel(record.status) }}</a-tag>
              </a-tooltip>
            </template>
            <template v-else-if="column.dataIndex === 'lastPushTime'">
              {{ record.lastPushTime ? parseTime(record.lastPushTime) : '-' }}
            </template>
          </template>
        </a-table>
      </a-tab-pane>

      <a-tab-pane v-if="systemUser" key="classic" :tab="$t('i18n_wl_classic_config')">
        <whiteList v-if="activeTab === 'classic'" :workspace-id="workspaceId" @cancel="() => {}" />
      </a-tab-pane>
    </a-tabs>
  </div>
</template>

<script>
import { mapState } from 'pinia'
import { parseTime } from '@/utils/const'
import { useUserStore } from '@/stores/user'
import { whitelistGrouped, whitelistMatrix, whitelistOptions } from '@/api/whitelist'
import whiteList from '@/pages/dispatch/white-list.vue'

export default {
  name: 'WorkspaceGrant',
  components: { whiteList },
  props: {
    workspaceId: {
      type: String,
      default: ''
    }
  },
  data() {
    return {
      activeTab: 'entries',
      loading: false,
      machineLoading: false,
      entries: [],
      machines: [],
      usages: [],
      scopes: [],
      entryColumns: [
        { title: this.$t('i18n_wl_usage'), dataIndex: 'usage', width: 200, ellipsis: true },
        { title: this.$t('i18n_wl_scope'), dataIndex: 'scope', width: 130 },
        { title: this.$t('i18n_wl_values'), dataIndex: 'values' },
        { title: this.$t('i18n_wl_source'), dataIndex: 'source', width: 130 }
      ],
      machineColumns: [
        { title: this.$t('i18n_wl_machine'), dataIndex: 'machineName', width: 180, ellipsis: true },
        { title: this.$t('i18n_wl_project_count'), dataIndex: 'projectCount', width: 100 },
        { title: this.$t('i18n_wl_suffix_count'), dataIndex: 'suffixCount', width: 100 },
        { title: this.$t('i18n_wl_status'), dataIndex: 'status', width: 110 },
        { title: this.$t('i18n_wl_last_push'), dataIndex: 'lastPushTime', width: 170 }
      ]
    }
  },
  computed: {
    ...mapState(useUserStore, ['getUserInfo']),
    systemUser() {
      return !!(this.getUserInfo && this.getUserInfo.systemUser)
    }
  },
  watch: {
    workspaceId() {
      this.loadData()
    }
  },
  mounted() {
    whitelistOptions().then((res) => {
      if (res.code === 200) {
        this.usages = res.data.usages || []
        this.scopes = res.data.scopes || []
      }
    })
    this.loadData()
  },
  methods: {
    parseTime,
    usageLabel(usage) {
      const hit = (this.usages || []).find((item) => item.value === usage)
      if (!hit) {
        return usage
      }
      return hit.labelKey ? this.$t(hit.labelKey) : hit.label
    },
    scopeLabel(scopeType) {
      const hit = (this.scopes || []).find((item) => item.value === scopeType)
      if (!hit) {
        return scopeType
      }
      return hit.labelKey ? this.$t(hit.labelKey) : hit.label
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
      return map[status] || status || '-'
    },
    statusColor(status) {
      if (status === 'OK') return 'green'
      if (status === 'CONFLICT' || status === 'FAIL') return 'red'
      if (status === 'DRIFT' || status === 'OFFLINE') return 'orange'
      return 'blue'
    },
    loadData() {
      if (!this.workspaceId) {
        return
      }
      this.loading = true
      whitelistGrouped({ workspaceId: this.workspaceId })
        .then((res) => {
          if (res.code === 200) {
            this.entries = res.data || []
          }
        })
        .finally(() => (this.loading = false))
      this.machineLoading = true
      whitelistMatrix({ workspaceId: this.workspaceId })
        .then((res) => {
          if (res.code === 200) {
            this.machines = res.data || []
          }
        })
        .finally(() => (this.machineLoading = false))
    },
    openManage() {
      this.$router.push({ path: '/system/assets/whitelist' })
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
</style>
