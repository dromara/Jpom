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
    <a-alert v-if="!canEdit" type="info" show-icon :message="$t('i18n_wl_readonly')" style="margin-bottom: 10px" />

    <a-tabs v-model:active-key="activeTab">
      <!-- 机器视角：资产管理是系统级，不依赖「当前工作空间」 -->
      <a-tab-pane key="machines" :tab="$t('i18n_wl_tab_machines')">
        <CustomTable
          is-show-tools
          table-name="whitelistMachineView"
          :columns="machineColumns"
          :data-source="machineRows"
          :loading="machineLoading"
          :pagination="false"
          :scroll="{ x: 'max-content' }"
          size="middle"
          bordered
          row-key="machineId"
          :empty-description="$t('i18n_wl_machine_empty')"
          @refresh="loadMachines"
        >
          <template #toolPrefix>
            <a-button type="primary" :disabled="!canEdit || !machineRows.length" @click="onPushAll">
              {{ $t('i18n_wl_push_all') }}
            </a-button>
          </template>
          <template #tableBodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'status'">
              <a-tooltip :title="record.message || ''">
                <a-tag :color="statusColor(record.status)">{{ statusLabel(record.status) }}</a-tag>
              </a-tooltip>
            </template>
            <template v-else-if="column.dataIndex === 'boundWorkspaces'">
              <a-tag v-for="item in record.boundWorkspaces" :key="item">{{ workspaceName(item) }}</a-tag>
            </template>
            <template v-else-if="column.dataIndex === 'lastPushTime'">
              {{ record.lastPushTime ? parseTime(record.lastPushTime) : '-' }}
            </template>
            <template v-else-if="column.dataIndex === 'operation'">
              <a-space>
                <a-button size="small" type="primary" :disabled="!canEdit" @click="onPushMachine(record)">
                  {{ $t('i18n_wl_push') }}
                </a-button>
                <a-button
                  size="small"
                  :disabled="!canEdit"
                  :loading="refreshingId === record.machineId"
                  @click="onRefreshMachine(record)"
                >
                  {{ $t('i18n_wl_refresh') }}
                </a-button>
                <a-button size="small" @click="openDiff(record)">{{ $t('i18n_wl_diff') }}</a-button>
              </a-space>
            </template>
          </template>
        </CustomTable>
      </a-tab-pane>

      <!-- 条目视角：工作空间是条目的属性，不是页面上下文 -->
      <a-tab-pane key="entries" :tab="$t('i18n_wl_tab_entries')">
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
              <a-button type="primary" :disabled="!canEdit" @click="openForm()">{{ $t('i18n_wl_add') }}</a-button>
              <a-button :disabled="!canEdit || !selectedKeys.length" @click="onBatchPush">{{ $t('i18n_wl_push') }}</a-button>
            </a-space>
          </template>
          <template #title>
            <FilterBar :loading="loading" @search="loadList" @reset="resetFilter">
              <a-select
                v-model:value="filterWorkspace"
                allow-clear
                class="search-input-item"
                :placeholder="$t('i18n_wl_workspace')"
                :options="workspaceFilterOptions"
              />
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
            <template v-if="column.dataIndex === 'workspace'">{{ workspaceName(record.workspaceId) }}</template>
            <template v-else-if="column.dataIndex === 'usage'">{{ usageLabel(record.usage) }}</template>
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
              <a-space v-if="canEdit">
                <a-button size="small" type="link" @click="openForm(record)">{{ $t('i18n_wl_edit') }}</a-button>
                <a-popconfirm :title="$t('i18n_wl_delete_confirm')" @confirm="onDelete(record)">
                  <a-button size="small" type="link" danger>{{ $t('i18n_wl_delete') }}</a-button>
                </a-popconfirm>
              </a-space>
              <span v-else>-</span>
            </template>
          </template>
        </CustomTable>
      </a-tab-pane>

      <!-- 通道视角：SSH/FTP 的目录与后缀（与机器授权同表，按通道作用域生效） -->
      <a-tab-pane key="channels" :tab="$t('i18n_wl_tab_channels')">
        <a-alert type="info" show-icon :message="$t('i18n_wl_channel_hint')" style="margin-bottom: 10px" />
        <FilterBar :loading="channelLoading" @search="loadChannels" @reset="loadChannels" />
        <CustomTable
          is-show-tools
          table-name="whitelistChannel"
          :columns="channelColumns"
          :data-source="channelRows"
          :loading="channelLoading"
          :pagination="false"
          :scroll="{ x: 'max-content' }"
          size="middle"
          bordered
          :row-key="(record) => `${record.kind}-${record.workspaceId}-${record.assetId}`"
          :empty-description="$t('i18n_wl_channel_empty')"
          @refresh="loadChannels"
        >
          <template #tableBodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'workspace'">{{ workspaceName(record.workspaceId) }}</template>
            <template v-else-if="column.dataIndex === 'kind'">
              <a-tag>{{ record.kind === 'ssh' ? 'SSH' : 'FTP' }}</a-tag>
            </template>
            <template v-else-if="column.dataIndex === 'fileDirs' || column.dataIndex === 'allowEditSuffix' || column.dataIndex === 'denyCommands'">
              <div class="wl-values">
                <a-tag v-for="item in record[column.dataIndex] || []" :key="item">{{ item }}</a-tag>
                <span v-if="!(record[column.dataIndex] || []).length">-</span>
              </div>
            </template>
            <template v-else-if="column.dataIndex === 'action'">
              <a-button v-if="canEdit" size="small" type="link" @click="openChannel(record)">{{ $t('i18n_wl_edit') }}</a-button>
              <span v-else>-</span>
            </template>
          </template>
        </CustomTable>
      </a-tab-pane>
    </a-tabs>

    <CustomModal
      v-if="channelVisible"
      v-model:open="channelVisible"
      destroy-on-close
      width="680px"
      :title="`${channelForm.kind === 'ssh' ? 'SSH' : 'FTP'} · ${channelForm.name || ''}`"
      :confirm-loading="saving"
      :mask-closable="false"
      @ok="onSaveChannel"
    >
      <a-alert type="info" show-icon :message="$t('i18n_wl_channel_form_hint')" style="margin-bottom: 10px" />
      <a-form :label-col="{ style: { width: '112px' } }" :wrapper-col="{ style: { width: 'calc(100% - 112px)' } }">
        <a-form-item :label="$t('i18n_ssh_grant_dirs')">
          <template #help>{{ $t('i18n_ssh_grant_dirs_help') }}</template>
          <a-textarea v-model:value="channelForm.fileDirs" :rows="3" />
        </a-form-item>
        <a-form-item :label="$t('i18n_649231bdee')">
          <template #help>{{ $t('i18n_ssh_grant_suffix_help') }}</template>
          <a-textarea v-model:value="channelForm.allowEditSuffix" :rows="2" />
        </a-form-item>
        <a-form-item v-if="channelForm.kind === 'ssh'" :label="$t('i18n_ssh_grant_not_allowed')">
          <template #help>{{ $t('i18n_ssh_grant_not_allowed_help') }}</template>
          <a-textarea v-model:value="channelForm.denyCommands" :rows="2" />
        </a-form-item>
      </a-form>
    </CustomModal>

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
        <a-form-item :label="$t('i18n_wl_workspace')" required>
          <a-select v-model:value="temp.workspaceId" :options="workspaceFormOptions" @change="onWorkspaceChange" />
          <template #help>{{ $t('i18n_wl_workspace_hint') }}</template>
        </a-form-item>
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
        <a-form-item v-if="temp.scopeType === 'ASSET'" :label="$t('i18n_wl_channel_asset')" required>
          <a-select
            v-model:value="temp.scopeId"
            show-search
            option-filter-prop="label"
            :options="channelAssetOptions"
            :placeholder="$t('i18n_wl_channel_asset_placeholder')"
          />
          <template #help>{{ $t('i18n_wl_channel_asset_help') }}</template>
        </a-form-item>
        <a-form-item v-if="temp.scopeType === 'GROUP'" :label="$t('i18n_wl_group')" required>
          <a-select
            v-model:value="temp.scopeId"
            show-search
            :options="groupOptions"
            :placeholder="$t('i18n_wl_select_group')"
          />
        </a-form-item>
        <a-form-item :label="$t('i18n_wl_values')" :help="$t('i18n_wl_values_extra')" required>
          <a-select
            v-model:value="temp.valueList"
            mode="tags"
            style="width: 100%"
            :placeholder="$t('i18n_wl_values_placeholder')"
            :token-separators="tokenSeparators"
          />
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

    <CustomDrawer
      v-if="diffVisible"
      destroy-on-close
      placement="right"
      width="640"
      :title="`${$t('i18n_wl_diff_title')} · ${diffRow.machineName}`"
      :open="diffVisible"
      @close="diffVisible = false"
    >
      <a-space direction="vertical" style="width: 100%">
        <a-alert
          v-if="!diffData.added.length && !diffData.removed.length"
          type="success"
          show-icon
          :message="$t('i18n_wl_diff_empty')"
        />
        <template v-for="group in diffGroups" :key="group.key">
          <a-divider orientation="left" style="margin: 8px 0">{{ group.label }}</a-divider>
          <div class="wl-values">
            <a-tag v-for="item in group.items" :key="item" :color="group.color">{{ item }}</a-tag>
            <a-typography-text v-if="!group.items.length" type="secondary">-</a-typography-text>
          </div>
        </template>
      </a-space>
    </CustomDrawer>
  </div>
</template>

<script>
import { mapState } from 'pinia'
import { CHANGE_PAGE, parseTime } from '@/utils/const'
import CustomModal from '@/components/customModal'
import CustomTable from '@/components/customTable'
import CustomDrawer from '@/components/customDrawer'
import FilterBar from '@/components/filterBar'
import { machineListData, machineListGroup } from '@/api/system/assets-machine'
import { machineSshListData } from '@/api/system/assets-ssh'
import { machineFtpListData } from '@/api/system/assets-ftp'
import { getWorkSpaceListAll } from '@/api/workspace'
import { useUserStore } from '@/stores/user'
import {
  whitelistChannels,
  whitelistDelete,
  whitelistGrouped,
  whitelistMatrix,
  whitelistOptions,
  whitelistPush,
  whitelistRefresh,
  whitelistSave
} from '@/api/whitelist'

const ALL = '__ALL__'
const GLOBAL = 'GLOBAL'

const parseJsonList = (json, key) => {
  if (!json) {
    return []
  }
  try {
    const data = typeof json === 'string' ? JSON.parse(json) : json
    const value = data && data[key]
    return (value || '')
      .split('\n')
      .map((item) => item.trim())
      .filter((item) => item.length > 0)
  } catch (e) {
    return []
  }
}

export default {
  name: 'WhitelistManage',
  components: { CustomModal, CustomTable, CustomDrawer, FilterBar },
  data() {
    return {
      activeTab: 'machines',
      loading: false,
      machineLoading: false,
      saving: false,
      refreshingId: '',
      spaces: [],
      list: [],
      machineRows: [],
      selectedKeys: [],
      usages: [],
      scopes: [],
      machines: [],
      groups: [],
      filterWorkspace: undefined,
      filterUsage: undefined,
      filterScope: undefined,
      filterKeyword: '',
      formVisible: false,
      resultRows: [],
      sshAssets: [],
      ftpAssets: [],
      ASSET_SCOPE: 'ASSET',
      channelRows: [],
      channelLoading: false,
      channelWorkspace: undefined,
      channelVisible: false,
      channelForm: { kind: 'ssh', assetId: '', workspaceId: '', name: '', fileDirs: '', allowEditSuffix: '', denyCommands: '' },
      channelColumns: [
        { title: this.$t('i18n_wl_workspace'), dataIndex: 'workspace', width: 150, ellipsis: true },
        { title: this.$t('i18n_wl_channel_kind'), dataIndex: 'kind', width: 80 },
        { title: this.$t('i18n_wl_channel_name'), dataIndex: 'name', width: 180, ellipsis: true },
        { title: this.$t('i18n_wl_channel_asset'), dataIndex: 'assetName', width: 180, ellipsis: true },
        { title: this.$t('i18n_ssh_grant_dirs'), dataIndex: 'fileDirs', width: 260 },
        { title: this.$t('i18n_649231bdee'), dataIndex: 'allowEditSuffix', width: 220 },
        { title: this.$t('i18n_ssh_grant_not_allowed'), dataIndex: 'denyCommands', width: 200 },
        { title: this.$t('i18n_wl_action'), dataIndex: 'action', width: '1%', fixed: 'right', align: 'center' }
      ],
      diffVisible: false,
      diffRow: {},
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
        { title: this.$t('i18n_wl_workspace'), dataIndex: 'workspace', width: 160, ellipsis: true },
        { title: this.$t('i18n_wl_usage'), dataIndex: 'usage', width: 200, ellipsis: true },
        { title: this.$t('i18n_wl_scope'), dataIndex: 'scope', width: 180, ellipsis: true },
        { title: this.$t('i18n_wl_values'), dataIndex: 'values', width: 300 },
        { title: this.$t('i18n_wl_mode'), dataIndex: 'mode', width: 90 },
        { title: this.$t('i18n_wl_source'), dataIndex: 'source', width: 120, ellipsis: true },
        { title: this.$t('i18n_wl_action'), dataIndex: 'action', width: '1%', fixed: 'right', align: 'center' }
      ],
      machineColumns: [
        { title: this.$t('i18n_wl_machine'), dataIndex: 'machineName', width: 170, ellipsis: true },
        { title: this.$t('i18n_wl_group'), dataIndex: 'groupName', width: 110, ellipsis: true },
        { title: this.$t('i18n_wl_bound_workspaces'), dataIndex: 'boundWorkspaces', width: 220 },
        { title: this.$t('i18n_wl_project_count'), dataIndex: 'projectCount', width: 100 },
        { title: this.$t('i18n_wl_suffix_count'), dataIndex: 'suffixCount', width: 100 },
        { title: this.$t('i18n_wl_status'), dataIndex: 'status', width: 110 },
        { title: this.$t('i18n_wl_last_push'), dataIndex: 'lastPushTime', width: 170 },
        { title: this.$t('i18n_wl_action'), dataIndex: 'operation', width: '1%', fixed: 'right', align: 'center' }
      ],
      resultColumns: [
        { title: this.$t('i18n_wl_machine'), dataIndex: 'machineName', width: 200, ellipsis: true },
        { title: this.$t('i18n_wl_status'), dataIndex: 'status', width: 120 },
        { title: this.$t('i18n_wl_message'), dataIndex: 'message', width: 420 }
      ]
    }
  },
  computed: {
    ...mapState(useUserStore, ['getUserInfo']),
    systemUser() {
      return !!(this.getUserInfo && this.getUserInfo.systemUser)
    },
    canEdit() {
      return this.systemUser
    },
    workspaceNameOptions() {
      const list = (this.spaces || []).map((item) => ({ value: item.id, label: item.name || item.id }))
      list.unshift({ value: GLOBAL, label: this.$t('i18n_wl_global') })
      return list
    },
    channelAssetOptions() {
      // 通道用途决定资产类型：SSH_* 只看 SSH 资产，FTP_* 只看 FTP 资产
      const usage = this.temp && this.temp.usage ? this.temp.usage : ''
      const list = usage.startsWith('SSH') ? this.sshAssets : usage.startsWith('FTP') ? this.ftpAssets : []
      return (list || []).map((item) => ({ value: item.id, label: item.name || item.id }))
    },
    channelWorkspaceOptions() {
      // 通道按空间记录存在，全局基线不在本页签展示
      return (this.spaces || []).map((item) => ({ value: item.id, label: item.name || item.id }))
    },
    workspaceFilterOptions() {
      return [{ value: ALL, label: this.$t('i18n_wl_all_workspace') }].concat(this.workspaceNameOptions)
    },
    workspaceFormOptions() {
      return this.workspaceNameOptions
    },
    usageOptions() {
      return (this.usages || []).map((item) => ({ value: item.value, label: this.labelOf(item) }))
    },
    scopeOptions() {
      return (this.scopes || []).map((item) => ({ value: item.value, label: this.labelOf(item) }))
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
          const text = [item.scopeId, item.workspaceId, ...(item.values || [])].join(' ').toLowerCase()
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
        onChange: (keys) => (this.selectedKeys = keys),
        getCheckboxProps: (record) => ({ disabled: record.scopeType !== 'MACHINE' })
      }
    },
    diffData() {
      const expected = parseJsonList(this.diffRow.expectedJson, 'project')
      const actual = parseJsonList(this.diffRow.actualJson, 'project')
      const expectedSuffix = parseJsonList(this.diffRow.expectedJson, 'allowEditSuffix')
      const actualSuffix = parseJsonList(this.diffRow.actualJson, 'allowEditSuffix')
      const diff = (left, right) => left.filter((item) => right.indexOf(item) < 0)
      return {
        added: diff(expected, actual).concat(diff(expectedSuffix, actualSuffix)),
        removed: diff(actual, expected).concat(diff(actualSuffix, expectedSuffix)),
        same: expected.filter((item) => actual.indexOf(item) >= 0).concat(expectedSuffix.filter((item) => actualSuffix.indexOf(item) >= 0))
      }
    },
    diffGroups() {
      return [
        { key: 'added', label: this.$t('i18n_wl_diff_added'), color: 'orange', items: this.diffData.added },
        { key: 'removed', label: this.$t('i18n_wl_diff_removed'), color: 'red', items: this.diffData.removed },
        { key: 'same', label: this.$t('i18n_wl_diff_same'), color: 'green', items: this.diffData.same }
      ]
    }
  },
  activated() {
    // 页面被 keep-alive 缓存：再次进入不会执行 mounted，这里补一次定位
    if (this.$route.path === '/system/assets/whitelist' && Object.keys(this.$route.query || {}).length) {
      this.applyRouteQuery()
    }
  },
  watch: {
    '$route.query'() {
      if (this.$route.path === '/system/assets/whitelist') {
        this.applyRouteQuery()
      }
    },
    activeTab(key) {
      if (key === 'channels') {
        this.loadChannels()
      }
    },
    'pagination.total'(val) {
      if (this.pagination.current > 1 && (this.pagination.current - 1) * this.pagination.pageSize >= val) {
        this.pagination.current = 1
      }
    }
  },
  mounted() {
    // 其他页面跳转过来时会带定位参数（空间/用途/页签），一步到位
    this.applyRouteQuery()
    if (!this.filterWorkspace) {
      // 资产管理是系统级页面：默认「全部空间」，不依赖当前工作空间
      this.filterWorkspace = ALL
    }
    this.loadSpaces()
    this.loadChannelAssets()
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
    machineListData({ page: 1, limit: 100 }).then((res) => {
      if (res.code === 200) {
        this.machines = (res.data.result || []).map((item) => ({ id: item.id, name: item.name }))
      }
    })
    this.loadMachines()
    this.loadList()
    if (this.activeTab === 'channels') {
      // 直接带 tab=channels 进来时 watch 不会触发，这里补一次
      this.loadChannels()
    }
  },
  methods: {
    applyRouteQuery() {
      const query = this.$route.query || {}
      let workspaceChanged = false
      if (query.workspaceId && query.workspaceId !== this.filterWorkspace) {
        this.filterWorkspace = query.workspaceId
        workspaceChanged = true
      }
      if (query.usage) {
        this.filterUsage = query.usage
      } else if (Object.keys(query).length) {
        // 带定位参数跳进来但没给 usage：清掉上一次残留的用途筛选，否则列表会被莫名其妙收窄
        this.filterUsage = undefined
      }
      let tab = query.tab
      if (tab !== 'entries' && tab !== 'channels' && tab !== 'machines') {
        tab = query.usage
          ? (String(query.usage).startsWith('SSH') || String(query.usage).startsWith('FTP') ? 'channels' : 'entries')
          : this.activeTab
      }
      if (tab && tab !== this.activeTab) {
        this.activeTab = tab
        if (tab === 'channels') {
          // 页签已切换时 watch 会触发，这里显式再补一次，避免 keep-alive 场景漏加载
          this.loadChannels()
        }
      }
      if (workspaceChanged || Object.keys(query).length) {
        this.loadList()
      }
    },
    parseTime,
    labelOf(item) {
      if (!item) {
        return ''
      }
      return item.labelKey ? this.$t(item.labelKey) : item.label
    },
    workspaceName(workspaceId) {
      if (!workspaceId) {
        return '-'
      }
      if (workspaceId === GLOBAL) {
        return this.$t('i18n_wl_global')
      }
      const hit = (this.spaces || []).find((item) => item.id === workspaceId)
      return hit ? hit.name || workspaceId : workspaceId
    },
    usageLabel(usage) {
      return this.labelOf((this.usages || []).find((item) => item.value === usage)) || usage
    },
    scopeLabel(scopeType) {
      return this.labelOf((this.scopes || []).find((item) => item.value === scopeType)) || scopeType
    },
    scopeName(scopeType, scopeId) {
      if (scopeType === 'MACHINE') {
        const hit = (this.machines || []).find((item) => item.id === scopeId)
        return hit ? hit.name || scopeId : scopeId
      }
      if (scopeType === 'ASSET') {
        // 通道条目的 scopeId 是通道资产 id：展示资产名，未找到再回退 id
        const assets = [...(this.sshAssets || []), ...(this.ftpAssets || [])]
        const hit = assets.find((item) => item.id === scopeId)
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
      return map[status] || status || '-'
    },
    statusColor(status) {
      if (status === 'OK') return 'green'
      if (status === 'CONFLICT' || status === 'FAIL') return 'red'
      if (status === 'DRIFT' || status === 'OFFLINE') return 'orange'
      return 'blue'
    },
    resetFilter() {
      this.filterWorkspace = ALL
      this.filterUsage = undefined
      this.filterScope = undefined
      this.filterKeyword = ''
      this.loadList()
    },
    onTableChange(pagination) {
      this.pagination = CHANGE_PAGE(this.pagination, { pagination })
    },
    onWorkspaceChange() {
      this.temp.scopeId = undefined
    },
    onUsageChange(usage) {
      this.temp.valueList = []
      this.temp.scopeId = undefined
      if (String(usage || '').startsWith('SSH') || String(usage || '').startsWith('FTP')) {
        // 通道用途只能落在通道作用域上（服务端同样校验）
        this.temp.scopeType = 'ASSET'
      } else if (this.temp.scopeType === 'ASSET') {
        this.temp.scopeType = 'SPACE'
      }
    },
    onScopeChange() {
      this.temp.scopeId = undefined
    },
    loadChannelAssets() {
      machineSshListData({ page: 1, limit: 100 }).then((res) => {
        if (res.code === 200) {
          this.sshAssets = (res.data && (res.data.result || res.data)) || []
        }
      })
      machineFtpListData({ page: 1, limit: 100 }).then((res) => {
        if (res.code === 200) {
          this.ftpAssets = (res.data && (res.data.result || res.data)) || []
        }
      })
    },
    loadSpaces() {
      getWorkSpaceListAll().then((res) => {
        if (res.code === 200) {
          this.spaces = res.data || []
        }
      })
    },
    loadList() {
      this.loading = true
      whitelistGrouped({ workspaceId: this.filterWorkspace || ALL })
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
    loadMachines() {
      this.machineLoading = true
      whitelistMatrix({ workspaceId: ALL })
        .then((res) => {
          if (res.code === 200) {
            this.machineRows = res.data || []
          }
        })
        .finally(() => (this.machineLoading = false))
    },
    openForm(record) {
      this.resultRows = []
      if (record) {
        this.temp = {
          edit: true,
          workspaceId: record.workspaceId,
          usage: record.usage,
          scopeType: record.scopeType,
          scopeId: record.scopeId,
          mode: record.mode,
          valueList: (record.values || []).slice()
        }
      } else {
        this.temp = {
          workspaceId: this.filterWorkspace && this.filterWorkspace !== ALL ? this.filterWorkspace : undefined,
          usage: 'PROJECT_PATH',
          scopeType: 'SPACE',
          mode: 'ADD',
          valueList: []
        }
      }
      this.formVisible = true
    },
    onSave() {
      if (!this.temp.workspaceId) {
        $notification.warn({ message: this.$t('i18n_wl_workspace_required') })
        return
      }
      this.saving = true
      whitelistSave({
        workspaceId: this.temp.workspaceId,
        usage: this.temp.usage,
        scopeType: this.temp.scopeType,
        scopeId: this.temp.scopeId,
        mode: this.temp.mode,
        values: (this.temp.valueList || []).join('\n'),
        remark: this.temp.remark
      })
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
            this.loadMachines()
          }
        })
        .finally(() => (this.saving = false))
    },
    onDelete(record) {
      whitelistDelete({ ids: (record.ids || []).join(',') }).then((res) => {
        if (res.code === 200) {
          $notification.success({ message: res.msg })
          this.loadList()
          this.loadMachines()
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
          this.loadMachines()
        }
      })
    },
    onPushAll() {
      const machineIds = (this.machineRows || []).map((item) => item.machineId).filter((id) => id)
      if (!machineIds.length) {
        $notification.warn({ message: this.$t('i18n_wl_machine_empty') })
        return
      }
      whitelistPush({ machineIds: machineIds.join(',') }).then((res) => {
        if (res.code === 200) {
          this.resultRows = res.data || []
          this.loadMachines()
        }
      })
    },
    onPushMachine(record) {
      whitelistPush({ machineIds: record.machineId }).then((res) => {
        if (res.code === 200) {
          this.resultRows = res.data || []
          this.loadMachines()
        }
      })
    },
    onRefreshMachine(record) {
      this.refreshingId = record.machineId
      whitelistRefresh({ machineId: record.machineId })
        .then((res) => {
          if (res.code === 200) {
            $notification.success({ message: res.msg || this.$t('i18n_wl_refresh_ok') })
            this.loadMachines()
          }
        })
        .finally(() => (this.refreshingId = ''))
    },
    loadChannels() {
      // 资产管理是系统级页面：通道按「全部空间」列出，行上带归属空间
      this.channelLoading = true
      whitelistChannels({})
        .then((res) => {
          if (res.code === 200) {
            this.channelRows = res.data || []
          }
        })
        .finally(() => (this.channelLoading = false))
    },
    openChannel(record) {
      this.channelForm = {
        kind: record.kind,
        assetId: record.assetId,
        workspaceId: record.workspaceId,
        name: record.name,
        fileDirs: (record.fileDirs || []).join('\n'),
        allowEditSuffix: (record.allowEditSuffix || []).join('\n'),
        denyCommands: (record.denyCommands || []).join('\n')
      }
      this.channelVisible = true
    },
    onSaveChannel() {
      const ssh = this.channelForm.kind === 'ssh'
      const jobs = [
        { usage: ssh ? 'SSH_FILE_DIR' : 'FTP_FILE_DIR', values: this.channelForm.fileDirs },
        { usage: ssh ? 'SSH_EDIT_SUFFIX' : 'FTP_EDIT_SUFFIX', values: this.channelForm.allowEditSuffix }
      ]
      if (ssh) {
        jobs.push({ usage: 'SSH_CMD_DENY', values: this.channelForm.denyCommands })
      }
      const effective = jobs.filter((job) => (job.values || '').trim().length > 0)
      if (!effective.length) {
        $notification.warn({ message: this.$t('i18n_wl_channel_empty_save') })
        return
      }
      this.saving = true
      Promise.all(
        effective.map((job) =>
          whitelistSave({
            workspaceId: this.channelForm.workspaceId,
            scopeType: 'ASSET',
            scopeId: this.channelForm.assetId,
            usage: job.usage,
            values: job.values
          })
        )
      )
        .then((results) => {
          const failed = (results || []).filter((res) => res.code !== 200)
          if (failed.length) {
            $notification.warn({ message: failed[0].msg })
            return
          }
          // 后端成功响应只回 successCount/failures 明细，msg 为空串；空通知会让用户以为没生效
          $notification.success({ message: results[0].msg || this.$t('i18n_wl_channel_save_ok') })
          this.channelVisible = false
          this.loadChannels()
        })
        .finally(() => (this.saving = false))
    },
    openDiff(record) {
      this.diffRow = record
      this.diffVisible = true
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