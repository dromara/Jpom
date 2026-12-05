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
    <!-- 数据表格 -->
    <CustomTable
      is-show-tools
      default-auto-refresh
      :auto-refresh-time="30"
      table-name="ssh-tunnel-list"
      :active-page="activePage"
      :data-source="list"
      size="middle"
      :columns="columns"
      :pagination="pagination"
      bordered
      row-key="id"
      :scroll="{
        x: 'max-content'
      }"
      @change="changePage"
      @refresh="loadData"
    >
      <template #title>
        <FilterBar :loading="loading" @search="loadData" @reset="resetFilter">
          <a-input
            v-model:value="listQuery.name"
            :placeholder="$t('i18n_ssh_tunnel_name')"
            class="search-input-item"
            allow-clear
            @press-enter="loadData"
          />
          <a-select
            v-model:value="listQuery.group"
            class="search-input-item"
            allow-clear
            show-search
            :placeholder="$t('i18n_829abe5a8d')"
            :options="groupList.map((item) => ({ value: item, label: item }))"
          />
          <template #actions>
            <a-button type="primary" @click="handleAdd">{{ $t('i18n_ssh_tunnel_add') }}</a-button>
          </template>
        </FilterBar>
      </template>
      <template #tableHelp>
        <a-tooltip>
          <template #title>
            <div>
              <ul>
                <li>{{ $t('i18n_ssh_tunnel_table_help_1') }}</li>
                <li>{{ $t('i18n_ssh_tunnel_table_help_2') }}</li>
                <li>{{ $t('i18n_ssh_tunnel_table_help_3') }}</li>
              </ul>
            </div>
          </template>
          <QuestionCircleOutlined />
        </a-tooltip>
      </template>
      <template #tableBodyCell="{ column, text, record }">
        <template v-if="column.dataIndex === 'name'">
          <a-tooltip placement="topLeft" :title="text">
            <span>{{ text }}</span>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'type'">
          {{ typeLabel(record.type) }}
        </template>
        <template v-else-if="column.dataIndex === 'sshId'">
          <a-tooltip placement="topLeft" :title="record.sshName || $t('i18n_ssh_tunnel_ssh_missing')">
            <span v-if="record.sshName">{{ record.sshName }}</span>
            <a-tag v-else color="red">{{ $t('i18n_ssh_tunnel_ssh_missing') }}</a-tag>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'endpoint'">
          <a-tooltip placement="topLeft" :title="endpointTooltip(record)">
            <span>{{ endpointText(record) }}</span>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'status'">
          <a-tooltip :title="statusMessage(record)">
            <a-tag :color="statusColor(record)">{{ statusLabel(record) }}</a-tag>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'operation'">
          <a-space>
            <a-tooltip :title="!isRunning(record) ? '' : $t('i18n_ssh_tunnel_running_tip')">
              <a-button
                type="primary"
                size="small"
                :loading="optLoading[record.id] === 'edit'"
                :disabled="isRunning(record)"
                @click="handleEdit(record)"
                >{{ $t('i18n_ssh_tunnel_edit') }}</a-button
              >
            </a-tooltip>
            <a-tooltip :title="startTip(record)">
              <a-button
                type="primary"
                size="small"
                :loading="optLoading[record.id] === 'start'"
                :disabled="isRunning(record) || !record.sshName"
                @click="doOperate(record, 'start')"
                >{{ $t('i18n_ssh_tunnel_start') }}</a-button
              >
            </a-tooltip>
            <a-tooltip :title="!isRunning(record) ? $t('i18n_ssh_tunnel_stop_disabled_tip') : ''">
              <a-button
                type="primary"
                size="small"
                :loading="optLoading[record.id] === 'stop'"
                :disabled="!isRunning(record)"
                @click="handleStop(record)"
                >{{ $t('i18n_ssh_tunnel_stop') }}</a-button
              >
            </a-tooltip>
            <a-button
              type="primary"
              size="small"
              :loading="optLoading[record.id] === 'restart'"
              :disabled="!isRunning(record)"
              @click="doOperate(record, 'restart')"
              >{{ $t('i18n_ssh_tunnel_restart') }}</a-button
            >
            <a-button type="primary" size="small" danger @click="handleDelete(record)">{{
              $t('i18n_ssh_tunnel_delete')
            }}</a-button>
          </a-space>
        </template>
      </template>
    </CustomTable>
    <!-- 编辑区 -->
    <tunnel-edit v-if="editVisible" :data="temp" @cancel="handleEditCancel" @confirm="handleEditConfirm" />
  </div>
</template>
<script>
import {
  deleteSshTunnel,
  getSshTunnelGroupList,
  getSshTunnelList,
  getSshTunnelStatus,
  operateSshTunnel
} from '@/api/ssh-tunnel'
import { CHANGE_PAGE, COMPUTED_PAGINATION, PAGE_DEFAULT_LIST_QUERY } from '@/utils/const'
import tunnelEdit from './tunnel-edit.vue'
export default {
  components: {
    tunnelEdit
  },
  data() {
    return {
      loading: false,
      listQuery: Object.assign({}, PAGE_DEFAULT_LIST_QUERY, { name: '', group: '' }),
      list: [],
      groupList: [],
      /**
       * 实时状态：key 为隧道 id
       */
      statusMap: {},
      /**
       * 行内操作 loading：key 为隧道 id，value 为正在执行的操作
       */
      optLoading: {},
      temp: {},
      editVisible: false,
      columns: [
        {
          title: this.$t('i18n_ssh_tunnel_name'),
          dataIndex: 'name',
          ellipsis: true
        },
        {
          title: this.$t('i18n_829abe5a8d'),
          dataIndex: 'group',
          ellipsis: true,
          width: 140
        },
        {
          title: this.$t('i18n_ssh_tunnel_ssh'),
          dataIndex: 'sshId',
          ellipsis: true,
          width: 180
        },
        {
          title: this.$t('i18n_ssh_tunnel_type'),
          dataIndex: 'type',
          width: 180
        },
        {
          title: this.$t('i18n_ssh_tunnel_endpoint'),
          dataIndex: 'endpoint',
          ellipsis: true,
          width: 300
        },
        {
          // 状态与操作一起固定在右侧：端点列较长时横向滚动也不会把「运行中/异常」滚出视野
          title: this.$t('i18n_ssh_tunnel_status'),
          dataIndex: 'status',
          align: 'center',
          fixed: 'right',
          width: 110
        },
        {
          title: this.$t('i18n_2b6bc0f293'),
          dataIndex: 'operation',
          fixed: 'right',
          width: '1%'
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
    this.loadGroup()
  },
  methods: {
    /** 重置筛选条件：回到默认分页参数并重新查询（FilterBar 的重置按钮） */
    resetFilter() {
      this.listQuery = Object.assign({}, PAGE_DEFAULT_LIST_QUERY)
      this.loadData()
    },
    // 加载列表（状态由 status 接口补实时值）
    loadData(pointerEvent) {
      this.loading = true
      this.listQuery.page = pointerEvent?.altKey || pointerEvent?.ctrlKey ? 1 : this.listQuery.page
      getSshTunnelList({
        page: this.listQuery.page,
        limit: this.listQuery.limit,
        name: this.listQuery.name,
        group: this.listQuery.group
      })
        .then((res) => {
          if (res.code === 200 && res.data) {
            this.list = res.data.result || []
            this.listQuery.total = res.data.total
            return this.loadStatus()
          }
        })
        .finally(() => {
          this.loading = false
        })
    },
    loadGroup() {
      getSshTunnelGroupList().then((res) => {
        if (res.code === 200) {
          this.groupList = (res.data || []).filter((item) => !!item)
        }
      })
    },
    // 批量刷新当前页实时状态
    loadStatus() {
      const ids = this.list.map((item) => item.id).filter((id) => !!id)
      if (!ids.length) {
        this.statusMap = {}
        return Promise.resolve()
      }
      return getSshTunnelStatus({ ids }).then((res) => {
        if (res.code === 200 && res.data) {
          this.statusMap = res.data
        }
      })
    },
    statusInfo(record) {
      return this.statusMap[record.id] || { status: record.lastStatus, message: record.lastStatusMsg }
    },
    isRunning(record) {
      const info = this.statusInfo(record)
      return typeof info.status === 'string' && info.status.toUpperCase() === 'RUNNING'
    },
    statusLabel(record) {
      const info = this.statusInfo(record)
      const status = (info.status || '').toUpperCase()
      if (status === 'RUNNING') {
        return this.$t('i18n_ssh_tunnel_running')
      }
      if (status === 'ERROR') {
        return this.$t('i18n_ssh_tunnel_error')
      }
      return this.$t('i18n_ssh_tunnel_stopped')
    },
    statusColor(record) {
      const status = (this.statusInfo(record).status || '').toUpperCase()
      if (status === 'RUNNING') {
        return 'green'
      }
      if (status === 'ERROR') {
        return 'red'
      }
      return 'default'
    },
    statusMessage(record) {
      return this.statusInfo(record).message || ''
    },
    typeLabel(type) {
      if (type === 'REMOTE') {
        return this.$t('i18n_ssh_tunnel_type_remote')
      }
      if (type === 'DYNAMIC') {
        return this.$t('i18n_ssh_tunnel_type_dynamic')
      }
      return this.$t('i18n_ssh_tunnel_type_local')
    },
    endpointText(record) {
      if (record.type === 'DYNAMIC') {
        return `${record.listenAddress || '127.0.0.1'}:${record.listenPort} → SOCKS5`
      }
      if (record.type === 'REMOTE') {
        return `${record.listenPort} → ${record.targetHost}:${record.targetPort}`
      }
      return `${record.listenAddress || '127.0.0.1'}:${record.listenPort} → ${record.targetHost}:${record.targetPort}`
    },
    endpointTooltip(record) {
      if (record.type === 'DYNAMIC') {
        return this.$t('i18n_ssh_tunnel_endpoint_dynamic_tip')
      }
      return this.endpointText(record)
    },
    startTip(record) {
      if (!record.sshName) {
        return this.$t('i18n_ssh_tunnel_ssh_missing')
      }
      if (this.isRunning(record)) {
        return this.$t('i18n_ssh_tunnel_running_tip')
      }
      return ''
    },
    // 启动 / 重启
    doOperate(record, opt) {
      this.optLoading[record.id] = opt
      return operateSshTunnel({ id: record.id, opt })
        .then((res) => {
          if (res.code === 200) {
            $notification.success({ message: res.msg })
          }
          return this.refreshRowStatus(record.id)
        })
        .finally(() => {
          delete this.optLoading[record.id]
        })
    },
    // 停止前确认：会断开已建立的连接
    handleStop(record) {
      $confirm({
        title: this.$t('i18n_ssh_tunnel_confirm_title'),
        zIndex: 1009,
        content: this.$t('i18n_ssh_tunnel_stop_confirm', { name: record.name }),
        okText: this.$t('i18n_ssh_tunnel_stop'),
        cancelText: this.$t('i18n_625fb26b4b'),
        onOk: () => this.doOperate(record, 'stop')
      })
    },
    refreshRowStatus(id) {
      return getSshTunnelStatus({ id }).then((res) => {
        if (res.code === 200 && res.data) {
          this.statusMap = { ...this.statusMap, ...res.data }
        }
      })
    },
    handleAdd() {
      this.temp = {}
      this.editVisible = true
    },
    handleEdit(record) {
      this.temp = Object.assign({}, record)
      this.editVisible = true
    },
    handleEditCancel() {
      this.editVisible = false
    },
    handleEditConfirm() {
      this.editVisible = false
      this.loadData()
      this.loadGroup()
    },
    handleDelete(record) {
      $confirm({
        title: this.$t('i18n_ssh_tunnel_confirm_title'),
        zIndex: 1009,
        content: this.$t('i18n_ssh_tunnel_delete_confirm', { name: record.name }),
        okText: this.$t('i18n_ssh_tunnel_delete'),
        cancelText: this.$t('i18n_625fb26b4b'),
        onOk: () => {
          return deleteSshTunnel(record.id).then((res) => {
            if (res.code === 200) {
              $notification.success({ message: res.msg })
              this.loadData()
              this.loadGroup()
            }
          })
        }
      })
    },
    changePage(pagination, filters, sorter) {
      this.listQuery = CHANGE_PAGE(this.listQuery, { pagination, sorter })
      this.loadData()
    }
  }
}
</script>
