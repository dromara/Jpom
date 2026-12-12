/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */

import { t } from '@/i18n'
import axios from './config'
import { parseTime, formatPercent2, renderSize, formatDuration } from '@/utils/const'
import { themeColors } from '@/utils/theme-color'
import * as echarts from 'echarts/core'
import { GridComponent, TitleComponent, LegendComponent, TooltipComponent, DataZoomComponent } from 'echarts/components'
import { LineChart } from 'echarts/charts'
import { UniversalTransition, LegacyGridContainLabel } from 'echarts/features'
import { CanvasRenderer } from 'echarts/renderers'
echarts.use([
  GridComponent,
  LineChart,
  CanvasRenderer,
  UniversalTransition,
  // echarts 6 起 grid.containLabel 迁到可选特性，未注册时控制台会告警且边距语义变化
  LegacyGridContainLabel,
  TitleComponent,
  LegendComponent,
  TooltipComponent,
  DataZoomComponent
])

// 获取机器信息
export function machineInfo(params) {
  return axios({
    url: '/node/machine-info',
    method: 'get',
    params: params,
    headers: {
      loading: 'no'
    }
  })
}

// 机器文件系统
export function machineDiskInfo(params) {
  return axios({
    url: '/node/disk-info',
    method: 'get',
    params,
    headers: {
      loading: 'no'
    }
  })
}

// 机器硬件硬盘
export function machineHwDiskInfo(params) {
  return axios({
    url: '/node/hw-disk-info',
    method: 'get',
    params,
    headers: {
      loading: 'no'
    }
  })
}

const defaultData = {
  title: {
    // text: "系统 Top 监控",
  },
  tooltip: {
    trigger: 'axis'
  },
  legend: {
    // data: legends,
  },
  // 调色板在 drawChart 里按主题注入（chartPalette()），这里不写死色值
  grid: {
    left: '1%',
    right: '2%',
    bottom: '1%',
    containLabel: true
  },
  xAxis: {
    type: 'category',
    boundaryGap: false
    // data: scales,
  },
  calculable: true,
  // yAxis: {
  //   type: "value",
  //   axisLabel: {
  //     // 设置y轴数值为%
  //     formatter: "{value} %",
  //   },
  //   max: 100,
  // },
  dataZoom: [{ type: 'inside' }, { type: 'slider' }]
  // series: series,
}

/**
 * 节点系统统计
 * @param { JSON } data
 * @returns
 */
export function generateNodeTopChart(data) {
  const cpuItem = {
    name: t('i18n_7f5bcd975b'),
    type: 'line',
    data: [],
    showSymbol: false,
    // 设置折线为曲线
    smooth: true
  }
  const diskItem = {
    name: t('i18n_f5d14ee3f8'),
    type: 'line',
    data: [],
    showSymbol: false,
    smooth: true
  }
  const memoryItem = {
    name: t('i18n_883848dd37'),
    type: 'line',
    data: [],
    showSymbol: false,
    smooth: true
  }
  const virtualMemory = {
    name: t('i18n_07a03567aa'),
    type: 'line',
    data: [],
    showSymbol: false,
    smooth: true
  }
  const swapMemory = {
    name: t('i18n_0895c740a6'),
    type: 'line',
    data: [],
    showSymbol: false,
    smooth: true
  }
  const scales = []
  for (let i = data.length - 1; i >= 0; i--) {
    const item = data[i]
    cpuItem.data.push(parseFloat(item.occupyCpu))
    diskItem.data.push(parseFloat(item.occupyDisk))
    memoryItem.data.push(parseFloat(item.occupyMemory))
    swapMemory.data.push(parseFloat(item.occupySwapMemory || -0.1))
    virtualMemory.data.push(parseFloat(item.occupyVirtualMemory || -0.1))

    scales.push(parseTime(item.monitorTime))
  }
  //swapMemory, virtualMemory
  const series = [cpuItem, memoryItem, diskItem]
  if (
    swapMemory.data.filter((item) => {
      return item !== -0.1
    }).length
  ) {
    series.push(swapMemory)
  }
  if (
    virtualMemory.data.filter((item) => {
      return item !== -0.1
    }).length
  ) {
    series.push(virtualMemory)
  }
  let maxVlaue = 0
  const legends = series.map((data) => {
    const itemMax = Math.max(...data.data)
    maxVlaue = Math.max(itemMax, maxVlaue)
    return data.name
  })

  // 指定图表的配置项和数据
  return Object.assign({}, defaultData, {
    legend: {
      data: legends
    },
    xAxis: {
      data: scales
    },
    yAxis: {
      type: 'value',
      axisLabel: {
        // 设置y轴数值为%
        formatter: '{value} %'
      },
      max: maxVlaue
    },
    tooltip: {
      trigger: 'axis',
      show: true,
      formatter: function (params) {
        let html = params[0].name + '<br>'
        for (let i = 0; i < params.length; i++) {
          html += params[i].marker + params[i].seriesName + ':' + formatPercent2(params[i].value) + '<br>'
        }
        return html
      }
    },
    series: series
  })
}

/**
 * 节点网络统计
 * @param { JSON } data
 * @returns
 */
export function generateNodeNetChart(data) {
  const rxItem = {
    name: t('i18n_15e9238b79'),
    type: 'line',
    data: [],
    showSymbol: false,
    // 设置折线为曲线
    smooth: true
  }
  const txItem = {
    name: t('i18n_1535fcfa4c'),
    type: 'line',
    data: [],
    showSymbol: false,
    smooth: true
  }
  const scales = []
  for (let i = data.length - 1; i >= 0; i--) {
    const item = data[i]
    txItem.data.push(item.netTxBytes)
    rxItem.data.push(item.netRxBytes)

    scales.push(parseTime(item.monitorTime))
  }

  const series = [rxItem, txItem]

  const legends = series.map((data) => {
    return data.name
  })

  // 指定图表的配置项和数据
  return Object.assign({}, defaultData, {
    legend: {
      data: legends
    },
    xAxis: {
      data: scales
    },
    yAxis: {
      type: 'value',
      axisLabel: {
        // 设置y轴数值为 bit/s
        // formatter: "{value} bit/s",
        formatter: (value) => {
          return renderSize(value)
        }
      }
    },
    tooltip: {
      trigger: 'axis',
      show: true,
      formatter: function (params) {
        let html = params[0].name + '<br>'
        for (let i = 0; i < params.length; i++) {
          html += params[i].marker + params[i].seriesName + ':' + renderSize(params[i].value) + '/s <br>'
        }
        return html
      }
    },
    series: series
  })
}

/**
 * 节点网络延迟
 * @param { JSON } data
 * @returns
 */
export function generateNodeNetworkTimeChart(data) {
  const dataArray = {
    name: t('i18n_204222d167'),
    type: 'line',
    data: [],
    showSymbol: false,
    // 设置折线为曲线
    smooth: true
  }
  const scales = []
  for (let i = data.length - 1; i >= 0; i--) {
    const item = data[i]
    dataArray.data.push(parseFloat(item.networkDelay))
    scales.push(parseTime(item.monitorTime))
  }

  const series = [dataArray]

  const legends = series.map((data) => {
    return data.name
  })
  // 指定图表的配置项和数据
  return Object.assign({}, defaultData, {
    legend: {
      data: legends
    },
    xAxis: {
      data: scales
    },
    yAxis: {
      type: 'value',
      axisLabel: {
        // formatter: "{value} ms",
        formatter: (value) => {
          return formatDuration(value)
        }
      }
    },
    tooltip: {
      trigger: 'axis',
      show: true,
      formatter: function (params) {
        let html = params[0].name + '<br>'
        for (let i = 0; i < params.length; i++) {
          html += params[i].marker + params[i].seriesName + ':' + formatDuration(params[i].value) + ' <br>'
        }
        return html
      }
    },
    series: series
  })
}

/**
 *
 * @param {*} data
 * @param {String} domId
 * @returns
 */
/** 记录每个图表实例初始化时用的主题，用于主题切换后重建（echarts 的 theme 只在 init 时生效） */
const chartThemeMap = new WeakMap<object, string>()

/**
 * 图表调色板：前四种取主题语义色（主色/成功/警告/错误），其余用中性色保证多序列可区分。
 * ECharts 走 canvas 渲染，不认 CSS 变量，所以必须在绘制时读一次 `--jp-*`。
 */
export function chartPalette(): string[] {
  return [
    themeColors.primary(),
    themeColors.success(),
    themeColors.warning(),
    themeColors.error(),
    '#73c0de',
    '#3ba272',
    '#fc8452',
    '#9a60b4',
    '#ea7ccc'
  ]
}

export function drawChart(data, domId, parseFn, theme) {
  const historyChartDom = document.getElementById(domId)
  if (!historyChartDom) {
    // console.error('dom 节点不存在', domId)
    return
  }
  const option = parseFn(data)
  // 调色板随主题走（亮/暗切换后重建实例时会重新取色）
  option.color = chartPalette()
  let myChart = echarts.getInstanceByDom(historyChartDom)
  // 主题（亮/暗）切换后，旧的 echarts 实例仍是旧配色：先销毁再按新主题重建
  if (myChart && chartThemeMap.get(myChart) !== theme) {
    myChart.dispose()
    myChart = undefined
  }
  if (!myChart) {
    myChart = echarts.init(historyChartDom, theme)
    chartThemeMap.set(myChart, theme)
  }
  // notMerge：切换指标（CPU/磁盘/网络）时清掉上一次的 series，避免旧曲线叠在新图上
  myChart.setOption(option, true)
  return myChart
}

// export const status = {
//   1: "无法连接",
//   0: "正常",
//   2: "授权信息错误",
//   3: "状态码错误",
//   4: "关闭中",
// };

// 机器网络
export function machineNetworkInterfaces(params) {
  return axios({
    url: '/node/network-interfaces',
    method: 'get',
    params,
    headers: {
      loading: 'no'
    }
  })
}
