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
  <CustomModal
    destroy-on-close
    :open="true"
    :confirm-loading="confirmLoading"
    width="70%"
    :title="title"
    :ok-text="$t('i18n_be5fbbe34c')"
    :cancel-text="$t('i18n_625fb26b4b')"
    :mask-closable="false"
    @ok="handleSave"
    @cancel="$emit('cancel')"
  >
    <a-form ref="editForm" :rules="rules" :model="temp" :label-col="{ span: 5 }" :wrapper-col="{ span: 18 }">
      <a-form-item :label="$t('i18n_ssh_tunnel_name')" name="name">
        <a-input v-model:value="temp.name" :max-length="100" :placeholder="$t('i18n_ssh_tunnel_name_placeholder')" />
      </a-form-item>
      <a-form-item :label="$t('i18n_829abe5a8d')" name="group">
        <a-input v-model:value="temp.group" :max-length="50" :placeholder="$t('i18n_0a52738bb5')" />
      </a-form-item>
      <a-form-item :label="$t('i18n_ssh_tunnel_ssh')" name="sshId">
        <a-select
          v-model:value="temp.sshId"
          show-search
          allow-clear
          :filter-option="
            (input, option) => {
              const children = option.children && option.children()
              return (
                children && children[0].children && children[0].children.toLowerCase().indexOf(input.toLowerCase()) >= 0
              )
            }
          "
          :placeholder="$t('i18n_ssh_tunnel_ssh_placeholder')"
        >
          <a-select-option v-for="item in sshList" :key="item.id" :value="item.id">
            {{ item.name }}
          </a-select-option>
        </a-select>
        <template v-if="!sshList.length" #help>
          {{ $t('i18n_ssh_tunnel_ssh_empty_help') }}
        </template>
      </a-form-item>
      <a-form-item :label="$t('i18n_ssh_tunnel_type')" name="type">
        <a-select v-model:value="temp.type" :placeholder="$t('i18n_ssh_tunnel_type')">
          <a-select-option value="LOCAL">{{ $t('i18n_ssh_tunnel_type_local') }}</a-select-option>
          <a-select-option value="REMOTE">{{ $t('i18n_ssh_tunnel_type_remote') }}</a-select-option>
          <a-select-option value="DYNAMIC">{{ $t('i18n_ssh_tunnel_type_dynamic') }}</a-select-option>
        </a-select>
        <template #help>{{ typeHelp }}</template>
      </a-form-item>
      <!-- 反向转发的监听地址由目标机 sshd 的 GatewayPorts 决定，不提供输入 -->
      <a-form-item v-if="localListen" :label="$t('i18n_ssh_tunnel_listen_address')" name="listenAddress">
        <a-input v-model:value="temp.listenAddress" :max-length="120" placeholder="127.0.0.1" />
        <template #help>{{ $t('i18n_ssh_tunnel_listen_address_help') }}</template>
      </a-form-item>
      <a-form-item :label="$t('i18n_ssh_tunnel_listen_port')" name="listenPort">
        <a-input-number
          v-model:value="temp.listenPort"
          :min="1"
          :max="65535"
          style="width: 220px"
          :placeholder="$t('i18n_ssh_tunnel_port_placeholder')"
        />
      </a-form-item>
      <a-alert
        v-if="localListen && temp.listenAddress === '0.0.0.0'"
        type="warning"
        show-icon
        :message="$t('i18n_ssh_tunnel_listen_address_warning')"
        style="margin-bottom: 16px"
      />
      <template v-if="needTarget">
        <a-form-item :label="$t('i18n_ssh_tunnel_target_host')" name="targetHost">
          <a-input
            v-model:value="temp.targetHost"
            :max-length="200"
            :placeholder="$t('i18n_ssh_tunnel_target_placeholder')"
          />
        </a-form-item>
        <a-form-item :label="$t('i18n_ssh_tunnel_target_port')" name="targetPort">
          <a-input-number
            v-model:value="temp.targetPort"
            :min="1"
            :max="65535"
            style="width: 220px"
            :placeholder="$t('i18n_ssh_tunnel_port_placeholder')"
          />
        </a-form-item>
      </template>
      <a-form-item :label="$t('i18n_ssh_tunnel_auto_start')" name="autoStart">
        <a-switch v-model:checked="temp.autoStart" />
      </a-form-item>
      <a-form-item :label="$t('i18n_ssh_tunnel_remark')" name="remark">
        <a-textarea v-model:value="temp.remark" :rows="2" :max-length="200" show-count />
      </a-form-item>
    </a-form>
  </CustomModal>
</template>
<script>
import { getSshListAll } from '@/api/ssh'
import { saveSshTunnel } from '@/api/ssh-tunnel'
export default {
  props: {
    data: {
      type: Object,
      default: () => {}
    }
  },
  data() {
    return {
      confirmLoading: false,
      sshList: [],
      temp: {}
    }
  },
  computed: {
    title() {
      return this.temp.id ? this.$t('i18n_ssh_tunnel_edit') : this.$t('i18n_ssh_tunnel_add')
    },
    localListen() {
      return this.temp.type !== 'REMOTE'
    },
    needTarget() {
      return this.temp.type !== 'DYNAMIC'
    },
    typeHelp() {
      if (this.temp.type === 'REMOTE') {
        return this.$t('i18n_ssh_tunnel_type_remote_help')
      }
      if (this.temp.type === 'DYNAMIC') {
        return this.$t('i18n_ssh_tunnel_type_dynamic_help')
      }
      return this.$t('i18n_ssh_tunnel_type_local_help')
    },
    rules() {
      return {
        name: [
          {
            required: true,
            message: this.$t('i18n_ssh_tunnel_name_required'),
            trigger: 'blur'
          }
        ],
        sshId: [
          {
            required: true,
            message: this.$t('i18n_ssh_tunnel_ssh_required'),
            trigger: 'change'
          }
        ],
        type: [
          {
            required: true,
            message: this.$t('i18n_ssh_tunnel_type_required'),
            trigger: 'change'
          }
        ],
        listenPort: [
          {
            required: true,
            type: 'number',
            message: this.$t('i18n_ssh_tunnel_port_required'),
            trigger: 'change'
          }
        ]
      }
    }
  },
  created() {
    this.temp = Object.assign({ type: 'LOCAL', listenAddress: '127.0.0.1', autoStart: false }, this.data)
    this.loadSshList()
  },
  methods: {
    loadSshList() {
      getSshListAll().then((res) => {
        if (res.code === 200) {
          this.sshList = res.data || []
        }
      })
    },
    handleSave() {
      this.$refs['editForm'].validate().then(() => {
        if (this.needTarget && (!this.temp.targetHost || !this.temp.targetPort)) {
          $notification.warn({ message: this.$t('i18n_ssh_tunnel_target_required') })
          return false
        }
        const params = {
          id: this.temp.id,
          name: this.temp.name,
          group: this.temp.group,
          sshId: this.temp.sshId,
          type: this.temp.type,
          listenAddress: this.localListen ? this.temp.listenAddress : '',
          listenPort: this.temp.listenPort,
          targetHost: this.needTarget ? this.temp.targetHost : '',
          targetPort: this.needTarget ? this.temp.targetPort : undefined,
          autoStart: !!this.temp.autoStart,
          remark: this.temp.remark
        }
        this.confirmLoading = true
        saveSshTunnel(params)
          .then((res) => {
            if (res.code === 200) {
              $notification.success({ message: res.msg })
              this.$emit('confirm')
            }
          })
          .finally(() => {
            this.confirmLoading = false
          })
      })
    }
  }
}
</script>
