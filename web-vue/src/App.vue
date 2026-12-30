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
  <a-config-provider
    :locale="antdLang"
    :theme="{
      algorithm: themeAlgorithm
      // token: {
      //   colorBgLayout: token.colorBgContainer
      // }
    }"
  >
    <!-- 主题变量层：把当前算法（亮/暗/紧凑）下的设计 token 写成 --jp-*，页面样式只允许引用 var(--jp-*)
         必须放在 a-config-provider 内部：useToken 只有在 provider 内才能拿到当前算法的 token -->
    <ThemeVarsProvider />
    <a-spin v-bind="globalLoadingProps">
      <router-view v-if="routerActivation" />
      <div v-if="pageloading" class="pageLoading"></div>
      <a-back-top />
    </a-spin>
  </a-config-provider>
</template>
<script lang="ts" setup>
import { theme } from 'ant-design-vue'
import { onMounted, onUnmounted } from 'vue'
import { SpinProps } from 'ant-design-vue/es/spin/Spin'
import { changeLang } from './i18n'
import { ThemeVarsProvider } from './utils/theme-vars'
import { useI18n } from 'vue-i18n'
import { Locale } from 'ant-design-vue/es/locale'
const routerActivation = ref(true)
const useGuideStore = guideStore()
const getGuideCache = useGuideStore.getGuideCache
const i18nHook = useI18n()
const t = i18nHook.t

const antdLang = ref<Locale>()

const nowLang = computed(() => {
  return useGuideStore.getLocale()
})

// const { useToken } = theme
// const { token } = useToken()
// console.log(token.value)
//console.log(theme)

// 监听系统主题模式
const onMatchMediaChange = (e: MediaQueryListEvent) => {
  useGuideStore.setSystemIsDark(e.matches)
}
const changeI18n = (lang: string) => {
  changeLang(lang).then((antdLoadLang) => {
    antdLang.value = antdLoadLang.default
  })
}
//console.log('app', new Date().getTime())
onMounted(() => {
  window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', onMatchMediaChange)
  changeI18n(nowLang.value)
})

onUnmounted(() => {
  window.matchMedia('(prefers-color-scheme: dark)').removeEventListener('change', onMatchMediaChange)
})

// https://www.antdv.com/docs/vue/customize-theme-cn
// theme.defaultAlgorithm
// theme.darkAlgorithm
// theme.compactAlgorithm
const themeAlgorithm = computed(() => {
  const algorithm: any = []
  if (getGuideCache.compactView) {
    algorithm.push(theme.compactAlgorithm)
  }
  const themeDiy = useGuideStore.getThemeView()
  if (themeDiy === 'light') {
    if (getGuideCache.compactView) {
      return algorithm
    }
    algorithm.push(theme.defaultAlgorithm)
  } else if (themeDiy === 'dark') {
    algorithm.push(theme.darkAlgorithm)
  }

  return algorithm
})

const pageloading = ref(true)
const pageLoadingTimeout = ref()

const useAppStore = appStore()

const pageLoadingStore = computed(() => {
  return useAppStore.loading
})
watch(pageLoadingStore, (newValue) => {
  //
  if (newValue === 2) {
    clearTimeout(pageLoadingTimeout.value)
    globalLoading(false)
    pageloading.value = false
  } else {
    pageLoadingTimeout.value = setTimeout(() => {
      pageloading.value = true
      globalLoading({
        spinning: true,
        tip: t('i18n_6ad02e7a1b')
      })
    }, 500)
  }
})
// 打包后无效
// useAppStore.$subscribe((mutation, state) => {
//   const events: any = mutation.events
//   if (events && events.key === 'loading') {
//     if (events.newValue === 2) {
//       clearTimeout(pageLoadingTimeout.value)
//       globalLoading(false)
//       pageloading.value = false
//     } else {
//       pageLoadingTimeout.value = setTimeout(() => {
//         pageloading.value = true
//         globalLoading({
//           spinning: true,
//           tip: '页面资源加载中....'
//         })
//       }, 500)
//     }
//   }
// })

const reload = () => {
  routerActivation.value = false
  nextTick(() => {
    // const menuStore = useMenuStore()
    // 刷新菜单
    // menuStore.restLoadSystemMenus()
    routerActivation.value = true
  })
}

const globalLoadingProps = ref<SpinProps>({
  spinning: false,
  tip: t('i18n_26b5bd4947'),
  size: 'large',
  delay: 500,
  wrapperClassName: ''
})

/**
 * 全局 loading
 * @param props 参数
 */
const globalLoading = (props: boolean | string | SpinProps) => {
  let newProps: any = {}
  if (typeof props === 'boolean') {
    newProps = { spinning: props }
  } else if (typeof props === 'string') {
    newProps = { tip: props }
  } else if (Object.prototype.toString.call(props) === '[object Object]') {
    newProps = props
  } else {
    console.error('不支持的类型', props, Object.prototype.toString.call(props))
  }
  // 避免无法弹窗
  newProps.wrapperClassName = newProps.spinning ? 'globalLoading' : ''
  globalLoadingProps.value = { ...globalLoadingProps.value, ...newProps }
}

provide('reload', reload)
provide('globalLoading', globalLoading)
</script>
<style lang="less">
/*
 * 字体栈：此前只有 Avenir/Helvetica/Arial 三个西文字体，中文会落到系统默认（Windows 常见宋体回退），
 * 同一套界面在不同机器上字重/字宽不一致。这里补齐主流中文无衬线字体，顺序按 Windows → macOS/iOS → Android/Linux。
 */
#app {
  /* 兜底正文色：暗色主题下未被 antd 覆盖到的文本也不会是纯黑 */
  color: var(--jp-color-text);
  font-family:
    Avenir,
    -apple-system,
    BlinkMacSystemFont,
    'Segoe UI',
    'PingFang SC',
    'Hiragino Sans GB',
    'Microsoft YaHei',
    'Noto Sans SC',
    Helvetica,
    Arial,
    sans-serif;
  -webkit-font-smoothing: antialiased;
  -moz-osx-font-smoothing: grayscale;
  // color: #2c3e50;
  margin: 0;
  padding: 0;
}

.globalLoading {
  z-index: 99999;
  // background-color: #1f1f1f;
  // background-color: rgba(0, 0, 0, 0.7);
  background-color: rgba(140, 140, 140, 0.2);
  opacity: 0.8;
  height: 100vh;
}
</style>
<style scoped>
.pageLoading {
  position: absolute;
  display: flex;
  justify-content: center;
  align-items: center;
  flex-direction: column;
  min-height: 100vh;
  height: 100%;
  flex: 1;
}
</style>
