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
  <div class="ai-assistant">
    <a-button v-if="entryAvailable" @click="openDrawer">
      <template #icon><RobotOutlined /></template>
      {{ $t('i18n_ai_assistant') }}
    </a-button>
    <a-drawer
      v-model:open="drawerOpen"
      :title="$t('i18n_ai_assistant')"
      placement="right"
      :width="'90vw'"
      :body-style="drawerBodyStyle"
      destroy-on-close
      @close="drawerOpen = false"
    >
      <ai-assistant-panel :visible="drawerOpen" />
    </a-drawer>
  </div>
</template>
<script lang="ts" setup>
import { useAiStore } from '@/stores/ai'
import AiAssistantPanel from './panel.vue'

const aiStore = useAiStore()
const drawerOpen = ref(false)
const status = computed(() => aiStore.status)
const entryAvailable = computed(() => aiStore.loaded && status.value.enabled && status.value.permitted)
const drawerBodyStyle = {
  padding: '0',
  display: 'flex',
  flexDirection: 'column',
  overflow: 'hidden'
}

const openDrawer = () => {
  if (!entryAvailable.value) {
    return
  }
  drawerOpen.value = true
}

watch(entryAvailable, (available) => {
  if (!available) {
    drawerOpen.value = false
  }
})

onMounted(() => {
  aiStore.refreshStatus()
})
</script>
<style scoped>
.ai-assistant {
  display: inline-flex;
}
</style>
