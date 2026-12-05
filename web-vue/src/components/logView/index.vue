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
    v-if="visibleModel"
    v-model:open="visibleModel"
    destroy-on-close
    :width="style.width"
    :body-style="style.bodyStyle"
    :style="style.style"
    :footer="null"
    :mask-closable="false"
    @cancel="close"
  >
    <template #title>
      <a-page-header :title="titleName" :back-icon="false" style="padding: 0">
        <template #subTitle>
          <a-row type="flex" align="middle">
            <a-col>
              <slot name="before"></slot>
            </a-col>
          </a-row>
        </template>
      </a-page-header>
    </template>

    <log-toolbar
      v-model:query="query"
      v-model:wrap="temp.wrap"
      v-model:font-size="temp.fontSize"
      v-model:auto-scroll="temp.logScroll"
      :total="stats.total"
      :matched="stats.matched"
      @copy="onCopy"
      @export="onExport"
      @clear="clearLogCache"
    />
    <viewPre
      ref="viewPre"
      class="log-panel"
      :height="`calc(${style.bodyStyle.height} - 76px)`"
      :query="query"
      :wrap="temp.wrap"
      :font-size="temp.fontSize"
      :config="temp"
      @stats="onStats"
    ></viewPre>
  </CustomModal>
</template>
<script>
import viewPre from './view-pre'
import logToolbar from './toolbar'
import { mapState } from 'pinia'
import { useGuideStore } from '@/stores/guide'
import { copyText } from '@/utils/clipboard'
export default {
  name: 'LogView',
  components: {
    viewPre,
    logToolbar
  },
  props: {
    titleName: {
      type: String,
      default: ''
    },
    marginTop: {
      type: String,
      default: '0'
    },
    /** 兼容旧调用：工具栏已内置按钮，此参数不再控制显隐 */
    extendBar: {
      type: Boolean,
      default: true
    },
    visible: {
      type: Boolean,
      default: false
    }
  },
  emits: ['close'],
  data() {
    return {
      temp: {
        logScroll: true,
        wrap: false,
        fontSize: 12
      },
      query: '',
      stats: { total: 0, matched: 0 },
      visibleModel: false
    }
  },
  computed: {
    ...mapState(useGuideStore, ['getFullscreenViewLogStyle']),
    style() {
      return this.getFullscreenViewLogStyle()
    }
  },
  watch: {
    temp: {
      deep: true,
      handler() {
        localStorage.setItem('log-view-cache', JSON.stringify(this.temp))
      }
    }
  },
  created() {
    this.visibleModel = this.visible
  },
  mounted() {
    const cacheJson = localStorage.getItem('log-view-cache') || '{}'
    try {
      const cacheData = JSON.parse(cacheJson)
      this.temp = Object.assign({}, this.temp, {
        logScroll: cacheData.logScroll !== false,
        wrap: cacheData.wrap === true,
        fontSize: cacheData.fontSize || this.temp.fontSize
      })
    } catch (e) {
      console.error(e)
    }
  },
  methods: {
    onStats(stats) {
      this.stats = stats
    },
    appendLine(data) {
      this.$refs.viewPre?.appendLine(data)
    },
    clearLogCache() {
      this.$refs.viewPre?.clearLogCache()
      this.stats = { total: 0, matched: 0 }
    },
    onCopy() {
      const text = this.$refs.viewPre?.getText() || ''
      return copyText(text).then((ok) => {
        // 成功/失败用不同文案：此前两处都提示「复制」，失败时会被误读成复制成功
        if (ok) {
          $message.success(this.$t('i18n_1e961c3b5c'))
        } else {
          $message.error(this.$t('i18n_43b25fd785'))
        }
      })
    },
    onExport() {
      const text = this.$refs.viewPre?.getText() || ''
      const name = (this.titleName || 'log').replace(/[\\/:*?"<>|]/g, '_')
      import('@/utils/clipboard').then(({ downloadText }) => downloadText(`${name}-${Date.now()}.log`, text))
    },
    close() {
      this.visibleModel = false
      this.$emit('close')
    }
  }
}
</script>
<style scoped>
.log-panel {
  margin-top: 8px;
}
</style>
