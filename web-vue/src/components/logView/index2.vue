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
  <div
    :style="{
      marginTop: marginTop,
      minHeight: height,
      height: height
    }"
  >
    <log-toolbar
      v-model:query="query"
      v-model:wrap="temp.wrap"
      v-model:font-size="temp.fontSize"
      v-model:auto-scroll="temp.logScroll"
      :total="stats.total"
      :matched="stats.matched"
      :show-clear="showClear"
      :show-export="showExport"
      @copy="onCopy"
      @export="onExport"
      @clear="clearLogCache"
    >
      <template #extra>
        <slot name="before"></slot>
      </template>
    </log-toolbar>
    <viewPre
      ref="viewPre"
      class="log-panel"
      :height="`calc(${height} - 76px)`"
      :query="query"
      :wrap="temp.wrap"
      :font-size="temp.fontSize"
      :config="temp"
      @stats="onStats"
    ></viewPre>
  </div>
</template>
<script>
import viewPre from './view-pre.vue'
import logToolbar from './toolbar.vue'
import { copyText } from '@/utils/clipboard'

export default {
  // name: 'LogView',
  components: {
    viewPre,
    logToolbar
  },
  props: {
    height: {
      type: String,
      default: '50vh'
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
    /** 页面已提供服务端「清空」时可关掉面板里的本地清空，避免同名歧义 */
    showClear: {
      type: Boolean,
      default: true
    },
    /** 同上：页面已有「下载原始文件」时仍保留「导出当前视图」，需要时可关闭 */
    showExport: {
      type: Boolean,
      default: true
    }
  },
  data() {
    return {
      temp: {
        logScroll: true,
        wrap: false,
        fontSize: 12
      },
      query: '',
      stats: { total: 0, matched: 0 }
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
  mounted() {
    const cacehJson = localStorage.getItem('log-view-cache') || '{}'
    try {
      const cacheData = JSON.parse(cacehJson)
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
      this.$refs.viewPre.appendLine(data)
    },
    clearLogCache() {
      this.$refs.viewPre.clearLogCache()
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
      import('@/utils/clipboard').then(({ downloadText }) => downloadText(`log-${Date.now()}.log`, text))
    }
  }
}
</script>
<style scoped>
.log-panel {
  margin-top: 8px;
}
</style>
