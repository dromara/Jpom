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
  <CustomDrawer v-if="open" destroy-on-close placement="right" width="82vw" :open="open" @close="handleClose">
    <template #title>{{ $t('i18n_cfb22eb32a') }}</template>
    <div class="history-toolbar">
      <a-select
        v-model:value="targetKey"
        allow-clear
        :placeholder="$t('i18n_2f1e64626c')"
        class="history-select"
        @change="handleFilterChange"
      >
        <a-select-option v-for="item in targetOptions" :key="item.value" :value="item.value">
          {{ item.label }}
        </a-select-option>
      </a-select>
      <a-radio-group v-model:value="hours" @change="handleFilterChange">
        <a-radio-button :value="6">6h</a-radio-button>
        <a-radio-button :value="24">24h</a-radio-button>
        <a-radio-button :value="168">7d</a-radio-button>
      </a-radio-group>
      <a-button @click="loadData">{{ $t('i18n_694fc5efa9') }}</a-button>
    </div>
    <a-spin :spinning="chartLoading">
      <div v-show="showChart" id="monitor-check-chart" class="history-chart"></div>
      <a-empty
        v-if="!chartLoading && !showChart"
        :image="Empty.PRESENTED_IMAGE_SIMPLE"
        :description="$t('i18n_e259157a40')"
      />
    </a-spin>
    <a-table
      class="history-table"
      :columns="logColumns"
      :data-source="logList"
      :loading="logLoading"
      :pagination="logPagination"
      size="small"
      bordered
      :scroll="{ x: 'max-content' }"
      row-key="id"
      @change="handleTableChange"
    >
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'status'">
          <a-tag :color="record.status ? 'success' : 'error'">
            {{ record.status ? $t('i18n_fd6e80f1e0') : $t('i18n_c195df6308') }}
          </a-tag>
        </template>
      </template>
    </a-table>
  </CustomDrawer>
</template>
<script>
import { Empty } from 'ant-design-vue'
import { mapState } from 'pinia'
import { useGuideStore } from '@/stores/guide'
import { getMonitorCheckChart, getMonitorCheckLog } from '@/api/monitor'
import { drawChart } from '@/api/node-stat'
import { COMPUTED_PAGINATION, PAGE_DEFAULT_LIST_QUERY, parseTime } from '@/utils/const'

// 曲线可用的指标字段（按记录 metrics 中实际出现的字段绘图）
const METRIC_FIELDS = [
  { key: 'responseMs', nameKey: 'i18n_be7f1aa3bb' },
  { key: 'daysLeft', nameKey: 'i18n_927babb316' },
  { key: 'connectMs', nameKey: 'i18n_a870bc9b68' },
  { key: 'cpu', nameKey: 'i18n_4e6cbf101b' },
  { key: 'memory', nameKey: 'i18n_78262b5977' },
  { key: 'disk', nameKey: 'i18n_df96922101' }
]

export default {
  name: 'MonitorHistory',
  props: {
    open: { type: Boolean, default: false },
    monitorId: { type: String, default: '' },
    monitorType: { type: String, default: 'project' },
    targets: { type: Array, default: () => [] }
  },
  emits: ['close'],
  data() {
    return {
      Empty,
      targetKey: undefined,
      targetOptions: (this.targets || []).slice(),
      hours: 24,
      chartData: [],
      chartLoading: false,
      chartInstance: null,
      lastChartTheme: '',
      unwatchTheme: null,
      logList: [],
      logLoading: false,
      logQuery: Object.assign({}, PAGE_DEFAULT_LIST_QUERY),
      logColumns: [
        {
          title: this.$t('i18n_44c4227175'),
          dataIndex: 'checkTime',
          width: 180,
          customRender: ({ text }) => {
            return text ? parseTime(text) : ''
          }
        },
        {
          title: this.$t('i18n_3fea7ca76c'),
          dataIndex: 'status',
          width: 100,
          align: 'center'
        },
        {
          title: this.$t('i18n_3ae14696f8'),
          dataIndex: 'summary',
          ellipsis: true
        }
      ]
    }
  },
  computed: {
    ...mapState(useGuideStore, ['getThemeView']),
    logPagination() {
      return COMPUTED_PAGINATION(this.logQuery)
    },
    hasChartSeries() {
      return this.chartData.some((item) => {
        const metrics = this.parseMetrics(item.metrics)
        return METRIC_FIELDS.some((field) => {
          const value = metrics[field.key]
          return value !== undefined && value !== null && value !== '' && !Number.isNaN(Number(value))
        })
      })
    },
    showChart() {
      return this.chartData.length > 0 && this.hasChartSeries
    }
  },
  mounted() {
    this.lastChartTheme = this.getThemeView()
    this.loadData()
    window.addEventListener('resize', this.handleResize)
    // 亮/暗主题切换后重建图表（echarts 的 theme 只在 init 时生效）
    this.unwatchTheme = useGuideStore().$subscribe(() => {
      const nextTheme = this.getThemeView()
      if (nextTheme === this.lastChartTheme) {
        return
      }
      this.lastChartTheme = nextTheme
      this.$nextTick(() => this.renderChart())
    })
  },
  unmounted() {
    window.removeEventListener('resize', this.handleResize)
    this.unwatchTheme && this.unwatchTheme()
    this.disposeChart()
  },
  methods: {
    handleClose() {
      this.$emit('close')
    },
    parseMetrics(metrics) {
      if (!metrics) {
        return {}
      }
      try {
        const obj = typeof metrics === 'string' ? JSON.parse(metrics) : metrics
        return obj && typeof obj === 'object' ? obj : {}
      } catch (e) {
        return {}
      }
    },
    mergeTargetOptions(records) {
      ;(records || []).forEach((item) => {
        if (!item.targetKey) {
          return
        }
        const exists = this.targetOptions.some((option) => option.value === item.targetKey)
        if (!exists) {
          this.targetOptions.push({ value: item.targetKey, label: item.targetName || item.targetKey })
        }
      })
    },
    loadData() {
      this.loadChart()
      this.logQuery.page = 1
      this.loadLog()
    },
    handleFilterChange() {
      this.logQuery.page = 1
      this.loadData()
    },
    loadChart() {
      this.chartLoading = true
      const params = { monitorId: this.monitorId, hours: this.hours }
      if (this.targetKey) {
        params.targetKey = this.targetKey
      }
      getMonitorCheckChart(params)
        .then((res) => {
          if (res.code === 200) {
            this.chartData = Array.isArray(res.data) ? res.data : []
            this.mergeTargetOptions(this.chartData)
            this.$nextTick(() => this.renderChart())
          } else {
            this.chartData = []
          }
        })
        .catch(() => {
          this.chartData = []
        })
        .finally(() => {
          this.chartLoading = false
        })
    },
    loadLog() {
      this.logLoading = true
      const now = Date.now()
      const params = {
        page: this.logQuery.page,
        limit: this.logQuery.limit,
        monitorId: this.monitorId,
        monitorType: this.monitorType,
        startTime: now - this.hours * 60 * 60 * 1000,
        endTime: now
      }
      if (this.targetKey) {
        params.targetKey = this.targetKey
      }
      getMonitorCheckLog(params)
        .then((res) => {
          if (res.code === 200) {
            this.logList = (res.data && res.data.result) || []
            this.logQuery.total = (res.data && res.data.total) || 0
          }
        })
        .finally(() => {
          this.logLoading = false
        })
    },
    handleTableChange(pagination) {
      this.logQuery.page = pagination.current
      this.logQuery.limit = pagination.pageSize
      this.loadLog()
    },
    buildChartOption(data) {
      const metricsList = data.map((item) => this.parseMetrics(item.metrics))
      const scales = data.map((item) => (item.checkTime ? parseTime(item.checkTime) : ''))
      const series = []
      METRIC_FIELDS.forEach((field) => {
        const values = metricsList.map((metrics) => {
          const value = metrics[field.key]
          if (value === undefined || value === null || value === '') {
            return null
          }
          const num = Number(value)
          return Number.isNaN(num) ? null : num
        })
        if (values.some((value) => value !== null)) {
          series.push({
            name: this.$t(field.nameKey),
            type: 'line',
            data: values,
            showSymbol: false,
            smooth: true,
            connectNulls: true
          })
        }
      })
      return {
        tooltip: { trigger: 'axis' },
        legend: { data: series.map((item) => item.name), top: 0, left: 'center', type: 'scroll' },
        // 图例固定在顶部一行，grid 预留 40px，避免图例与曲线/坐标区重叠
        grid: { left: '1%', right: '2%', top: 40, bottom: '1%', containLabel: true },
        xAxis: { type: 'category', boundaryGap: false, data: scales },
        yAxis: { type: 'value' },
        series
      }
    },
    renderChart() {
      if (!this.showChart) {
        this.disposeChart()
        return
      }
      this.chartInstance = drawChart(
        this.chartData,
        'monitor-check-chart',
        (data) => this.buildChartOption(data),
        this.getThemeView()
      )
    },
    disposeChart() {
      if (this.chartInstance) {
        this.chartInstance.dispose()
        this.chartInstance = null
      }
    },
    handleResize() {
      this.chartInstance && this.chartInstance.resize()
    }
  }
}
</script>
<style scoped>
.history-toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
  margin-bottom: 12px;
}
.history-select {
  width: 260px;
}
.history-chart {
  height: 320px;
  margin-bottom: 12px;
}
.history-table {
  margin-top: 12px;
}
</style>
