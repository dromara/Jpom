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
  <div class="ai-chat-page">
    <a-card :bordered="false" :body-style="cardBodyStyle">
      <ai-assistant-panel :visible="true" page-mode />
    </a-card>
  </div>
</template>
<script lang="ts" setup>
import AiAssistantPanel from '@/components/ai-assistant/panel.vue'

const cardBodyStyle = {
  padding: '0',
  height: 'calc(100vh - 120px)',
  overflow: 'hidden'
}
</script>
<style scoped>
.ai-chat-page {
  height: 100%;
}
</style>
