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
    <a-alert type="info" show-icon :message="$t('i18n_wl_machine_config_hint')">
      <template #action>
        <a-button size="small" @click="openManage">{{ $t('i18n_wl_open_manage') }}</a-button>
      </template>
    </a-alert>

    <a-descriptions bordered size="small" :column="2" style="margin: 12px 0">
      <a-descriptions-item :label="$t('i18n_wl_status')">
        <a-tag :color="statusColor(snapshot.status)">{{ statusLabel(snapshot.status) }}</a-tag>
        <a-typography-text v-if="snapshot.message" type="secondary" style="margin-left: 6px">
          {{ snapshot.message }}
        </a-typography-text>
      </a-descriptions-item>
      <a-descriptions-item :label="$t('i18n_wl_last_push')">
        {{ snapshot.pushTime ? parseTime(snapshot.pushTime) : '-' }}
      </a-descriptions-item>
      <a-descriptions-item :label="$t('i18n_wl_space_count')" :span="2">
        {{ bindingWorkspaceNames.join(' / ') || '-' }}
      </a-descriptions-item>
    </a-descriptions>

    <a-space style="margin: 12px 0">
      <a-button :disabled="!canEdit" :loading="refreshing" @click="onRefresh">{{ $t('i18n_wl_refresh') }}</a-button>
      <a-button v-if="canEdit" type="primary" @click="openManage">{{ $t('i18n_wl_go_manage') }}</a-button>
    </a-space>

    <a-divider orientation="left" style="margin: 12px 0">{{ $t('i18n_wl_effective_entries') }}</a-divider>
    <a-table
      size="small"
      :pagination="false"
      :loading="loading"
      :data-source="displayEntries"
      :columns="entryColumns"
      :scroll="{ x: 'max-content' }"
      row-key="key"
    >
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'usage'">{{ usageLabel(record.usage) }}</template>
        <template v-else-if="column.dataIndex === 'scope'">{{ scopeLabel(record.scopeType) }}</template>
        <template v-else-if="column.dataIndex === 'source'">{{ sourceLabel(record.source) }}</template>
      </template>
    </a-table>
  </div>
</template>

<script>
import { mapState } from 'pinia'
import { parseTime } from '@/utils/const'
import { useUserStore } from '@/stores/user'
import { whitelistOptions, whitelistRefresh, whitelistResolve } from '@/api/whitelist'
import { openGrantManage } from '@/utils/grant-link'
import { getWorkSpaceListAll } from '@/api/workspace'

export default {
  name: 'MachineWhitelist',
  emits: ['close'],
  props: {
    machineId: {
      type: String,
      default: ''
    }
  },
  data() {
    return {
      loading: false,
      refreshing: false,
      entries: [],
      workspaceId: '',
      spaces: [],
      bindingWorkspaces: [],
      usages: [],
      snapshot: {},
      entryColumns: [
        { title: this.$t('i18n_wl_usage'), dataIndex: 'usage', width: 200, ellipsis: true },
        { title: this.$t('i18n_wl_values'), dataIndex: 'value', ellipsis: true },
        { title: this.$t('i18n_wl_scope'), dataIndex: 'scope', width: 110 },
        { title: this.$t('i18n_wl_source'), dataIndex: 'source', width: 130 }
      ]
    }
  },
  computed: {
    ...mapState(useUserStore, ['getUserInfo']),
    canEdit() {
      return !!(this.getUserInfo && this.getUserInfo.systemUser)
    },
    bindingWorkspaceNames() {
      // 接口给的是工作空间 id：展示必须转成名称，未知/已删除的回退原 id 便于排查
      return (this.bindingWorkspaces || []).map((id) => {
        if (id === 'GLOBAL') {
          return this.$t('i18n_wl_global')
        }
        const hit = (this.spaces || []).find((item) => item.id === id)
        return hit ? hit.name || id : id
      })
    },
    displayEntries() {
      return (this.entries || []).map((item, index) => ({ ...item, key: `${item.usage}-${item.scopeType}-${item.value}-${index}` }))
    }
  },
  watch: {
    machineId() {
      this.loadData()
    }
  },
  mounted() {
    whitelistOptions().then((res) => {
      if (res.code === 200) {
        this.usages = res.data.usages || []
      }
    })
    getWorkSpaceListAll().then((res) => {
      if (res.code !== 200) {
        return
      }
      this.spaces = res.data || []
      if (!this.workspaceId && this.spaces.length) {
        // 与页面上下文一致：优先当前工作空间，便于管理员在空间里操作时不用再选
        const current = this.getUserInfo && this.getUserInfo.workspaceId
        const hit = (this.spaces || []).find((item) => item.id === current)
        this.workspaceId = hit ? hit.id : this.spaces[0].id
      }
      this.loadData()
    })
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
      const map = {
        SPACE: 'i18n_wl_scope_space',
        GROUP: 'i18n_wl_scope_group',
        MACHINE: 'i18n_wl_scope_machine',
        ASSET: 'i18n_wl_scope_asset'
      }
      return map[scopeType] ? this.$t(map[scopeType]) : scopeType || '-'
    },
    sourceLabel(source) {
      const map = {
        MANUAL: 'i18n_wl_source_manual',
        LEGACY: 'i18n_wl_source_legacy',
        PROJECT_DERIVED: 'i18n_wl_source_project'
      }
      return map[source] ? this.$t(map[source]) : source || '-'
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
      if (!this.machineId) {
        return
      }
      this.loading = true
      whitelistResolve({ machineId: this.machineId, workspaceId: this.workspaceId })
        .then((res) => {
          if (res.code !== 200) {
            return
          }
          const data = res.data || {}
          this.entries = data.entries || []
          this.bindingWorkspaces = data.bindingWorkspaces || []
          this.snapshot = data.snapshot || {}
        })
        .finally(() => (this.loading = false))
    },
    onRefresh() {
      this.refreshing = true
      whitelistRefresh({ machineId: this.machineId })
        .then((res) => {
          if (res.code === 200) {
            $notification.success({ message: res.msg || this.$t('i18n_wl_refresh_ok') })
            this.loadData()
          }
        })
        .finally(() => (this.refreshing = false))
    },
    openManage() {
      // 先关掉机器抽屉再跳转，否则覆盖层还在，用户会以为没跳
      this.$emit('close')
      openGrantManage(this.$router, {
        workspaceId: this.workspaceId,
        tab: 'entries'
      })
    }
  }
}
</script>