/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */

/**
 * 主题色读取工具（JS 侧）。
 *
 * 为什么需要它：CSS 变量只能被 CSS 消费，像 ECharts 的渐变 stop、canvas 绘制、SVG 的
 * `stroke` 属性这类「必须给具体色值」的场景无法直接写 `var(--jp-color-success)`。
 * 这些场景统一从这里取值，不要退回写死 `#87d068` / `#108ee9` 这类旧版调色板：
 * 主题切换后再次调用即可拿到新值（变量由 `utils/theme-vars.ts` 写到 `:root`）。
 *
 * 用法：`themeColor('color-success', '#52c41a')`（fallback 仅用于首帧变量尚未写入时）。
 */
export function themeColor(name: string, fallback = ''): string {
  if (typeof document === 'undefined') {
    return fallback
  }
  const value = getComputedStyle(document.documentElement).getPropertyValue('--jp-' + name)
  return (value || '').trim() || fallback
}

/** 语义色快捷方式（业务里读得最多的几个） */
export const themeColors = {
  primary: (fallback = '#1677ff') => themeColor('color-primary', fallback),
  success: (fallback = '#52c41a') => themeColor('color-success', fallback),
  warning: (fallback = '#faad14') => themeColor('color-warning', fallback),
  error: (fallback = '#ff4d4f') => themeColor('color-error', fallback),
  text: (fallback = 'rgba(0, 0, 0, 0.88)') => themeColor('color-text', fallback),
  textSecondary: (fallback = 'rgba(0, 0, 0, 0.65)') => themeColor('color-text-secondary', fallback)
}
