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
    <a-alert type="info" show-icon :message="hintText" />

    <div class="aw-toolbar">
      <a-typography-text strong>{{ $t('i18n_asset_assign_list') }}</a-typography-text>
      <a-button v-if="canEdit" size="small" type="primary" @click="openDistribute">
        {{ $t('i18n_asset_assign_add') }}
      </a-button>
    </div>

    <a-empty v-if="!assignments.length" :description="$t('i18n_asset_assign_empty')" />

    <a-table
      v-else
      size="small"
      :pagination="false"
      :data-source="assignments"
      :columns="columns"
      :scroll="{ x: 'max-content' }"
      row-key="rowKey"
    >
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'workspace'">{{ record.workspaceName }}</template>
        <template v-else-if="column.dataIndex === 'object'">{{ record.objectName }}</template>
        <template v-else-if="column.dataIndex === 'kind'">
          <a-tag v-if="record.kind === 'swarm'">Docker Swarm</a-tag>
          <a-tag v-else-if="record.kind === 'docker'">Docker</a-tag>
          <a-tag v-else-if="record.kind === 'ssh'">{{ $t('i18n_asset_assign_kind_ssh') }}</a-tag>
          <a-tag v-else-if="record.kind === 'ftp'">{{ $t('i18n_asset_assign_kind_ftp') }}</a-tag>
          <a-tag v-else>{{ $t('i18n_asset_assign_kind_node') }}</a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'operation'">
          <a-space>
            <a-button
              v-if="authEditable"
              size="small"
              :type="selectedId === record.objectId ? 'primary' : 'default'"
              @click="selectAssignment(record)"
            >
              {{ selectedId === record.objectId ? $t('i18n_asset_assign_selected') : $t('i18n_asset_assign_edit') }}
            </a-button>
            <a-popconfirm v-if="canEdit && canUnbind" :title="$t('i18n_asset_assign_unbind_confirm')" @confirm="onUnbind(record)">
              <a-button size="small" danger>{{ $t('i18n_ssh_grant_unbind') }}</a-button>
            </a-popconfirm>
          </a-space>
        </template>
      </template>
    </a-table>

    <a-form
      v-if="authEditable && current"
      :label-col="{ style: { width: '112px' } }"
      :wrapper-col="{ style: { width: 'calc(100% - 112px)' } }"
      style="margin-top: 16px"
    >
      <a-divider orientation="left" style="margin: 8px 0">
        {{ current.workspaceName }} · {{ current.objectName }}
      </a-divider>
      <a-form-item :label="$t('i18n_ssh_grant_dirs')">
        <template #help>{{ $t('i18n_ssh_grant_dirs_help') }}</template>
        <a-textarea v-model:value="form.fileDirs" :rows="4" :disabled="!canEdit" />
      </a-form-item>
      <a-form-item :label="$t('i18n_649231bdee')">
        <template #help>{{ $t('i18n_ssh_grant_suffix_help') }}</template>
        <a-textarea v-model:value="form.allowEditSuffix" :rows="3" :disabled="!canEdit" />
      </a-form-item>
      <a-form-item v-if="type === 'ssh'" :label="$t('i18n_ssh_grant_not_allowed')">
        <template #help>{{ $t('i18n_ssh_grant_not_allowed_help') }}</template>
        <a-textarea v-model:value="form.notAllowedCommand" :rows="3" :disabled="!canEdit" />
      </a-form-item>
      <a-form-item :wrapper-col="{ style: { width: 'calc(100% - 112px)', marginLeft: '112px' } }">
        <a-space>
          <a-button type="primary" :disabled="!canEdit" :loading="saving" @click="onSaveAuth">
            {{ $t('i18n_wl_save') }}
          </a-button>
          <a-button :loading="loading" @click="load">{{ $t('i18n_wl_refresh') }}</a-button>
        </a-space>
      </a-form-item>
    </a-form>

    <CustomModal
      v-if="distributeVisible"
      v-model:open="distributeVisible"
      destroy-on-close
      :title="$t('i18n_asset_assign_add')"
      :confirm-loading="saving"
      @ok="onDistribute"
    >
      <a-form :label-col="{ style: { width: '112px' } }" :wrapper-col="{ style: { width: 'calc(100% - 112px)' } }">
        <a-form-item v-if="type === 'docker'" :label="$t('i18n_asset_assign_kind')" required>
          <a-radio-group v-model:value="dockerType">
            <a-radio value="docker">Docker</a-radio>
            <a-radio value="swarm" :disabled="!swarmId">Docker Swarm</a-radio>
          </a-radio-group>
          <template #help>
            {{ swarmId ? $t('i18n_asset_assign_docker_type_help') : $t('i18n_asset_assign_swarm_unavailable') }}
          </template>
        </a-form-item>
        <a-form-item :label="$t('i18n_wl_workspace')" required>
          <a-select
            v-model:value="targetWorkspaceId"
            style="width: 100%"
            :options="workspaceOptions"
            :placeholder="$t('i18n_wl_workspace_required')"
          />
        </a-form-item>
      </a-form>
    </CustomModal>
  </div>
</template>

<script>
import { mapState } from 'pinia'
import CustomModal from '@/components/customModal'
import { loadAssignments } from '@/utils/workspace-assign'
import { getWorkSpaceListAll } from '@/api/workspace'
import { useUserStore } from '@/stores/user'
import { machineDistribute } from '@/api/system/assets-machine'
import { machineSshDistribute, machineSshSaveWorkspaceConfig } from '@/api/system/assets-ssh'
import { machineFtpDistribute, machineFtpSaveWorkspaceConfig } from '@/api/system/assets-ftp'
import { machineDockerDistribute } from '@/api/system/assets-docker'
import { deleteForeSsh } from '@/api/ssh'
import { deleteForeFtp } from '@/api/ftp'

const split = (value) => (value || '').split('\n').map((item) => item.trim()).filter((item) => item.length > 0)
const join = (value) => (value || []).join('\n')
const parseList = (value) => {
  if (!value) {
    return []
  }
  if (Array.isArray(value)) {
    return value
  }
  try {
    return JSON.parse(value)
  } catch (e) {
    return split(value)
  }
}

export default {
  name: 'AssetWorkspaceDrawer',
  components: { CustomModal },
  props: {
    type: {
      type: String,
      default: 'machine'
    },
    assetId: {
      type: String,
      default: ''
    },
    assetName: {
      type: String,
      default: ''
    },
    // Docker 资产是否已加入集群（决定「Swarm 集群」是否可选）
    swarmId: {
      type: String,
      default: ''
    }
  },
  data() {
    return {
      loading: false,
      saving: false,
      distributeVisible: false,
      assignments: [],
      spaces: [],
      selectedId: '',
      targetWorkspaceId: undefined,
      dockerType: 'docker',
      form: { fileDirs: '', allowEditSuffix: '', notAllowedCommand: '' }
    }
  },
  computed: {
    ...mapState(useUserStore, ['getUserInfo']),
    canEdit() {
      return !!(this.getUserInfo && this.getUserInfo.systemUser)
    },
    authEditable() {
      return this.type === 'ssh' || this.type === 'ftp'
    },
    canUnbind() {
      return this.type === 'ssh' || this.type === 'ftp'
    },
    hintText() {
      if (this.authEditable) {
        return this.$t('i18n_asset_assign_hint_auth')
      }
      if (this.type === 'machine') {
        return this.$t('i18n_asset_assign_hint_machine')
      }
      return this.$t('i18n_asset_assign_hint_docker')
    },
    workspaceOptions() {
      const bound = new Set((this.assignments || []).map((item) => item.workspaceId))
      return (this.spaces || []).filter((item) => !bound.has(item.id)).map((item) => ({ value: item.id, label: item.name || item.id }))
    },
    columns() {
      const list = [
        { title: this.$t('i18n_wl_workspace'), dataIndex: 'workspace', width: 180, ellipsis: true },
        { title: this.$t('i18n_asset_assign_object'), dataIndex: 'object', ellipsis: true },
        { title: this.$t('i18n_asset_assign_kind'), dataIndex: 'kind', width: 130 }
      ]
      if (this.authEditable || this.canUnbind) {
        list.push({ title: this.$t('i18n_wl_action'), dataIndex: 'operation', width: '1%', fixed: 'right', align: 'center' })
      }
      return list
    },
    current() {
      return (this.assignments || []).find((item) => item.objectId === this.selectedId)
    }
  },
  watch: {
    assetId() {
      this.load()
    }
  },
  mounted() {
    getWorkSpaceListAll().then((res) => {
      if (res.code === 200) {
        this.spaces = res.data || []
      }
    })
    this.load()
  },
  methods: {
    load() {
      if (!this.assetId) {
        return
      }
      this.loading = true
      loadAssignments(this.type, this.assetId)
        .then((rows) => {
          this.assignments = (rows || []).map((item, index) => ({ ...item, rowKey: item.workspaceId + '-' + item.objectId + '-' + index }))
          if (this.authEditable) {
            const keep = this.assignments.find((item) => item.objectId === this.selectedId)
            this.selectAssignment(keep || this.assignments[0])
          }
        })
        .finally(() => (this.loading = false))
    },
    selectAssignment(record) {
      if (!record) {
        this.selectedId = ''
        this.form = { fileDirs: '', allowEditSuffix: '', notAllowedCommand: '' }
        return
      }
      this.selectedId = record.objectId
      this.form = {
        fileDirs: join(parseList(record.raw && record.raw.fileDirs)),
        allowEditSuffix: join(parseList(record.raw && record.raw.allowEditSuffix)),
        notAllowedCommand: (record.raw && record.raw.notAllowedCommand) || ''
      }
    },
    onSaveAuth() {
      if (!this.current) {
        return
      }
      const api = this.type === 'ssh' ? machineSshSaveWorkspaceConfig : machineFtpSaveWorkspaceConfig
      this.saving = true
      api({
        id: this.current.objectId,
        fileDirs: this.form.fileDirs,
        allowEditSuffix: this.form.allowEditSuffix,
        notAllowedCommand: this.form.notAllowedCommand
      })
        .then((res) => {
          if (res.code === 200) {
            $notification.success({ message: res.msg })
            this.load()
          }
        })
        .finally(() => (this.saving = false))
    },
    openDistribute() {
      this.targetWorkspaceId = undefined
      this.dockerType = this.swarmId ? 'docker' : 'docker'
      this.distributeVisible = true
    },
    onDistribute() {
      if (!this.targetWorkspaceId) {
        $notification.warn({ message: this.$t('i18n_wl_workspace_required') })
        return
      }
      const apiMap = {
        machine: machineDistribute,
        ssh: machineSshDistribute,
        ftp: machineFtpDistribute,
        docker: machineDockerDistribute
      }
      this.saving = true
      apiMap[this.type]({
        ids: this.assetId,
        workspaceId: this.targetWorkspaceId,
        // Docker 必须带 type：不传服务端会按「未知参数」拒绝
        type: this.type === 'docker' ? this.dockerType : undefined
      })
        .then((res) => {
          if (res.code === 200) {
            $notification.success({ message: res.msg })
            this.distributeVisible = false
            this.load()
          }
        })
        .finally(() => (this.saving = false))
    },
    onUnbind(record) {
      const api = this.type === 'ssh' ? deleteForeSsh : deleteForeFtp
      api(record.objectId).then((res) => {
        if (res.code === 200) {
          $notification.success({ message: res.msg })
          this.selectedId = ''
          this.load()
        }
      })
    }
  }
}
</script>

<style scoped>
.aw-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 12px 0 8px;
}
</style>