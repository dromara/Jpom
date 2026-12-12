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
  <div class="log-view-wrapper force-scrollbar" :style="{ '--log-font-size': fontSize + 'px' }">
    <!-- 自动换行模式：不做虚拟滚动（换行后行高不定），只渲染可见窗口内的最近若干行 -->
    <!-- 换行模式同样占满给定高度并内部滚动，避免撑高弹窗/页面 -->
    <div v-if="wrap" ref="wrapScroller" class="log-scroll log-scroll--wrap" :style="{ height: height }">
      <div v-if="!displayList.length" class="log-empty">{{ defText }}</div>
      <div v-else-if="truncated" class="log-truncated">
        {{ $t('i18n_1225ae4340', { n: maxWrapLines, total: filteredList.length }) }}
      </div>
      <div v-for="item in displayList" :key="item.id" class="item item--wrap">
        <span class="linenumber">{{ item.lineNo }}</span>
        <span class="log-text" v-html="renderItem(item)"></span>
      </div>
    </div>
    <RecycleScroller
      v-else
      :id="uniqueId"
      ref="scroller"
      class="scroller"
      :style="`min-height:${height};height:${height}`"
      key-field="id"
      :items="displayList"
      :item-size="itemHeight"
      :emit-update="false"
    >
      <template #default="{ item }">
        <div v-if="!item.warp" class="item">
          <!-- 行号用追加时记录的真实行号：过滤/截断后仍能对上原始日志行 -->
          <span class="linenumber">{{ item.lineNo }}</span>
          <span class="log-text" v-html="renderItem(item)"></span>
          &nbsp;
        </div>
      </template>
    </RecycleScroller>
    <!-- 用户向上翻查时自动暂停跟随，底部给一个「继续」入口回到实时输出 -->
    <a-button v-if="paused" class="log-resume" size="small" type="primary" @click="resume">
      {{ $t('i18n_27ca568be2') }}
    </a-button>
  </div>
</template>
<script>
import ansiparse from '@/utils/parse-ansi'
import { RecycleScroller } from 'vue-virtual-scroller'
import 'vue-virtual-scroller/dist/vue-virtual-scroller.css'
import Prism from 'prismjs'
import 'prismjs/components/prism-log'
import 'prismjs/themes/prism-okaidia.min.css'
export default {
  components: {
    RecycleScroller
  },
  props: {
    height: {
      type: String,
      default: '50vh'
    },
    config: {
      type: Object,
      default: () => {}
    },
    id: {
      type: String,
      default: 'logScrollArea'
    },
    /** 过滤关键字：只显示命中行，并高亮命中片段（大小写不敏感） */
    query: {
      type: String,
      default: ''
    },
    /** 自动换行（长行折行显示，关闭时横向滚动） */
    wrap: {
      type: Boolean,
      default: false
    },
    /** 日志字号（px） */
    fontSize: {
      type: Number,
      default: 12
    }
  },
  emits: ['stats'],
  data() {
    return {
      defText: 'loading context...',
      logContext: '',
      dataArray: [],
      idInc: 0,
      visibleStartIndex: -1,
      itemHeight: 24,
      inited: false,
      /** 换行模式渲染上限（DOM 行数保护，超过时界面会提示） */
      maxWrapLines: 2000,
      /** 用户主动上翻后暂停自动跟随 */
      paused: false,
      uniqueId: `component_${Math.random().toString(36).substring(2, 15)}`
    }
  },
  computed: {
    /** 命中过滤的行（无关键字时为全部） */
    filteredList() {
      const keyword = (this.query || '').trim().toLowerCase()
      if (!keyword) {
        return this.dataArray
      }
      return this.dataArray.filter((item) => (item.raw || '').toLowerCase().indexOf(keyword) >= 0)
    },
    showList() {
      const element = document.querySelector(`#${this.uniqueId}`)
      let result
      if (this.inited) {
        result = this.filteredList.length
          ? [...this.filteredList]
          : [
              {
                text: this.query ? '无匹配内容' : this.defText,
                id: '0-def'
              }
            ]
      } else {
        result = [
          {
            text: 'loading..................',
            id: '0-def'
          }
        ]
      }
      let warp = false
      if (element) {
        const min = Math.ceil(element.clientHeight / this.itemHeight)
        const le = min - result.length
        for (let i = 0; i < le - 1; i++) {
          result.push({
            id: 'system-warp-empty:' + i,
            warp: true
          })
          warp = true
        }
      }
      if (!warp) {
        result = result.concat([
          {
            id: 'system-warp-end:1',
            warp: true
          }
        ])
      }
      return result
    },
    displayList() {
      // 换行模式不走虚拟滚动，最多渲染最近 maxWrapLines 行，避免 DOM 过大
      if (this.wrap) {
        return this.filteredList.slice(-this.maxWrapLines)
      }
      return this.showList
    },
    /** 换行模式是否发生了截断（用于提示，避免用户以为日志丢了） */
    truncated() {
      return this.wrap && this.filteredList.length > this.maxWrapLines
    }
  },
  watch: {
    // 关键字变化：过滤后回到顶部，并把「命中 / 总行数」同步给外壳工具栏
    query() {
      this.$nextTick(() => this.scrollToTop())
      this.$emit('stats', this.getStats())
    },
    // 切换换行模式：DOM 节点变了，重绑 scroll 监听并跟随到最新输出
    wrap() {
      this.paused = false
      this.rebindAfterToggle()
    },
    // 新日志到达同样刷新行数统计
    dataArray: {
      handler() {
        this.$emit('stats', this.getStats())
      },
      deep: false
    }
  },
  mounted() {
    // 两种模式（虚拟滚动 / 换行）是不同的 DOM，切换后要重新挂监听，否则「上翻暂停」会失效
    const timer = setInterval(() => {
      const element = this.scrollerEl()
      if (element) {
        this.inited = true
        this.bindScroll(element)
        clearInterval(timer)
      }
    }, 200)
  },
  beforeUnmount() {
    this.unbindScroll()
  },
  methods: {
    scrollerEl() {
      if (this.wrap) {
        return this.$refs.wrapScroller
      }
      return document.querySelector(`#${this.uniqueId}`)
    },
    bindScroll(element) {
      if (!element || this.boundEl === element) {
        return
      }
      this.unbindScroll()
      element.addEventListener('scroll', this.onScroll, { passive: true })
      this.boundEl = element
    },
    unbindScroll() {
      if (this.boundEl) {
        this.boundEl.removeEventListener('scroll', this.onScroll)
        this.boundEl = null
      }
    },
    /** wrap 切换后 DOM 换了，等下一帧重新绑定并跟随到底部 */
    rebindAfterToggle() {
      this.$nextTick(() => {
        const element = this.scrollerEl()
        this.bindScroll(element)
        this.scrollToBottom()
      })
    },
    scrollToBottom() {
      const element = this.scrollerEl()
      if (element) {
        element.scrollTop = element.scrollHeight - element.clientHeight
        this.paused = false
      }
    },
    scrollToTop() {
      const element = this.scrollerEl()
      if (element) {
        element.scrollTop = 0
      }
    },
    /** 用户滚动：离开底部即暂停跟随；回到底部自动恢复 */
    onScroll(event) {
      const element = event ? event.target : this.scrollerEl()
      if (!element) {
        return
      }
      const distance = element.scrollHeight - element.scrollTop - element.clientHeight
      this.paused = distance > 24
    },
    /** 点「继续」回到实时输出 */
    resume() {
      this.paused = false
      this.$nextTick(() => this.scrollToBottom())
    },
    /** 当前视图纯文本（复制/导出用） */
    getText() {
      return this.filteredList.map((item) => item.raw || '').join('\n')
    },
    /** 原始行数 / 命中行数 */
    getStats() {
      return { total: this.dataArray.length, matched: this.filteredList.length }
    },
    onUpdate(viewStartIndex, viewEndIndex, visibleStartIndex, visibleEndIndex) {
      const tempArray = this.dataArray.slice(visibleStartIndex, visibleEndIndex)
      this.logContext = tempArray
        .map((item) => item.text)
        .map((item) => {
          return (
            ansiparse(item)
              .map((ansiItem) => {
                return ansiItem.text
              })
              .join('') + '\r\n'
          )
        })
        .join('')
      this.visibleStartIndex = visibleStartIndex
    },
    /** 命中高亮：先转义，再把关键字包成 <mark>（搜索时以纯文本显示，避免破坏语法着色标签） */
    renderItem(item) {
      const keyword = (this.query || '').trim()
      if (!keyword || !item.raw) {
        return item.text
      }
      const escaped = item.raw.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
      const pattern = keyword.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
      return escaped.replace(new RegExp(pattern, 'gi'), (hit) => `<mark class="log-hit">${hit}</mark>`)
    },
    appendLine(data) {
      if (!data) {
        return
      }
      const tempArray = (Array.isArray(data) ? data : [data])
        .flatMap((item) => {
          return item.split('\r\n')
        })
        .map((item) => {
          return {
            raw: ansiparse(item)
              .map((ansiItem) => {
                return ansiItem.text
              })
              .join(''),
            id: this.idInc++
          }
        })
        .map((item) => {
          return {
            raw: item.raw,
            lineNo: item.id + 1,
            text: Prism.highlight(item.raw, Prism.languages.log, 'log').replace(/\t/g, '&nbsp;&nbsp;&nbsp;&nbsp;'),
            id: item.id
          }
        })
      if (!tempArray.length) {
        return
      }
      this.dataArray = [...this.dataArray, ...tempArray]
      // 换行模式没有虚拟滚动，直接跟随底部
      if (this.wrap && !this.paused) {
        this.$nextTick(() => this.scrollToBottom())
        return
      }
      if (this.config.logScroll && !this.paused) {
        setTimeout(() => {
          this.$nextTick(() => {
            this.scrollToBottom()
          })
        }, 300)
      }
    },
    clearLogCache() {
      this.dataArray = []
      this.paused = false
      // 行号自增一起归零，否则清空后新日志的行号会从上次的计数继续，与「行数」对不上
      this.idInc = 0
      this.scrollToTop()
    }
  }
}
</script>
<style scoped>
.log-view-wrapper {
  position: relative;
  background: var(--jp-terminal-bg, #292a2b);
  color: var(--jp-terminal-fg, #ffb86c);
  padding: 10px;
  box-shadow: inset 0 0 10px 0 #e8e8e8;
  border-radius: 8px;
}
.scroller {
  height: 100%;
  width: 100%;
  font-family:
    Operator Mono,
    Source Code Pro,
    Menlo,
    Monaco,
    Consolas,
    Courier New,
    monospace;
  font-size: var(--log-font-size, 12px);
  position: relative;
  overflow-y: scroll;
}
.log-scroll--wrap {
  height: 100%;
  overflow: auto;
  font-family:
    Operator Mono,
    Source Code Pro,
    Menlo,
    Monaco,
    Consolas,
    Courier New,
    monospace;
  font-size: var(--log-font-size, 12px);
  white-space: pre-wrap;
  word-break: break-all;
}
.log-truncated {
  font-size: 12px;
  opacity: 0.75;
  padding: 2px 0 6px;
}
.log-empty {
  opacity: 0.7;
  padding: 4px 0;
}
:deep(.vue-recycle-scroller__item-wrapper) {
  white-space: nowrap;
  position: unset;
}
.item--wrap {
  display: flex;
  white-space: pre-wrap;
  word-break: break-all;
}
.log-text {
  min-width: 0;
}
.linenumber {
  color: #e6e6e6;
  padding-right: 4px;
  opacity: 0.6;
  -webkit-user-select: none;
  -moz-user-select: none;
  -ms-user-select: none;
  user-select: none;
  flex: none;
}
:deep(.log-hit) {
  background: var(--jp-log-hit-bg, #fadb14);
  color: var(--jp-log-hit-fg, #000000);
  border-radius: 2px;
  padding: 0 1px;
}
.log-resume {
  position: absolute;
  right: 18px;
  bottom: 18px;
  z-index: 3;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.35);
}
</style>
