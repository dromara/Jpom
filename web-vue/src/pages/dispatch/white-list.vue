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
      <a-descriptions-item :label="$t('i18n_28e1eec677')">
        <div class="wl-values">
          <a-tag v-for="item in outGiving" :key="item">{{ item }}</a-tag>
          <span v-if="!outGiving.length">-</span>
        </div>
      </a-descriptions-item>
      <a-descriptions-item :label="$t('i18n_6f7ee71e77')">
        <div class="wl-values">
          <a-tag v-for="item in staticDir" :key="item">{{ item }}</a-tag>
          <span v-if="!staticDir.length">-</span>
        </div>
      </a-descriptions-item>
      <a-descriptions-item :label="$t('i18n_95dbee0207')">
        <div class="wl-values">
          <a-tag v-for="item in hosts" :key="item">{{ item }}</a-tag>
          <span v-if="!hosts.length">-</span>
        </div>
      </a-descriptions-item>
    </a-descriptions>
    <div class="wl-hint">{{ $t('i18n_wl_readonly_agent_hint') }}</div>
  </div>
</template>

<script>
import { mapState } from 'pinia'
import { getDispatchWhiteList } from '@/api/dispatch'
import { openGrantManage } from '@/utils/grant-link'
import { useUserStore } from '@/stores/user'

export default {
  props: {
    workspaceId: {
      type: String,
      default: ''
    }
  },
  emits: ['cancel'],
  data() {
    return {
      outGiving: [],
      staticDir: [],
      hosts: []
    }
  },
  computed: {
    ...mapState(useUserStore, ['getUserInfo']),
    systemUser() {
      return !!(this.getUserInfo && this.getUserInfo.systemUser)
    }
  },
  mounted() {
    getDispatchWhiteList({ workspaceId: this.workspaceId }).then((res) => {
      if (res.code !== 200) {
        return
      }
      const data = res.data || {}
      const split = (value) => (value || '').split('\n').map((item) => item.trim()).filter((item) => item.length > 0)
      this.outGiving = split(data.outGiving)
      this.staticDir = split(data.staticDir)
      this.hosts = split(data.allowRemoteDownloadHost)
    })
  },
  methods: {
    openManage() {
      // 页面级入口：带上当前空间，跳到授权管理后直接筛出该空间
      openGrantManage(this.$router, { workspaceId: this.workspaceId, tab: 'entries' })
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
