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
    <a-alert type="info" show-icon :message="$t('i18n_asset_assign_batch_hint', { count: ids.split(',').filter(Boolean).length })" />

    <a-table
      v-if="items.length"
      size="small"
      :pagination="false"
      :data-source="items"
      :columns="itemColumns"
      row-key="id"
      :scroll="{ x: 'max-content' }"
      style="margin-top: 12px"
    >
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'kind'">{{ kindLabel(record.kind) }}</template>
      </template>
    </a-table>

    <a-form :label-col="{ style: { width: '112px' } }" :wrapper-col="{ style: { width: 'calc(100% - 112px)' } }" style="margin-top: 16px">
      <a-form-item v-if="type === 'docker'" :label="$t('i18n_asset_assign_kind')" required>
        <a-radio-group v-model:value="dockerType">
          <a-radio value="docker">Docker</a-radio>
          <a-radio value="swarm" :disabled="swarmState !== 'ok'">Docker Swarm</a-radio>
        </a-radio-group>
        <template #help>
          {{ swarmHelp }}
        </template>
      </a-form-item>
      <a-form-item :label="$t('i18n_wl_workspace')" required>
        <a-select v-model:value="workspaceId" style="width: 100%" :options="workspaceOptions" :placeholder="$t('i18n_wl_workspace_required')" />
      </a-form-item>
      <a-form-item :wrapper-col="{ style: { width: 'calc(100% - 112px)', marginLeft: '112px' } }">
        <a-space>
          <a-button type="primary" :loading="saving" @click="onSubmit">{{ $t('i18n_asset_assign_add') }}</a-button>
        </a-space>
      </a-form-item>
    </a-form>
  </div>
</template>

<script>
import { getWorkSpaceListAll } from '@/api/workspace'
import { machineDistribute } from '@/api/system/assets-machine'
import { machineSshDistribute } from '@/api/system/assets-ssh'
import { machineFtpDistribute } from '@/api/system/assets-ftp'
import { machineDockerDistribute } from '@/api/system/assets-docker'

export default {
  name: 'AssetAssignBatch',
  props: {
    type: { type: String, default: 'machine' },
    ids: { type: String, default: '' },
    // 已选资产清单（id/name），用于在抽屉里先确认要分配哪些
    items: { type: Array, default: () => [] },
    swarmId: { type: String, default: '' },
    // ok=全部已入同一集群；not-in-cluster=都没入集群；mixed=部分未入/集群不一致
    swarmState: { type: String, default: '' }
  },
  data() {
    return {
      saving: false,
      spaces: [],
      workspaceId: undefined,
      dockerType: 'docker'
    }
  },
  computed: {
    itemColumns() {
      return [
        { title: this.$t('i18n_asset_assign_selected_assets'), dataIndex: 'name', ellipsis: true },
        { title: this.$t('i18n_asset_assign_kind'), dataIndex: 'kind', width: 130 }
      ]
    },
    swarmHelp() {
      if (this.swarmState === 'not-in-cluster') {
        return this.$t('i18n_asset_assign_swarm_unavailable')
      }
      if (this.swarmState === 'mixed') {
        return this.$t('i18n_asset_assign_swarm_mixed')
      }
      return this.$t('i18n_asset_assign_docker_type_help')
    },
    workspaceOptions() {
      return (this.spaces || []).map((item) => ({ value: item.id, label: item.name || item.id }))
    }
  },
  mounted() {
    getWorkSpaceListAll().then((res) => {
      if (res.code === 200) {
        this.spaces = res.data || []
      }
    })
  },
  methods: {
    kindLabel(kind) {
      const map = {
        machine: this.$t('i18n_asset_assign_kind_node'),
        ssh: this.$t('i18n_asset_assign_kind_ssh'),
        ftp: this.$t('i18n_asset_assign_kind_ftp'),
        docker: 'Docker',
        swarm: 'Docker Swarm'
      }
      return map[kind] || kind
    },
    onSubmit() {
      if (!this.workspaceId) {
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
        ids: this.ids,
        workspaceId: this.workspaceId,
        type: this.type === 'docker' ? this.dockerType : undefined
      })
        .then((res) => {
          if (res.code === 200) {
            $notification.success({ message: res.msg })
            this.$emit('done')
          }
        })
        .finally(() => (this.saving = false))
    }
  }
}
</script>