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
  <a-modal v-bind="props" :body-style="bodyStyle" :z-index="zIndex">
    <slot name="default"></slot>
    <template v-if="slots.footer" #footer>
      <slot name="footer"></slot>
    </template>
    <template v-if="slots.title" #title>
      <slot name="title"></slot>
    </template>
  </a-modal>
</template>
<script lang="ts">
import { modalProps } from 'ant-design-vue/es/modal/Modal'
import { initDefaultProps } from 'ant-design-vue/es/_util/props-util'
import { CustomSlotsType } from 'ant-design-vue/es/_util/type'
import { CSSProperties, defineComponent } from 'vue'
import { increaseZIndex } from '@/utils/utils'

export default defineComponent({
  name: 'CustomModal',
  props: initDefaultProps(modalProps(), {
    // 默认宽度统一到 MODAL_WIDTH.MEDIUM（640），见 ./const.ts 的三档约定
    width: 640,
    confirmLoading: false,
    okType: 'primary',
    wrapClassName: 'diy-custom-modal'
  }),
  slots: Object as CustomSlotsType<{ default: any; footer?: any; title?: any }>,
  setup(props, { emit, slots }) {
    // 上下留出 header/footer 与窗口边距；内边距给到 16px，表单贴边问题在 141 个弹窗里统一解决
    const diyBodyStyle: CSSProperties = { maxHeight: 'calc(100vh - 200px)', overflowY: 'auto', padding: '16px 4px 4px' }
    if (props?.bodyStyle?.height) {
      // 如果指定了高，内部不做限制（外部可能要求全屏）
      delete diyBodyStyle.maxHeight
    }
    const bodyStyle: CSSProperties = {
      ...diyBodyStyle,
      ...props.bodyStyle
    }

    return {
      props,
      zIndex: increaseZIndex(),
      bodyStyle,
      emit,
      slots
    }
  }
})
</script>
<style lang="less">
.diy-custom-modal {
  .ant-modal-header {
    box-shadow: 0 1px 0 rgb(152 152 152 / 8%);
    padding-bottom: 8px;
    margin-bottom: 0;
  }
  .ant-modal-footer {
    box-shadow: 0 -1px 0 rgba(152 152 152 / 8%);
    margin-top: 0;
    padding-top: 8px;
  }
}
</style>
