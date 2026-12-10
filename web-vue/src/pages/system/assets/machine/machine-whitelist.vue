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
        <span v-if="snapshot.message" class="wl-hint">{{ snapshot.message }}</span>
      </a-descriptions-item>
      <a-descriptions-item :label="$t('i18n_wl_last_push')">
        {{ snapshot.pushTime ? parseTime(snapshot.pushTime) : '-' }}
      </a-descriptions-item>
      <a-descriptions-item :label="$t('i18n_wl_space_count')" :span="2">
        {{ (bindingWorkspaces || []).join(' / ') || '-' }}
      </a-descriptions-item>
    </a-descriptions>

    <a-form :label-col="{ style: { width: '112px' } }" :wrapper-col="{ style: { width: 'calc(100% - 112px)' } }">
      <a-form-item :label="$t('i18n_wl_workspace')" required>
        <a-select
          v-model:value="workspaceId"
          :disabled="!canEdit"
          :options="workspaceOptions"
          @change="loadData"
        />
        <div class="wl-hint"> {{ $t('i18n_wl_machine_workspace_hint') }} </div>
      </a-form-item>
      <a-form-item :label="$t('i18n_wl_usage_project_path')">
        <a-textarea v-model:value="temp.project" :rows="4" :disabled="!canEdit" :placeholder="$t('i18n_wl_values_placeholder')" />
        <div class="wl-hint">{{ $t('i18n_wl_machine_edit_hint') }}</div>
      </a-form-item>
      <a-form-item :label="$t('i18n_wl_usage_suffix')">
        <a-textarea v-model:value="temp.suffix" :rows="4" :disabled="!canEdit" :placeholder="$t('i18n_wl_values_placeholder')" />
      </a-form-item>
      <a-form-item :wrapper-col="{ style: { width: 'calc(100% - 112px)', marginLeft: '112px' } }">
        <a-space>
          <a-button type="primary" :disabled="!canEdit" :loading="saving" @click="onSave">{{ $t('i18n_wl_save_push') }}</a-button>
          <a-button :disabled="!canEdit" :loading="refreshing" @click="onRefresh">{{ $t('i18n_wl_refresh') }}</a-button>
        </a-space>
      </a-form-item>
    </a-form>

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
        <template v-else-if="column.dataIndex === 'scope'">{{ record.scopeType }}</template>
        <template v-else-if="column.dataIndex === 'source'">{{ record.source }}</template>
      </template>
    </a-table>
  </div>
</template>

<script>
import { mapState } from 'pinia'
import { parseTime } from '@/utils/const'
import { useUserStore } from '@/stores/user'
import { whitelistOptions, whitelistPush, whitelistRefresh, whitelistResolve, whitelistSave } from '@/api/whitelist'
import { getWorkSpaceListAll } from '@/api/workspace'

export default {
  name: 'MachineWhitelist',
  props: {
    machineId: {
      type: String,
      default: ''
    }
  },
  data() {
    return {
      loading: false,
      saving: false,
      refreshing: false,
      entries: [],
      workspaceId: '',
      spaces: [],
      bindingWorkspaces: [],
      usages: [],
      snapshot: {},
      temp: { project: '', suffix: '' },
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
    workspaceOptions() {
      return (this.spaces || []).map((item) => ({ value: item.id, label: item.name || item.id }))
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
          // 预填：优先机器级条目；没有条目时用解析结果（历史来源）兜底，保证存量数据照常可改
          const project = this.entries
            .filter((item) => item.usage === 'PROJECT_PATH' || item.usage === 'PROJECT_LOG')
            .map((item) => item.value)
          const suffix = this.entries.filter((item) => item.usage === 'FILE_EDIT_SUFFIX').map((item) => item.value)
          this.temp = {
            project: Array.from(new Set(project)).join('\n'),
            suffix: Array.from(new Set(suffix)).join('\n')
          }
        })
        .finally(() => (this.loading = false))
    },
    onSave() {
      this.saving = true
      const project = (this.temp.project || '')
        .split('\n')
        .map((item) => item.trim())
        .filter((item) => item.length > 0)
      const suffix = (this.temp.suffix || '')
        .split('\n')
        .map((item) => item.trim())
        .filter((item) => item.length > 0)
      const tasks = [
        whitelistSave({
          workspaceId: this.workspaceId,
          scopeType: 'MACHINE',
          scopeId: this.machineId,
          usage: 'PROJECT_PATH',
          values: project.join('\n'),
          mode: 'ADD'
        }),
        whitelistSave({
          workspaceId: this.workspaceId,
          scopeType: 'MACHINE',
          scopeId: this.machineId,
          usage: 'FILE_EDIT_SUFFIX',
          values: suffix.join('\n'),
          mode: 'ADD'
        })
      ]
      Promise.all(tasks)
        .then((results) => {
          const failures = results.reduce((acc, item) => acc.concat((item.data && item.data.failures) || []), [])
          if (failures.length) {
            $notification.error({ message: failures.map((item) => item.message).join('；') })
            return
          }
          return whitelistPush({ machineIds: this.machineId }).then((res) => {
            if (res.code === 200) {
              const row = (res.data || [])[0] || {}
              $notification.success({ message: `${this.$t('i18n_wl_result')}：${this.statusLabel(row.status)}` })
              this.loadData()
            }
          })
        })
        .finally(() => (this.saving = false))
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
      this.$router.push({ path: '/system/assets/whitelist' })
    }
  }
}
</script>

<style scoped>
.wl-hint {
  color: rgba(0, 0, 0, 0.45);
  font-size: 12px;
  margin-left: 6px;
}
</style>
