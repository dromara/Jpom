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
    <a-alert type="info" show-icon :message="$t('i18n_wl_single_entry_hint')">
      <template #action>
        <a-button v-if="systemUser" size="small" type="primary" @click="openManage">
          {{ $t('i18n_wl_go_manage') }}
        </a-button>
      </template>
    </a-alert>

    <a-descriptions bordered size="small" :column="1" style="margin-top: 12px">
      <a-descriptions-item :label="$t('i18n_aabdc3b7c0')">
        <div class="wl-values">
          <a-tag v-for="item in projects" :key="item">{{ item }}</a-tag>
          <span v-if="!projects.length">-</span>
        </div>
      </a-descriptions-item>
      <a-descriptions-item :label="$t('i18n_649231bdee')">
        <div class="wl-values">
          <a-tag v-for="item in suffixes" :key="item">{{ item }}</a-tag>
          <span v-if="!suffixes.length">-</span>
        </div>
      </a-descriptions-item>
    </a-descriptions>
    <div class="wl-hint">{{ $t('i18n_wl_readonly_agent_hint') }}</div>
  </div>
</template>

<script>
import { mapState } from 'pinia'
import { getWhiteList } from '@/api/node-system'
import { openGrantManage } from '@/utils/grant-link'
import { useUserStore } from '@/stores/user'

export default {
  props: {
    machineId: {
      type: String,
      default: ''
    },
    nodeId: {
      type: String,
      default: ''
    }
  },
  data() {
    return {
      projects: [],
      suffixes: []
    }
  },
  computed: {
    ...mapState(useUserStore, ['getUserInfo']),
    systemUser() {
      return !!(this.getUserInfo && this.getUserInfo.systemUser)
    }
  },
  mounted() {
    getWhiteList({ machineId: this.machineId, nodeId: this.nodeId }).then((res) => {
      if (res.code !== 200) {
        return
      }
      const data = res.data || {}
      const split = (value) => (value || '').split('\n').map((item) => item.trim()).filter((item) => item.length > 0)
      this.projects = split(data.project)
      this.suffixes = split(data.allowEditSuffix)
    })
  },
  methods: {
    openManage() {
      // 先在弹窗内触发取消（父级据此关闭弹窗），再跳授权管理
      this.$emit('cancel')
      openGrantManage(this.$router, { tab: 'entries', usage: 'PROJECT_PATH' })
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
.wl-hint {
  color: rgba(0, 0, 0, 0.45);
  font-size: 12px;
  margin-top: 8px;
}
</style>
