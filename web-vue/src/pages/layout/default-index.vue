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
  <a-layout id="app-layout">
    <!-- 侧栏：单层即可。此前外面还套了一层同参数 a-layout-sider，既产生双层 flex 容器，
         也让「固定定位 + 100vw 计算宽度」的补丁越补越乱 -->
    <a-layout-sider v-model:collapsed="collapsed" class="sider" :theme="menuTheme" :trigger="null" collapsible>
      <div class="sider-content">
        <a-tooltip placement="right">
          <template #title>
            {{ subTitle }}
            <div>&nbsp;</div>
            <div>{{ $t('i18n_7548ea6316') }}</div>
          </template>
          <div
            class="logo text-overflow-hidden"
            :class="{ 'logo--on-light': isLightSidebar }"
            @click="changeCollapsed()"
          >
            <img :src="logoUrl || defaultLogo" alt="logo" />
            {{ !collapsed ? subTitle : '' }}
          </div>
        </a-tooltip>
        <div class="sider-menu">
          <side-menu :mode="mode" :theme="menuTheme" />
        </div>
      </div>
    </a-layout-sider>
    <!-- 侧栏是 fixed 定位（脱离文档流），主区用 margin-left 让位；不再用 100vw - 200px 硬算宽度 -->
    <a-layout class="app-main" :style="{ marginLeft: collapsed ? '80px' : '200px' }">
      <div class="app-header">
        <a-space direction="vertical" class="app-header__inner">
          <a-alert
            v-if="systemNotificationData && systemNotificationData.enabled"
            :type="systemNotificationData.level || 'info'"
            :closable="systemNotificationData.closable"
            banner
            :after-close="notificationAfterClose"
          >
            <template #message> <div v-html="systemNotificationData.title"></div> </template>
            <template #description> <div v-html="systemNotificationData.content"></div> </template>
          </a-alert>
          <content-tab :mode="mode" />
        </a-space>
      </div>
      <a-layout-content class="layout-content">
        <router-view v-slot="{ Component, route }">
          <keep-alive :include="menuTabKeyList">
            <component
              :is="wrap(String(route.name), Component)"
              v-if="menuTabKeyList.length"
              :key="String(route.name)"
            />
          </keep-alive>
        </router-view>
      </a-layout-content>
      <a-layout-footer v-show="false" style="text-align: center">
        Jpom ©2019-{{ new Date().getFullYear() }} Of Him Code Technology Studio
      </a-layout-footer>
    </a-layout>
  </a-layout>
</template>
<script lang="ts" setup>
import SideMenu from './side-menu.vue'
// import UserHeader from "./user-header";
import ContentTab from './content-tab.vue'
import { checkSystem, loadingLogo } from '@/api/install'
import defaultLogo from '@/assets/images/jpom.svg'
import { useAllMenuStore } from '@/stores/menu2'
import { UserNotificationType, systemNotification } from '@/api/user/user-notification'
// import { SpaceSize } from 'ant-design-vue/es/space'
import { useI18n } from 'vue-i18n'
const { t: $t } = useI18n()
defineProps({
  mode: {
    type: String,
    required: true
  }
})
const useUserStore2 = userStore()
// 页面缓存对象
const wrapperMap = shallowRef(new Map())
// 组件套壳，动态添加name属性
const wrap = (name: string, component: any) => {
  let wrapper
  const wrapperName = name
  if (wrapperMap.value.has(wrapperName)) {
    wrapper = wrapperMap.value.get(wrapperName)
  } else {
    //包裹组件
    wrapper = {
      name: wrapperName,
      render() {
        return h('div', component)
      }
    }
    wrapperMap.value.set(wrapperName, wrapper)
  }
  return h(wrapper)
}
const menuStore = useAllMenuStore()
// 获取两个菜单中的tab key
const menuTabKeyList = computed(() => {
  return [...menuStore.normal_tabList, ...menuStore.management_tabList].map((item: { key: string }) => item.key)
})
// 监听menuTabKeyList变化
watch(
  menuTabKeyList,
  (newKeys, oldKeys) => {
    if (!useUserStore2.getToken()) {
      // 登录登录会触发 tab 变化，这里不改变路由缓存。避免重新加载路由触发请求接口
      // 已经由 v-if="menuTabKeyList.length" 实现
      // return
    } // 获取已被删除的key
    oldKeys
      ?.filter((key) => {
        return !newKeys.includes(key)
      })
      .forEach((key) => {
        // 删除缓存
        wrapperMap.value.delete(key)
      })
  },
  {
    immediate: true
  }
)

const collapsed = ref(false)
const subTitle = ref($t('i18n_03d9de2834'))
const logoUrl = ref('')

const _appStore = appStore()
const _guideStore = guideStore()
onMounted(() => {
  checkSystemHannder()

  collapsed.value = _appStore.getCollapsed
})

const router = useRouter()
// const route = useRoute()

const menuTheme = computed(() => {
  return _guideStore.getMenuThemeView()
})

// 侧栏浅色 + 浅色主题时 logo 用正文色，其余情况用白色（深色侧栏上必须白字）
const isLightSidebar = computed(() => {
  return menuTheme.value === 'light' && _guideStore.getThemeView() === 'light'
})
const jpomWindow_ = jpomWindow()

const systemNotificationData = ref<UserNotificationType>({})
// 检查是否需要初始化
const checkSystemHannder = () => {
  checkSystem().then((res) => {
    if (res.data) {
      jpomWindow_.routerBase = res.data.routerBase || ''
      if (res.data.subTitle) {
        subTitle.value = res.data.subTitle
      }

      // 禁用导航
      _guideStore.commitGuide({
        disabledGuide: res.data.disabledGuide ? true : false,
        extendPlugins: res.data.extendPlugins as string[]
      })

      $notification.config({
        placement: res.data.notificationPlacement ? res.data.notificationPlacement : 'topRight'
      })
    }
    if (res.code !== 200) {
      $notification.warn({
        message: res.msg
      })
    }
    if (res.code === 999) {
      router.push('/prohibit-access')
    } else if (res.code === 222) {
      router.push('/install')
    } else {
      // 加载公告信息
      systemNotification().then((res) => {
        if (res.code === 200) {
          systemNotificationData.value = res.data || {}
        }
      })
    }
  })

  loadingLogo().then((res) => {
    logoUrl.value = res.data || ''
  })
}

// const headerNotificationSize = ref<SpaceSize>('small')

const notificationAfterClose = () => {
  systemNotificationData.value = { ...systemNotificationData.value, enabled: false }
}

const changeCollapsed = () => {
  collapsed.value = !collapsed.value

  _appStore.collapsed(collapsed.value)
}
</script>
<style lang="less" scoped>
#app-layout {
  min-height: 100vh;
}

// #app-layout .icon-btn {
//   float: left;
//   font-size: 18px;
//   line-height: 64px;
//   padding: 0 160px;
//   cursor: pointer;
//   transition: color 0.3s;
// }
// #app-layout .trigger:hover {
//   color: #1890ff;
// }
#app-layout .logo {
  flex-shrink: 0;
  width: 100%;
  cursor: pointer;
  height: 32px;
  margin: 20px 0 12px;
  font-size: 20px;

  font-weight: bold;
  overflow: hidden;
  padding: 0 16px;
  text-align: center;
  /* 深色侧栏上必须白字；浅色侧栏 + 浅色主题时跟随正文色（原来写死 #000/#fff，换主色或自定义主题不跟随） */
  color: #fff;
}
#app-layout .logo--on-light {
  color: var(--jp-color-text, rgba(0, 0, 0, 0.88));
}
#app-layout .logo img {
  height: 26px;
  vertical-align: sub;
}

/* 主区不再用 100vw 计算宽度：侧栏 fixed 后靠 margin-left 让位，宽度交给 flex */
.app-main {
  flex: 1 1 auto;
  min-width: 0;
  width: auto;
}

.app-header {
  display: flex;
  /* 背景跟随主题 token（暗色下是 #141414，亮色下是容器色），不再写死 */
  background: var(--jp-color-bg-container);
  padding: 10px 10px 0;
  height: auto;
  position: sticky;
  top: 0;
  z-index: 10;
  box-shadow: 0 1px 0 var(--jp-color-split, rgba(5, 5, 5, 0.06));
}

.app-header__inner {
  width: 100%;
  min-width: 0;
}

.sider {
  border-inline-end: 1px solid var(--jp-color-split, rgba(5, 5, 5, 0.06));
  position: fixed;
  left: 0;
  top: 0;
  bottom: 0;
  z-index: 20;
}
.sider-content {
  display: flex;
  flex-direction: column;
  height: 100vh;
}
.sider-menu {
  flex: 1;
  overflow-y: auto;
}
.layout-content {
  /* 背景与头部一致，页面里不再出现「白色内容区 + 深色头部」的断层 */
  background: var(--jp-color-bg-container);
  overflow-x: auto;
  padding: 10px;
  /* margin: 15px; */
  min-width: 0;
}
/*
.sider-scroll {
  min-height: 100vh;
  overflow-y: auto;
}

.sider-full-screen {
  height: 100vh;
  overflow-y: scroll;
}

.layout-content-scroll {
  overflow-y: auto;
}

.layout-content-full-screen {
  height: calc(100vh - 120px);
  overflow-y: scroll;
} */
</style>
<style>
/* .layout-content { */
/* margin: 0; */
/* padding: 15px 15px 0; */
/* background: #fff; */
/* min-height: 280px; */
/* } */

/* .drawer-layout-content { */
/* min-height: calc(100vh - 85px); */
/* overflow-y: auto; */
/* } */
</style>
