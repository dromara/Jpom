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
    <!-- 数据表格 -->
    <CustomTable
      is-show-tools
      default-auto-refresh
      :auto-refresh-time="30"
      table-name="monitor-list"
      :active-page="activePage"
      :data-source="list"
      size="middle"
      :columns="columns"
      :pagination="pagination"
      bordered
      :scroll="{
        x: 'max-content'
      }"
      @change="changePage"
      @refresh="loadData"
    >
      <template #title>
        <FilterBar :loading="loading" @search="loadData" @reset="resetFilter">
          <a-input
            v-model:value="listQuery['%name%']"
            :placeholder="$t('i18n_f976e8fcf4')"
            class="search-input-item"
            @press-enter="loadData"
          />
          <a-select
            v-model:value="listQuery.monitorType"
            allow-clear
            :placeholder="$t('i18n_3f36ee12ca')"
            class="search-input-item"
          >
            <a-select-option v-for="item in monitorTypeOptions" :key="item.value" :value="item.value">
              {{ item.label }}
            </a-select-option>
          </a-select>
          <a-select
            v-model:value="listQuery.status"
            allow-clear
            :placeholder="$t('i18n_a4f5cae8d2')"
            class="search-input-item"
          >
            <a-select-option :value="1">{{ $t('i18n_cc42dd3170') }}</a-select-option>
            <a-select-option :value="0">{{ $t('i18n_b15d91274e') }}</a-select-option>
          </a-select>
          <a-select
            v-model:value="listQuery.autoRestart"
            allow-clear
            :placeholder="$t('i18n_75528c19c7')"
            class="search-input-item"
          >
            <a-select-option :value="1">{{ $t('i18n_0a60ac8f02') }}</a-select-option>
            <a-select-option :value="0">{{ $t('i18n_c9744f45e7') }}</a-select-option>
          </a-select>
          <a-select
            v-model:value="listQuery.alarm"
            allow-clear
            :placeholder="$t('i18n_db4470d98d')"
            class="search-input-item"
          >
            <a-select-option :value="1">{{ $t('i18n_11957d12e4') }}</a-select-option>
            <a-select-option :value="0">{{ $t('i18n_bb667fdb2a') }}</a-select-option>
          </a-select>
          <template #actions>
            <a-button type="primary" @click="handleAdd">{{ $t('i18n_66ab5e9f24') }}</a-button>
          </template>
        </FilterBar>
      </template>
      <template #tableBodyCell="{ column, text, record }">
        <template v-if="column.dataIndex === 'name'">
          <a-tooltip placement="topLeft" :title="text">
            <span>{{ text }}</span>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'monitorType'">
          <a-tag :color="monitorTypeColor(record.monitorType)">{{ monitorTypeLabel(record.monitorType) }}</a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'targets'">
          <a-tooltip placement="topLeft">
            <template #title>
              <div v-for="(line, index) in targetLines(record)" :key="index">{{ line }}</div>
            </template>
            <span>{{ targetSummaryText(record) }}</span>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'status'">
          <a-switch
            size="small"
            :checked="text"
            disabled
            :checked-children="$t('i18n_cc42dd3170')"
            :un-checked-children="$t('i18n_b15d91274e')"
          />
        </template>
        <template v-else-if="column.dataIndex === 'autoRestart'">
          <a-switch
            size="small"
            :checked="text"
            disabled
            :checked-children="$t('i18n_0a60ac8f02')"
            :un-checked-children="$t('i18n_c9744f45e7')"
          />
        </template>
        <template v-else-if="column.dataIndex === 'alarm'">
          <a-tag :color="text ? 'error' : 'success'">
            {{ text ? $t('i18n_11957d12e4') : $t('i18n_fd6e80f1e0') }}
          </a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'lastCheckTime'">
          <span v-if="text">{{ parseTime(text) }}</span>
          <span v-else>-</span>
        </template>
        <template v-else-if="column.dataIndex === 'lastCheckResult'">
          <a-tooltip placement="topLeft" :title="text">
            <span>{{ text || '-' }}</span>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'operation'">
          <a-space>
            <a-tooltip :title="editDisabledReason">
              <span>
                <a-button type="primary" size="small" :disabled="canEdit === false" @click="handleEdit(record)">{{
                  $t('i18n_95b351c862')
                }}</a-button>
              </span>
            </a-tooltip>
            <a-tooltip :title="testDisabledReason(record)">
              <span>
                <a-button
                  type="primary"
                  size="small"
                  :loading="testingId === record.id"
                  :disabled="!!testDisabledReason(record)"
                  @click="handleTestRecord(record)"
                >
                  {{ $t('i18n_86091b4b62') }}
                </a-button>
              </span>
            </a-tooltip>
            <a-button type="primary" size="small" @click="handleHistory(record)">{{
              $t('i18n_cfb22eb32a')
            }}</a-button>
            <a-tooltip :title="delDisabledReason">
              <span>
                <a-button type="primary" danger size="small" :disabled="canDel === false" @click="handleDelete(record)">{{
                  $t('i18n_2f4aaddde3')
                }}</a-button>
              </span>
            </a-tooltip>
          </a-space>
        </template>
      </template>
    </CustomTable>
    <!-- 编辑区 -->
    <CustomModal
      v-if="editMonitorVisible"
      v-model:open="editMonitorVisible"
      destroy-on-close
      :confirm-loading="confirmLoading"
      width="70%"
      :title="$t('i18n_ebc2a1956b')"
      :mask-closable="false"
      @ok="handleEditMonitorOk"
    >
      <adaptive-form
        :rules="rules"
        :model="temp"
        :label-width="112"
        :label-width-tight="96"
        :tight-width="560"
        :inline-min-width="360"
      >
        <a-form-item :label="$t('i18n_f976e8fcf4')" name="name">
          <a-input v-model:value="temp.name" :max-length="50" :placeholder="$t('i18n_f976e8fcf4')" />
        </a-form-item>

        <a-form-item
          :label="$t('i18n_3f36ee12ca')"
          name="monitorType"
          :help="temp.id ? undefined : $t('i18n_774ea52a34')"
        >
          <a-select v-model:value="temp.monitorType" :disabled="!!temp.id" @change="handleMonitorTypeChange">
            <a-select-option v-for="item in monitorTypeOptions" :key="item.value" :value="item.value">
              {{ item.label }}
            </a-select-option>
          </a-select>
        </a-form-item>

        <a-form-item
          :label="$t('i18n_a4f5cae8d2')"
          name="status"
        >
          <a-space size="large">
            <a-switch
              v-model:checked="temp.status"
              :checked-children="$t('i18n_8493205602')"
              :un-checked-children="$t('i18n_d58a55bcee')"
            />
          </a-space>
        </a-form-item>
        <a-form-item
          v-if="temp.monitorType === 'project'"
          :label="$t('i18n_75528c19c7')"
          name="autoRestart"
        >
          <a-switch
            v-model:checked="temp.autoRestart"
            :checked-children="$t('i18n_8493205602')"
            :un-checked-children="$t('i18n_d58a55bcee')"
          />
        </a-form-item>

        <a-form-item
          :label="$t('i18n_67e7f9e541')"
          name="execCron"
          :help="$canExecute() === false ? $t('i18n_64e45f7cc4') : undefined"
        >
          <a-space class="form-inline-field">
            <a-auto-complete
              v-model:value="temp.execCron"
              :placeholder="$t('i18n_5dff0d31d0')"
              :options="CRON_DATA_SOURCE"
              :disabled="$canExecute() === false"
            >
              <template #option="item"> {{ item.title }} {{ item.value }} </template>
            </a-auto-complete>
            <a-button
              v-if="$canExecute() === false && temp.execCron"
              size="small"
              @click="() => (temp.execCron = '')"
            >
              {{ $t('i18n_288f0c404c') }}
            </a-button>
          </a-space>
        </a-form-item>

        <!-- project 类型：沿用项目选择（原字段与交互保持不变） -->
        <a-form-item v-if="temp.monitorType === 'project'" :label="$t('i18n_0e55a594fd')" name="projects">
          <a-select
            v-model:value="projectKeys"
            option-label-prop="label"
            mode="multiple"
            :placeholder="$t('i18n_ac5f3bfa5b')"
            show-search
            :filter-option="
              (input, option) => {
                const children = option.children && option.children()
                return (
                  children &&
                  children[0].children &&
                  children[0].children.toLowerCase().indexOf(input.toLowerCase()) >= 0
                )
              }
            "
          >
            <a-select-opt-group
              v-for="nodeItem in nodeProjectGroupList"
              :key="nodeItem.node"
              :label="nodeMap[nodeItem.node] ? nodeMap[nodeItem.node].name : nodeItem.node"
            >
              <a-select-option
                v-for="project in nodeItem.projects"
                :key="project.id"
                :label="`${project.name} - ${project.runMode}`"
                :disabled="!noFileModes.includes(project.runMode)"
              >
                {{ `\u3010` }}{{ project.nodeName }}{{ `\u3011` }} {{ project.name }} -
                {{ project.runMode }}
              </a-select-option>
            </a-select-opt-group>
          </a-select>
        </a-form-item>

        <!-- 非 project 类型：按类型渲染多个目标行 -->
        <template v-if="temp.monitorType !== 'project'">
          <div class="monitor-target-toolbar">
            <span>{{ $t('i18n_95be9b54e4') }}</span>
            <a-button type="dashed" size="small" @click="addTarget">{{ $t('i18n_cbf87d062f') }}</a-button>
          </div>
          <a-card v-for="(target, index) in targets" :key="index" size="small" class="monitor-target-card">
            <template #title>{{ $t('i18n_73e82552c8') }} {{ index + 1 }}</template>
            <template #extra>
              <a-space>
                <a-tooltip :title="canEdit === false ? $t('i18n_5d44af69cf') : ''">
                  <span>
                    <a-button
                      size="small"
                      :loading="testingTargetIndex === index"
                      :disabled="canEdit === false"
                      @click="handleTestTargetRow(index)"
                    >
                      {{ $t('i18n_86091b4b62') }}
                    </a-button>
                  </span>
                </a-tooltip>
                <a-button size="small" danger :disabled="targets.length <= 1" @click="removeTarget(index)">
                  {{ $t('i18n_2f4aaddde3') }}
                </a-button>
              </a-space>
            </template>

            <template v-if="temp.monitorType === 'http'">
              <a-form-item :label="$t('i18n_0ae830fcef')">
                <a-input v-model:value="target.name" :placeholder="$t('i18n_0ae830fcef')" :max-length="50" />
              </a-form-item>
              <a-form-item :label="$t('i18n_e6b391a8d2')">
                <a-input v-model:value="target.url" placeholder="http://example.com" />
              </a-form-item>
              <a-form-item :label="$t('i18n_ec49329b38')">
                <a-select v-model:value="target.method" @change="handleMethodChange(target)">
                  <a-select-option value="GET">GET</a-select-option>
                  <a-select-option value="HEAD">HEAD</a-select-option>
                </a-select>
              </a-form-item>
              <a-form-item :label="$t('i18n_88cbfb5c27')" :help="$t('i18n_b3ea79a76e')">
                <a-input v-model:value="target.expectStatus" placeholder="200-399" />
              </a-form-item>
              <a-form-item :label="$t('i18n_cfb5f18c43')" :help="$t('i18n_42ee3d0a3a')">
                <a-input v-model:value="target.keyword" :disabled="target.method === 'HEAD'" />
              </a-form-item>
              <a-form-item :label="$t('i18n_d4dd9bb2c8')" :help="$t('i18n_b117a8c2fd')">
                <a-switch v-model:checked="target.keywordInverted" :disabled="target.method === 'HEAD'" />
              </a-form-item>
              <a-form-item :label="$t('i18n_56071a4fa6')" :help="$t('i18n_075b11fb11')">
                <a-input-number v-model:value="target.timeoutSeconds" :min="1" :max="60" style="width: 100%" />
              </a-form-item>
            </template>

            <template v-else-if="temp.monitorType === 'ssl'">
              <a-form-item :label="$t('i18n_0ae830fcef')">
                <a-input v-model:value="target.name" :placeholder="$t('i18n_0ae830fcef')" :max-length="50" />
              </a-form-item>
              <a-form-item :label="$t('i18n_652273694e')" :help="$t('i18n_699a1534e3')">
                <a-input v-model:value="target.host" placeholder="example.com" />
              </a-form-item>
              <a-form-item :label="$t('i18n_c76cfefe72')" :help="$t('i18n_560c66fca9')">
                <a-input-number v-model:value="target.port" :min="1" :max="65535" style="width: 100%" />
              </a-form-item>
              <a-form-item :label="$t('i18n_9c7a8264a4')" :help="`${$t('i18n_2d769f06db')} ${$t('i18n_c7129dacbd')}`">
                <a-input-number v-model:value="target.expireDays" :min="1" :max="365" style="width: 100%" />
              </a-form-item>
              <a-form-item :label="$t('i18n_56071a4fa6')" :help="$t('i18n_075b11fb11')">
                <a-input-number v-model:value="target.timeoutSeconds" :min="1" :max="60" style="width: 100%" />
              </a-form-item>
            </template>

            <template v-else-if="temp.monitorType === 'port'">
              <a-form-item :label="$t('i18n_0ae830fcef')">
                <a-input v-model:value="target.name" :placeholder="$t('i18n_0ae830fcef')" :max-length="50" />
              </a-form-item>
              <a-form-item :label="$t('i18n_652273694e')" :help="$t('i18n_699a1534e3')">
                <a-input v-model:value="target.host" placeholder="example.com" />
              </a-form-item>
              <a-form-item :label="$t('i18n_c76cfefe72')" :help="$t('i18n_560c66fca9')">
                <a-input-number v-model:value="target.port" :min="1" :max="65535" style="width: 100%" />
              </a-form-item>
              <a-form-item :label="$t('i18n_56071a4fa6')" :help="$t('i18n_075b11fb11')">
                <a-input-number v-model:value="target.timeoutSeconds" :min="1" :max="60" style="width: 100%" />
              </a-form-item>
            </template>

            <template v-else-if="temp.monitorType === 'node'">
              <a-form-item :label="$t('i18n_0ae830fcef')">
                <a-input v-model:value="target.name" :placeholder="$t('i18n_0ae830fcef')" :max-length="50" />
              </a-form-item>
              <a-form-item :label="$t('i18n_3bf3c0a8d6')">
                <a-select
                  v-model:value="target.nodeId"
                  :placeholder="$t('i18n_f8a613d247')"
                  show-search
                  option-filter-prop="label"
                >
                  <a-select-option v-for="node in nodeOptions" :key="node.value" :value="node.value">
                    {{ node.label }}
                  </a-select-option>
                </a-select>
              </a-form-item>
              <a-form-item :label="$t('i18n_87cea21ecf')" :help="$t('i18n_917a557ffa')">
                <a-input-number v-model:value="target.cpuThreshold" :min="0" :max="100" style="width: 100%" />
              </a-form-item>
              <a-form-item :label="$t('i18n_f312b97ca1')" :help="$t('i18n_917a557ffa')">
                <a-input-number v-model:value="target.memoryThreshold" :min="0" :max="100" style="width: 100%" />
              </a-form-item>
              <a-form-item :label="$t('i18n_04054531fd')" :help="$t('i18n_917a557ffa')">
                <a-input-number v-model:value="target.diskThreshold" :min="0" :max="100" style="width: 100%" />
              </a-form-item>
            </template>
          </a-card>
        </template>

        <a-form-item name="notifyUser" class="jpom-notify">
          <template #label>
            <a-tooltip>
              {{ $t('i18n_52409da520') }}
              <template #title> {{ $t('i18n_067eb0fa04') }} </template>
              <QuestionCircleOutlined v-show="!temp.id" />
            </a-tooltip>
          </template>
          <a-transfer
            :data-source="userList"
            :lazy="false"
            :titles="[$t('i18n_43d229617a'), $t('i18n_f08afd1f82')]"
            show-search
            :list-style="{
              width: '18vw'
            }"
            :filter-option="filterOption"
            :target-keys="targetKeys"
            @change="handleChange"
          >
            <template #render="item">
              <template v-if="item.disabled">
                <a-tooltip :title="$t('i18n_44876fc0e7')">
                  <WarningTwoTone />
                  {{ item.name }}
                </a-tooltip>
              </template>
              <template v-else>
                <a-tooltip :title="item.name"> {{ item.name }}</a-tooltip>
              </template>
            </template>
          </a-transfer>
        </a-form-item>
        <a-form-item name="webhook">
          <template #label>
            <a-tooltip>
              WebHooks
              <template #title>
                <ul>
                  <li>{{ $t('i18n_74dd7594fc') }}</li>
                  <li>{{ $t('i18n_d1f56b0a7e') }}</li>
                  <li>
                    runStatus {{ $t('i18n_808c18d2bb') }}({{ $t('i18n_ad9788b17d') }}),false
                    {{ $t('i18n_22e4da4998') }}({{ $t('i18n_2b52fa609c') }})
                  </li>
                </ul>
              </template>
              <QuestionCircleOutlined v-show="!temp.id" />
            </a-tooltip>
          </template>
          <a-input v-model:value="temp.webhook" :placeholder="$t('i18n_77373db7d8')" />
        </a-form-item>
        <a-form-item name="useLanguage">
          <template #label>{{ $t('i18n_0b6811e5b1') }}</template>
          <a-select v-model:value="temp.useLanguage" :placeholder="$t('i18n_9e0c797c04')">
            <a-select-option v-for="item in supportLang" :key="item.value" :value="item.value">
              {{ item.label }}
            </a-select-option>
          </a-select>
        </a-form-item>
        <a-form-item name="silenceTime">
          <template #label>
            <a-tooltip
              >{{ $t('i18n_2b696d1fec') }}<QuestionCircleOutlined v-show="!temp.id" />
              <template #title>{{ $t('i18n_7a28e9cd4a') }}</template>
            </a-tooltip>
          </template>

          <a-input-number v-model:value="temp.silenceTime" :placeholder="$t('i18n_5ae4a8f177')" style="width: 100%">
            <template #addonAfter>
              <a-select v-model:value="temp.silenceUnit" style="width: 100px" :placeholder="$t('i18n_1a2c905e87')">
                <a-select-option value="DAYS">{{ $t('i18n_249aba7632') }}</a-select-option>
                <a-select-option value="HOURS">{{ $t('i18n_2de0d491d0') }}</a-select-option>
                <a-select-option value="MINUTES">{{ $t('i18n_3a17b7352e') }}</a-select-option>
                <a-select-option value="SECONDS">{{ $t('i18n_0c1fec657f') }}</a-select-option>
              </a-select>
            </template>
          </a-input-number>
        </a-form-item>
      </adaptive-form>
    </CustomModal>
    <!-- 立即检测结果 -->
    <CustomModal
      v-if="testResultVisible"
      v-model:open="testResultVisible"
      :title="$t('i18n_77b9b1d172')"
      :footer="null"
      width="640px"
    >
      <a-table
        :columns="testResultColumns"
        :data-source="testResults"
        :pagination="false"
        size="small"
        bordered
        :scroll="{ x: 'max-content' }"
        row-key="key"
      >
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'ok'">
            <a-tag :color="record.ok ? 'success' : 'error'">
              {{ record.ok ? $t('i18n_7ac13b1a70') : $t('i18n_6bc0fbb8e4') }}
            </a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'summary'">
            <div>{{ record.title }}</div>
            <div v-if="record.content">{{ record.content }}</div>
          </template>
        </template>
      </a-table>
    </CustomModal>
    <!-- 检测历史抽屉 -->
    <MonitorHistory
      v-if="historyVisible"
      :open="historyVisible"
      :monitor-id="historyMonitor.id"
      :monitor-type="normalizeMonitorType(historyMonitor.monitorType)"
      :targets="historyTargets"
      @close="historyVisible = false"
    />
  </div>
</template>
<script>
import {
  deleteMonitor,
  editMonitor,
  getMonitorList,
  testMonitorTarget,
  MONITOR_TYPE_I18N,
  normalizeMonitorType,
  parseMonitorTargets,
  monitorTargetKey
} from '@/api/monitor'
import { noFileModes } from '@/api/node-project'
import { getUserListAll } from '@/api/user/user'
import { getNodeListAll, getProjectListAll } from '@/api/node'
import { hasCapability } from '@/utils/capability'
import { CHANGE_PAGE, COMPUTED_PAGINATION, PAGE_DEFAULT_LIST_QUERY, itemGroupBy, parseTime } from '@/utils/const'
import { CRON_DATA_SOURCE } from '@/utils/const-i18n'
import { supportLang } from '@/i18n'
import AdaptiveForm from '@/components/adaptiveForm/index.vue'
import MonitorHistory from './history.vue'

export default {
  components: { AdaptiveForm, MonitorHistory },
  data() {
    return {
      loading: false,
      listQuery: Object.assign({}, PAGE_DEFAULT_LIST_QUERY),
      CRON_DATA_SOURCE,
      list: [],
      userList: [],
      nodeProjectList: [],
      nodeProjectGroupList: [],
      nodeMap: {},
      targetKeys: [],
      projectKeys: [],
      noFileModes,
      temp: {},
      // 非 project 类型的监控目标行（可增删多行）
      targets: [],
      editMonitorVisible: false,
      confirmLoading: false,
      testingId: '',
      testingTargetIndex: -1,
      testResultVisible: false,
      testResults: [],
      historyVisible: false,
      historyMonitor: {},
      historyTargets: [],
      columns: [
        {
          title: this.$t('i18n_d7ec2d3fea'),
          dataIndex: 'name',
          ellipsis: true
        },
        {
          title: this.$t('i18n_3f36ee12ca'),
          dataIndex: 'monitorType',
          width: 130
        },
        {
          title: this.$t('i18n_95be9b54e4'),
          dataIndex: 'targets',
          width: 220,
          ellipsis: true
        },
        {
          title: this.$t('i18n_a4f5cae8d2'),
          dataIndex: 'status',
          ellipsis: true,
          width: 120
        },
        {
          title: this.$t('i18n_75528c19c7'),
          dataIndex: 'autoRestart',
          ellipsis: true,
          width: 120
        },
        {
          title: this.$t('i18n_6bf1f392c0'),
          dataIndex: 'alarm',
          ellipsis: true,
          width: 120
        },
        {
          title: this.$t('i18n_0b2a737e22'),
          dataIndex: 'lastCheckTime',
          width: 170
        },
        {
          title: this.$t('i18n_3d8f5b18ed'),
          dataIndex: 'lastCheckResult',
          ellipsis: true,
          width: 220
        },
        {
          title: this.$t('i18n_67e7f9e541'),
          dataIndex: 'execCron',
          ellipsis: true
        },
        {
          title: this.$t('i18n_9baca0054e'),
          dataIndex: 'modifyUser',
          ellipsis: true,
          align: 'center',
          width: 120
        },
        {
          title: this.$t('i18n_1303e638b5'),
          dataIndex: 'modifyTimeMillis',
          sorter: true,
          customRender: ({ text }) => {
            if (!text || text === '0') {
              return ''
            }
            return parseTime(text)
          },
          width: 180
        },
        {
          title: this.$t('i18n_2b6bc0f293'),
          dataIndex: 'operation',
          ellipsis: true,
          fixed: 'right',
          width: '1%'
        }
      ],
      testResultColumns: [
        { title: this.$t('i18n_73e82552c8'), dataIndex: 'targetName', width: 160, ellipsis: true },
        { title: this.$t('i18n_3fea7ca76c'), dataIndex: 'ok', width: 100, align: 'center' },
        { title: this.$t('i18n_3ae14696f8'), dataIndex: 'summary' }
      ],
      rules: {
        name: [
          {
            required: true,
            message: this.$t('i18n_c68dc88c51'),
            trigger: 'blur'
          }
        ]
      },
      supportLang
    }
  },
  computed: {
    pagination() {
      return COMPUTED_PAGINATION(this.listQuery)
    },
    activePage() {
      return this.$attrs.routerUrl === this.$route.path
    },
    monitorTypeOptions() {
      return Object.keys(MONITOR_TYPE_I18N).map((value) => ({ value, label: this.$t(MONITOR_TYPE_I18N[value]) }))
    },
    canEdit() {
      return hasCapability('EDIT')
    },
    canDel() {
      return hasCapability('DEL')
    },
    editDisabledReason() {
      return this.canEdit === false ? this.$t('i18n_b5688eb85e') : ''
    },
    delDisabledReason() {
      return this.canDel === false ? this.$t('i18n_f5600d49f9') : ''
    },
    nodeOptions() {
      return Object.values(this.nodeMap || {}).map((item) => ({ value: item.id, label: item.name || item.id }))
    }
  },
  created() {
    this.loadData()
  },
  methods: {
    parseTime,
    normalizeMonitorType,
    /** 重置筛选条件：回到默认分页参数并重新查询（FilterBar 的重置按钮） */
    resetFilter() {
      this.listQuery = Object.assign({}, PAGE_DEFAULT_LIST_QUERY)
      this.loadData()
    },
    // 加载数据
    loadData(pointerEvent) {
      this.loading = true
      this.listQuery.page = pointerEvent?.altKey || pointerEvent?.ctrlKey ? 1 : this.listQuery.page
      getMonitorList(this.listQuery).then((res) => {
        if (res.code === 200) {
          this.list = res.data.result
          this.listQuery.total = res.data.total
        }
        this.loading = false
      })
    },
    // 加载用户列表
    loadUserList(fn) {
      getUserListAll().then((res) => {
        if (res.code === 200) {
          this.$nextTick(() => {
            this.userList = res.data.map((element) => {
              let canUse = element.email || element.dingDing || element.workWx || element.feishu
              return { key: element.id, name: element.name, disabled: !canUse }
            })

            fn && fn()
          })
        }
      })
    },
    // 加载节点项目列表
    loadNodeProjectList(fn) {
      this.nodeProjectList = []
      this.nodeProjectGroupList = []
      getProjectListAll().then((res) => {
        if (res.code === 200) {
          getNodeListAll().then((res1) => {
            res1.data.forEach((element) => {
              this.nodeMap[element.id] = element
            })

            this.nodeProjectList = res.data.map((item) => {
              let nodeInfo = res1.data.filter((nodeItem) => nodeItem.id === item.nodeId)
              item.nodeName = nodeInfo.length > 0 ? nodeInfo[0].name : this.$t('i18n_1622dc9b6b')
              return item
            })
            this.nodeProjectGroupList = itemGroupBy(this.nodeProjectList, 'nodeId', 'node', 'projects')
            fn && fn()
          })
        }
      })
    },
    // 穿梭框筛选
    filterOption(inputValue, option) {
      return option.name.indexOf(inputValue) > -1
    },
    // 穿梭框 change
    handleChange(targetKeys) {
      this.targetKeys = targetKeys
    },
    /** 监控类型展示文案 */
    monitorTypeLabel(monitorType) {
      return this.$t(MONITOR_TYPE_I18N[normalizeMonitorType(monitorType)])
    },
    /** 监控类型标签色 */
    monitorTypeColor(monitorType) {
      const colorMap = { project: 'blue', http: 'cyan', ssl: 'green', port: 'purple', node: 'orange' }
      return colorMap[normalizeMonitorType(monitorType)] || 'blue'
    },
    /** 目标摘要的全部条目（tooltip 与统计用） */
    targetLines(record) {
      const type = normalizeMonitorType(record.monitorType)
      if (type === 'project') {
        let groups = []
        try {
          groups = JSON.parse(record.projects || '[]')
        } catch (e) {
          groups = []
        }
        const lines = []
        ;(Array.isArray(groups) ? groups : []).forEach((item) => {
          const projects = Array.isArray(item.projects) ? item.projects : []
          projects.forEach((projectId) => {
            lines.push(`${item.node}:${projectId}`)
          })
        })
        return lines
      }
      return parseMonitorTargets(record.targets).map((target) => {
        return target.name || monitorTargetKey(type, target) || '-'
      })
    },
    /** 目标摘要文本（多条折叠：显示首条 + 其余数量；project 显示项目数） */
    targetSummaryText(record) {
      const lines = this.targetLines(record)
      if (!lines.length) {
        return '-'
      }
      if (normalizeMonitorType(record.monitorType) === 'project') {
        return this.$t('i18n_ad612c75e7', { count: lines.length })
      }
      return lines.length > 1 ? `${lines[0]} +${lines.length - 1}` : lines[0]
    },
    /** 立即检测禁用原因（空字符串表示可用） */
    testDisabledReason(record) {
      if (normalizeMonitorType(record.monitorType) === 'project') {
        return this.$t('i18n_0214c6294a')
      }
      if (this.canEdit === false) {
        return this.$t('i18n_5d44af69cf')
      }
      return ''
    },
    /** 某类型目标的默认值 */
    createDefaultTarget(monitorType) {
      switch (monitorType) {
        case 'http':
          return {
            name: '',
            url: '',
            method: 'GET',
            expectStatus: '200-399',
            keyword: '',
            keywordInverted: false,
            timeoutSeconds: 10
          }
        case 'ssl':
          return { name: '', host: '', port: 443, expireDays: 30, timeoutSeconds: 10 }
        case 'port':
          return { name: '', host: '', port: 80, timeoutSeconds: 10 }
        case 'node':
          return { name: '', nodeId: '', cpuThreshold: null, memoryThreshold: null, diskThreshold: null }
        default:
          return {}
      }
    },
    addTarget() {
      this.targets.push(this.createDefaultTarget(this.temp.monitorType))
    },
    removeTarget(index) {
      if (this.targets.length <= 1) {
        return
      }
      this.targets.splice(index, 1)
    },
    /** 切换类型时清空不适用的旧值（互斥字段不保留） */
    handleMonitorTypeChange(monitorType) {
      this.projectKeys = []
      if (monitorType === 'project') {
        this.targets = []
      } else {
        this.targets = [this.createDefaultTarget(monitorType)]
      }
    },
    /** HEAD 方法不支持关键字，切换时清掉旧值 */
    handleMethodChange(target) {
      if (target.method === 'HEAD') {
        target.keyword = ''
        target.keywordInverted = false
      }
    },
    // 新增
    handleAdd() {
      this.temp = {
        monitorType: 'project',
        status: false,
        autoRestart: false,
        silenceTime: 0,
        silenceUnit: 'MINUTES'
      }
      this.targets = []
      this.targetKeys = []
      this.projectKeys = []
      this.testingTargetIndex = -1
      this.editMonitorVisible = true
      this.loadUserList()
      this.loadNodeProjectList()
    },
    // 修改
    handleEdit(record) {
      const monitorType = normalizeMonitorType(record.monitorType)
      this.temp = Object.assign({}, record, { monitorType })
      let projectsTemp = []
      try {
        projectsTemp = JSON.parse(record.projects || '[]')
      } catch (e) {
        projectsTemp = []
      }
      if (monitorType !== 'project') {
        const targets = parseMonitorTargets(record.targets)
        this.targets = targets.length ? targets : [this.createDefaultTarget(monitorType)]
      } else {
        this.targets = []
      }
      this.testingTargetIndex = -1
      this.targetKeys = []
      this.loadUserList(() => {
        let notifyUsers = []
        try {
          notifyUsers = JSON.parse(this.temp.notifyUser || '[]')
        } catch (e) {
          notifyUsers = []
        }
        this.targetKeys = notifyUsers

        this.loadNodeProjectList(() => {
          // 设置监控项目
          this.projectKeys = this.nodeProjectList
            .filter((item) => {
              return (
                projectsTemp.filter((item2) => {
                  let isNode = item.nodeId === item2.node
                  if (!isNode) {
                    return false
                  }
                  return item2.projects.filter((item3) => item.projectId === item3).length > 0
                }).length > 0
              )
            })
            .map((item) => {
              return item.id
            })

          this.editMonitorVisible = true
        })
      })
    },
    handleEditMonitorOk() {
      if (!this.temp.name || !String(this.temp.name).trim()) {
        $notification.warn({ message: this.$t('i18n_c68dc88c51') })
        return
      }
      const monitorType = normalizeMonitorType(this.temp.monitorType)
      let projects = []
      if (monitorType === 'project') {
        projects = this.nodeProjectList.filter((item) => {
          return this.projectKeys.includes(item.id)
        })
        projects = itemGroupBy(projects, 'nodeId', 'node', 'projects')
        projects = projects.map((item) => {
          item.projects = item.projects.map((project) => project.projectId)
          return item
        })
      } else {
        if (!this.targets || !this.targets.length) {
          $notification.warn({ message: this.$t('i18n_6043df886e') })
          return
        }
      }

      let targetKeysTemp = this.targetKeys || []
      targetKeysTemp = this.userList
        .filter((item) => {
          return targetKeysTemp.includes(item.key)
        })
        .map((item) => item.key)

      if (targetKeysTemp.length <= 0 && !this.temp.webhook) {
        $notification.warn({
          message: this.$t('i18n_6c24533675')
        })
        return false
      }

      const params = {
        ...this.temp,
        monitorType,
        status: this.temp.status ? 'on' : 'off',
        autoRestart: this.temp.autoRestart ? 'on' : 'off',
        projects: JSON.stringify(projects),
        targets: JSON.stringify(monitorType === 'project' ? [] : this.targets),
        notifyUser: JSON.stringify(targetKeysTemp)
      }
      this.confirmLoading = true
      editMonitor(params)
        .then((res) => {
          if (res.code === 200) {
            // 成功
            $notification.success({
              message: res.msg
            })
            this.editMonitorVisible = false
            this.loadData()
          }
        })
        .finally(() => {
          this.confirmLoading = false
        })
    },
    /** 编辑弹窗内：单行目标立即检测 */
    handleTestTargetRow(index) {
      const target = this.targets[index]
      const monitorType = normalizeMonitorType(this.temp.monitorType)
      if (!target || monitorType === 'project' || this.canEdit === false) {
        return
      }
      this.testingTargetIndex = index
      testMonitorTarget({ monitorType, target: JSON.stringify(target) })
        .then((res) => {
          if (res.code === 200) {
            const data = res.data || {}
            const title = [data.targetName, data.title || (data.ok ? this.$t('i18n_7ac13b1a70') : this.$t('i18n_6bc0fbb8e4'))]
              .filter(Boolean)
              .join(' ')
            if (data.ok) {
              $notification.success({ message: title, description: data.content })
            } else {
              $notification.error({ message: title, description: data.content })
            }
          }
        })
        .finally(() => {
          this.testingTargetIndex = -1
        })
    },
    /** 列表：立即检测（逐个目标顺序调用，避免触发限频） */
    async handleTestRecord(record) {
      if (this.testDisabledReason(record)) {
        return
      }
      const monitorType = normalizeMonitorType(record.monitorType)
      const targets = parseMonitorTargets(record.targets)
      if (!targets.length) {
        $notification.warn({ message: this.$t('i18n_6043df886e') })
        return
      }
      this.testingId = record.id
      const results = []
      for (const target of targets) {
        try {
          const res = await testMonitorTarget({ monitorType, target: JSON.stringify(target) })
          if (res.code === 200 && res.data) {
            results.push(res.data)
          }
        } catch (e) {
          // 请求错误已由统一拦截器提示，继续检测其它目标
        }
      }
      this.testingId = ''
      if (results.length) {
        this.testResults = results.map((item, index) => ({
          key: index,
          targetName: item.targetName || item.targetKey || '',
          ok: !!item.ok,
          title: item.title || '',
          content: item.content || ''
        }))
        this.testResultVisible = true
      }
    },
    /** 检测历史抽屉的目标选项 */
    buildHistoryTargets(record) {
      const type = normalizeMonitorType(record.monitorType)
      if (type === 'project') {
        let groups = []
        try {
          groups = JSON.parse(record.projects || '[]')
        } catch (e) {
          groups = []
        }
        const result = []
        ;(Array.isArray(groups) ? groups : []).forEach((item) => {
          const projects = Array.isArray(item.projects) ? item.projects : []
          projects.forEach((projectId) => {
            const value = `${item.node}:${projectId}`
            result.push({ value, label: value })
          })
        })
        return result
      }
      return parseMonitorTargets(record.targets)
        .map((target) => {
          const value = monitorTargetKey(type, target)
          return { value, label: target.name || value || '-' }
        })
        .filter((item) => item.value)
    },
    handleHistory(record) {
      this.historyMonitor = Object.assign({}, record)
      this.historyTargets = this.buildHistoryTargets(record)
      this.historyVisible = true
    },
    // 删除
    handleDelete(record) {
      $confirm({
        title: this.$t('i18n_c4535759ee'),
        zIndex: 1009,
        content: this.$t('i18n_20e0b90021'),
        okText: this.$t('i18n_e83a256e4f'),
        cancelText: this.$t('i18n_625fb26b4b'),
        onOk: () => {
          return deleteMonitor(record.id).then((res) => {
            if (res.code === 200) {
              $notification.success({
                message: res.msg
              })
              this.loadData()
            }
          })
        }
      })
    },
    // 分页、排序、筛选变化时触发
    changePage(pagination, filters, sorter) {
      this.listQuery = CHANGE_PAGE(this.listQuery, { pagination, sorter })
      this.loadData()
    }
  }
}
</script>
<style scoped>
.monitor-target-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 8px 0;
}
.monitor-target-card {
  margin-bottom: 12px;
}
</style>
