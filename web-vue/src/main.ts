/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
import '@/assets/style.less'
import '@/assets/reset.less'
import App from './App.vue'
import router from './router'
import '@/router/auth'
import i18n from './i18n'
import { changeLang, defaultLocale } from './i18n'
import { hasCapability, isSystemAdmin } from './utils/capability'

changeLang(defaultLocale).then(() => {
  //console.log('defaultLocale done', new Date().getTime())
  const pinia = createPinia()

  const app = createApp(App)

  app.use(router)
  app.use(pinia)
  app.use(i18n)
  // 能力判断入口：当前账号在当前工作空间是否具备执行权限（true / false / null 未知）
  app.config.globalProperties.$canExecute = () => hasCapability('EXECUTE')
  app.config.globalProperties.$isSystemAdmin = () => isSystemAdmin()

  app.mount('#app')
})
//console.log('app done', new Date().getTime())
