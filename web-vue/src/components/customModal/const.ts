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
 * 弹窗宽度档位（px）。
 *
 * 背景：141 个 `CustomModal` 调用点里出现过 50% / 60vw / 80vw / 600px / style.width 等 24 种写法，
 * 同一类表单在不同页面缩放窗口时宽度行为不一致。约定只保留三档：
 *  - SMALL  单字段确认、提示类
 *  - MEDIUM 常规编辑表单（默认值）
 *  - LARGE  多列 / 带表格 / 复杂配置
 * 新增弹窗请引用这三个常量，不要再写百分比或 vw。
 */
export const MODAL_WIDTH = {
  SMALL: 480,
  MEDIUM: 640,
  LARGE: 960
} as const;

/** 表单标签列宽（px）：固定宽度容器里统一 112px，窄屏由 adaptiveForm 切竖排 */
export const FORM_LABEL_FLEX = '112px'

/** 表单控件列在标签右侧占满剩余宽度 */
export const FORM_WRAPPER_FLEX = '1 1 0'
