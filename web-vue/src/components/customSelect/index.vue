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
    <a-select
      v-model:value="selected"
      :style="selStyle"
      :disabled="disabled"
      show-search
      :placeholder="selectPlaceholder"
      @change="selectChange"
      @search="searchChange"
      @keydown.enter="enterCreate"
    >
      <template v-if="canReload" #suffixIcon> <ReloadOutlined @click="refreshSelect" /></template>
      <template #dropdownRender="{ menuNode: menu }">
        <v-nodes :vnodes="menu" />
        <a-divider />
        <a-space>
          <a-input
            ref="inputRef"
            v-model:value="selectInput"
            :max-length="maxLength"
            :placeholder="inputPlaceholder"
            @press-enter="addInput(selectInput)"
          />
          <a-button type="text" @click="addInput(selectInput)">
            <template #icon> <plus-outlined /> </template>{{ $t('i18n_66ab5e9f24') }}
          </a-button>
          <slot name="suffix"></slot>
        </a-space>
      </template>
      <a-select-option v-if="selectPlaceholder" value="">{{ selectPlaceholder }}</a-select-option>
      <a-select-option v-for="item in optionList" :key="item">{{ item }} </a-select-option>
    </a-select>
  </div>
</template>
<script>
import { Select } from 'ant-design-vue'
import { t } from '@/i18n/index'
export default {
  components: {
    ASelect: Select,
    VNodes: {
      props: {
        vnodes: {
          type: Object,
          required: true
        }
      },
      render() {
        return this.vnodes
      }
    }
  },
  props: {
    // 继承原组件所有props
    ...Select.props,
    data: {
      type: Array,
      default: () => []
    },
    inputPlaceholder: {
      type: String,
      default: function () {
        return t('i18n_101a86bc84')
      }
    },
    selectPlaceholder: {
      type: String,
      default: function () {
        return t('i18n_708c9d6d2a')
      }
    },
    selStyle: { type: String, default: '' },

    maxLength: {
      type: Number,
      default: 200
    },
    canReload: {
      type: Boolean,
      default: false
    }
  },
  emits: ['update:value', 'onRefreshSelect', 'change', 'addOption'],

  data() {
    return {
      selectInput: '',
      // 选择器搜索框里的关键字：回车时可据此直接创建新选项，避免「打了字但没点新增」被静默丢弃
      searchText: '',

      optionList: [],
      selected: ''
    }
  },
  watch: {
    value: {
      handler(v) {
        this.selected = v
      },
      immediate: true
    },
    data: {
      handler(v) {
        this.optionList = v
      },
      deep: true,
      immediate: true
    }
  },

  methods: {
    selectChange(v) {
      this.searchText = ''
      this.selectInput = ''
      this.$emit('update:value', v)
      this.$emit('change', v)
    },
    // 搜索关键字同步到「新增」输入框：用户输入的内容始终看得见，点新增或回车即可落值
    searchChange(v) {
      this.searchText = v || ''
      if (this.searchText) {
        this.selectInput = this.searchText
      }
    },
    // 搜索框里直接回车：命中已有选项交给组件选中，未命中则创建，避免输入被静默丢弃
    enterCreate(e) {
      const text = (this.searchText || '').trim()
      if (!text) {
        return
      }
      if (this.optionList.indexOf(text) !== -1) {
        return
      }
      e && e.preventDefault && e.preventDefault()
      this.addInput(text)
    },
    addInput(v) {
      const text = typeof v === 'string' ? v.trim() : v
      if (!text) {
        return
      }
      let index = this.optionList.indexOf(text)
      if (index === -1) {
        this.optionList = [...this.optionList, text]
      }
      this.selectInput = ''
      this.searchText = ''
      this.selected = text
      //
      this.selectChange(text)
      this.$emit('addOption', this.optionList)
    },
    refreshSelect() {
      this.$emit('onRefreshSelect')
    }
  }
}
</script>
