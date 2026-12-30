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
  <div class="filter-bar">
    <div class="filter-bar__fields">
      <slot></slot>
    </div>
    <div class="filter-bar__actions">
      <!-- 查询与重置是同一对按钮：尺寸/形状完全一致，只用颜色区分主次（查询 primary、重置 default） -->
      <a-tooltip :title="$t('i18n_4838a3bd20')">
        <a-button type="primary" class="filter-bar__btn" :loading="loading" @click="emit('search')">{{
          $t('i18n_e5f71fc31e')
        }}</a-button>
      </a-tooltip>
      <a-button v-if="showReset" class="filter-bar__btn" @click="emit('reset')">{{ $t('i18n_4b9c3271dc') }}</a-button>
      <slot name="actions"></slot>
      <slot name="help"></slot>
    </div>
  </div>
</template>
<script setup lang="ts">
/**
 * 列表页筛选栏（统一结构与主次层级）。
 *
 * 约定：
 *  - 左侧是搜索条件控件（默认插槽），宽度统一用 `class="search-input-item"`；
 *  - 右侧固定顺序：查询 → 重置 → 页面主操作（`#actions` 插槽）→ 帮助入口（`#help` 插槽）。
 *
 * 查询与重置是「一对同形状按钮」，尺寸、圆角、内边距完全一致，**只用颜色分主次**：
 * 查询用 primary（筛选区主动作，用户改完条件第一眼要能找到），重置用 default。
 * 提示：若把查询也做成 default/文字按钮，用户在工具栏里会找不到「确定筛选」的落点，
 * 2026-12-04 的实际反馈就是「搜索按钮不明显」，因此这里固定用 primary，不再逐页自由决定。
 */
withDefaults(
  defineProps<{
    /** 查询进行中 */
    loading?: boolean
    /** 是否显示重置按钮（页面没有可重置条件时置 false） */
    showReset?: boolean
  }>(),
  { loading: false, showReset: true }
)
const emit = defineEmits<{ (e: 'search'): void; (e: 'reset'): void }>()
</script>
<style lang="less" scoped>
.filter-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  width: 100%;
  flex-wrap: wrap;

  &__fields {
    display: flex;
    align-items: center;
    gap: 8px;
    flex-wrap: wrap;
    flex: 1 1 auto;
    min-width: 0;
  }

  &__actions {
    display: flex;
    align-items: center;
    gap: 8px;
    flex: 0 0 auto;
  }

  /* 查询/重置同一尺寸，避免一个宽一个窄看起来像两种控件 */
  &__btn {
    min-width: 72px;
  }
}
</style>
