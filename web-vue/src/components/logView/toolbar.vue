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
  <div class="log-toolbar">
    <div class="log-toolbar__left">
      <a-input
        :value="query"
        class="log-toolbar__search"
        size="small"
        allow-clear
        :placeholder="$t('i18n_e5f71fc31e')"
        :aria-label="$t('i18n_e5f71fc31e')"
        @update:value="(val) => $emit('update:query', val)"
      />
      <span v-if="query" class="log-toolbar__stat"> {{ matched }} / {{ total }} </span>
      <span v-else class="log-toolbar__stat"> {{ $t('i18n_2422ce5d01') }}: {{ total }} </span>
      <slot name="extra"></slot>
    </div>
    <div class="log-toolbar__right">
      <a-tooltip :title="$t('i18n_650306072b')">
        <span class="log-toolbar__switch">
          <span class="log-toolbar__switch-label">{{ $t('i18n_650306072b') }}</span>
          <a-switch
            size="small"
            :checked="wrap"
            :aria-label="$t('i18n_650306072b')"
            @update:checked="(val) => $emit('update:wrap', val)"
          />
        </span>
      </a-tooltip>
      <a-select
        :value="fontSize"
        size="small"
        class="log-toolbar__font"
        :aria-label="$t('i18n_fe845ee733')"
        @update:value="(val) => $emit('update:fontSize', val)"
      >
        <a-select-option v-for="size in [12, 13, 14]" :key="size" :value="size">{{ size }}px</a-select-option>
      </a-select>
      <a-tooltip :title="$t('i18n_0693e17fc1')">
        <span class="log-toolbar__switch">
          <a-switch
            size="small"
            :checked="autoScroll"
            :checked-children="$t('i18n_e0ce74fcac')"
            :un-checked-children="$t('i18n_18b34cf50d')"
            @update:checked="(val) => $emit('update:autoScroll', val)"
          />
        </span>
      </a-tooltip>
      <a-button size="small" :disabled="!total" @click="$emit('copy')">
        <template #icon><CopyOutlined /></template>{{ $t('i18n_79d3abe929') }}
      </a-button>
      <a-button v-if="showExport" size="small" :disabled="!total" @click="$emit('export')">
        <template #icon><DownloadOutlined /></template>{{ $t('i18n_0221760df3') }}
      </a-button>
      <a-button v-if="showClear" size="small" :disabled="!total" @click="$emit('clear')">
        <template #icon><DeleteOutlined /></template>{{ $t('i18n_288f0c404c') }}
      </a-button>
    </div>
  </div>
</template>
<script>
/**
 * 日志工具栏（所有日志面板共用一套交互）。
 *
 * 约定：
 *  - 左：关键字过滤（显示「命中 / 总行数」）+ 页面自定义扩展项（`#extra` 插槽）；
 *  - 右：自动换行、字号（12/13/14）、自动滚动、复制、下载、清空。
 * 只负责交互与展示，数据与滚动行为由 `view-pre` 承担；容器壳（弹窗/内嵌）从这里取事件。
 */
export default {
  name: 'LogToolbar',
  props: {
    query: { type: String, default: '' },
    wrap: { type: Boolean, default: false },
    fontSize: { type: Number, default: 12 },
    autoScroll: { type: Boolean, default: true },
    total: { type: Number, default: 0 },
    matched: { type: Number, default: 0 },
    showExport: { type: Boolean, default: true },
    showClear: { type: Boolean, default: true }
  },
  emits: ['update:query', 'update:wrap', 'update:fontSize', 'update:autoScroll', 'copy', 'export', 'clear']
}
</script>
<style lang="less" scoped>
.log-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
  width: 100%;

  &__left,
  &__right {
    display: flex;
    align-items: center;
    gap: 8px;
    flex-wrap: wrap;
  }

  &__search {
    width: 220px;
  }

  &__stat {
    font-size: 12px;
    color: var(--jp-color-text-tertiary);
    white-space: nowrap;
  }

  &__switch {
    display: inline-flex;
    align-items: center;
    gap: 4px;
  }

  &__switch-label {
    font-size: 12px;
    color: var(--jp-color-text-secondary);
  }

  &__font {
    width: 88px;
  }
}
</style>
