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
    <a-alert type="info" show-icon :message="$t('i18n_ssh_grant_hint')" />

    <a-space style="margin: 12px 0" :size="8">
      <span>{{ $t('i18n_ssh_grant_workspace') }}</span>
      <a-select
        v-model:value="workspaceId"
        style="min-width: 220px"
        :options="boundOptions"
        :placeholder="$t('i18n_ssh_grant_no_binding')"
        @change="onWorkspaceChange"
      />
      <a-button v-if="canEdit" @click="openDistribute">{{ $t('i18n_ssh_grant_distribute') }}</a-button>
      <a-popconfirm
        v-if="canEdit && current"
        :title="$t('i18n_ssh_grant_unbind_confirm')"
        @confirm="onUnbind"
      >
        <a-button danger>{{ $t('i18n_ssh_grant_unbind') }}</a-button>
      </a-popconfirm>
    </a-space>

    <a-empty v-if="!boundList.length" :description="$t('i18n_ssh_grant_empty')" />

    <a-form
      v-else
      :label-col="{ style: { width: '112px' } }"
      :wrapper-col="{ style: { width: 'calc(100% - 112px)' } }"
      style="margin-top: 8px"
    >
      <a-form-item :label="$t('i18n_ssh_grant_dirs')">
        <template #help>{{ $t('i18n_ssh_grant_dirs_help') }}</template>
        <a-textarea v-model:value="form.fileDirs" :rows="4" :disabled="!canEdit" />
      </a-form-item>
      <a-form-item :label="$t('i18n_649231bdee')">
        <template #help>{{ $t('i18n_ssh_grant_suffix_help') }}</template>
        <a-textarea v-model:value="form.allowEditSuffix" :rows="3" :disabled="!canEdit" />
      </a-form-item>
      <a-form-item :label="$t('i18n_ssh_grant_not_allowed')">
        <template #help>{{ $t('i18n_ssh_grant_not_allowed_help') }}</template>
        <a-textarea v-model:value="form.notAllowedCommand" :rows="3" :disabled="!canEdit" />
      </a-form-item>
      <a-form-item :wrapper-col="{ style: { width: 'calc(100% - 112px)', marginLeft: '112px' } }">
        <a-space>
          <a-button type="primary" :disabled="!canEdit" :loading="saving" @click="onSave">
            {{ $t('i18n_wl_save') }}
          </a-button>
          <a-button :disabled="!canEdit" :loading="loading" @click="load">{{ $t('i18n_wl_refresh') }}</a-button>
        </a-space>
      </a-form-item>
    </a-form>

    <CustomModal
      v-if="distributeVisible"
      v-model:open="distributeVisible"
      destroy-on-close
      :title="$t('i18n_ssh_grant_distribute')"
      :confirm-loading="saving"
      @ok="onDistribute"
    >
      <a-form :label-col="{ style: { width: '112px' } }" :wrapper-col="{ style: { width: 'calc(100% - 112px)' } }">
        <a-form-item :label="$t('i18n_wl_workspace')" required>
          <a-select
            v-model:value="targetWorkspaceId"
            style="width: 100%"
            :options="allWorkspaceOptions"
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
import { machineListGroupWorkspaceSsh, machineSshDistribute, machineSshSaveWorkspaceConfig } from '@/api/system/assets-ssh'
import { deleteForeSsh } from '@/api/ssh'
import { getWorkSpaceListAll } from '@/api/workspace'
import { useUserStore } from '@/stores/user'

const split = (value) => (value || '').split('\n').map((item) => item.trim()).filter((item) => item.length > 0)
const join = (value) => (value || []).join('\n')

export default {
  name: 'SshGrantDrawer',
  components: { CustomModal },
  props: {
    machineSshId: {
      type: String,
      default: ''
    }
  },
  data() {
    return {
      loading: false,
      saving: false,
      distributeVisible: false,
      list: [],
      spaces: [],
      workspaceId: undefined,
      targetWorkspaceId: undefined,
      form: { fileDirs: '', allowEditSuffix: '', notAllowedCommand: '' }
    }
  },
  computed: {
    ...mapState(useUserStore, ['getUserInfo']),
    canEdit() {
      return !!(this.getUserInfo && this.getUserInfo.systemUser)
    },
    boundList() {
      return (this.list || []).filter((item) => item.workspace)
    },
    boundOptions() {
      return this.boundList.map((item) => ({
        value: item.workspaceId,
        label: item.workspace ? item.workspace.name || item.workspaceId : item.workspaceId
      }))
    },
    allWorkspaceOptions() {
      return (this.spaces || []).map((item) => ({ value: item.id, label: item.name || item.id }))
    },
    current() {
      return this.boundList.find((item) => item.workspaceId === this.workspaceId)
    }
  },
  watch: {
    machineSshId() {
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
      if (!this.machineSshId) {
        return
      }
      this.loading = true
      machineListGroupWorkspaceSsh({ id: this.machineSshId })
        .then((res) => {
          if (res.code !== 200) {
            return
          }
          this.list = res.data || []
          if (!this.boundList.length) {
            this.workspaceId = undefined
            this.form = { fileDirs: '', allowEditSuffix: '', notAllowedCommand: '' }
            return
          }
          if (!this.boundList.some((item) => item.workspaceId === this.workspaceId)) {
            this.workspaceId = this.boundList[0].workspaceId
          }
          this.onWorkspaceChange()
        })
        .finally(() => (this.loading = false))
    },
    onWorkspaceChange() {
      const cur = this.current
      if (!cur) {
        this.form = { fileDirs: '', allowEditSuffix: '', notAllowedCommand: '' }
        return
      }
      this.form = {
        fileDirs: cur.fileDirs ? join(JSON.parse(cur.fileDirs)) : '',
        allowEditSuffix: cur.allowEditSuffix ? join(JSON.parse(cur.allowEditSuffix)) : '',
        notAllowedCommand: cur.notAllowedCommand || ''
      }
    },
    onSave() {
      if (!this.current) {
        return
      }
      this.saving = true
      machineSshSaveWorkspaceConfig({
        id: this.current.id,
        machineSshId: this.machineSshId,
        workspaceId: this.workspaceId,
        name: this.current.name,
        workspaceName: this.current.workspace && this.current.workspace.name,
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
      this.distributeVisible = true
    },
    onDistribute() {
      if (!this.targetWorkspaceId) {
        $notification.warn({ message: this.$t('i18n_wl_workspace_required') })
        return
      }
      this.saving = true
      machineSshDistribute({ ids: this.machineSshId, workspaceId: this.targetWorkspaceId })
        .then((res) => {
          if (res.code === 200) {
            $notification.success({ message: res.msg })
            this.workspaceId = this.targetWorkspaceId
            this.distributeVisible = false
            this.load()
          }
        })
        .finally(() => (this.saving = false))
    },
    onUnbind() {
      if (!this.current) {
        return
      }
      deleteForeSsh(this.current.id).then((res) => {
        if (res.code === 200) {
          $notification.success({ message: res.msg })
          this.workspaceId = undefined
          this.load()
        }
      })
    }
  }
}
</script>
