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
    <a-tabs default-active-key="1">
      <a-tab-pane key="1" :tab="$t('i18n_08b55fea3c')">
        <!-- 数据表格 -->
        <CustomTable
          is-show-tools
          default-auto-refresh
          :auto-refresh-time="5"
          table-name="assets-ssh-list"
          :empty-description="$t('i18n_13d10a9b78')"
          :active-page="activePage"
          :data-source="list"
          :columns="columns"
          size="middle"
          :pagination="pagination"
          bordered
          row-key="id"
          :row-selection="rowSelection"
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
                class="search-input-item"
                :placeholder="$t('i18n_46ad87708f')"
                @press-enter="loadData"
              />
              <a-input
                v-model:value="listQuery['%host%']"
                class="search-input-item"
                placeholder="host"
                @press-enter="loadData"
              />
              <a-select
                v-model:value="listQuery.groupName"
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
                allow-clear
                :placeholder="$t('i18n_829abe5a8d')"
                class="search-input-item"
              >
                <a-select-option v-for="item in groupList" :key="item">{{ item }}</a-select-option>
              </a-select>
              <template #actions>
                <a-button type="primary" @click="handleAdd">{{ $t('i18n_66ab5e9f24') }}</a-button>
                <a-button :disabled="!tableSelections.length" type="primary" @click="syncToWorkspaceShow()">
                  {{ $t('i18n_82d2c66f47') }}</a-button
                >
                <a-button type="primary" @click="handlerExportData()"
                  ><DownloadOutlined />{{ $t('i18n_55405ea6ff') }}</a-button
                >
                <a-dropdown>
                  <template #overlay>
                    <a-menu>
                      <a-menu-item key="1">
                        <a-button type="primary" @click="handlerImportTemplate()">{{ $t('i18n_2e505d23f7') }}</a-button>
                      </a-menu-item>
                    </a-menu>
                  </template>
                  <a-upload
                    name="file"
                    accept=".csv"
                    action=""
                    :show-upload-list="false"
                    :multiple="false"
                    :before-upload="beforeUpload"
                  >
                    <a-button type="primary"><UploadOutlined /> {{ $t('i18n_8d9a071ee2') }}<DownOutlined /> </a-button>
                  </a-upload>
                </a-dropdown>
              </template>
            </FilterBar>
          </template>
          <template #tableHelp>
            <a-tooltip>
              <template #title>
                <div>
                  <ul>
                    <li>{{ $t('i18n_cc3a8457ea') }}</li>
                    <li>{{ $t('i18n_c4b5d36ff0') }}</li>
                    <li>{{ $t('i18n_1278df0cfc') }}</li>
                  </ul>
                </div>
              </template>
              <QuestionCircleOutlined />
            </a-tooltip>
          </template>
          <template #tableBodyCell="{ column, text, record }">
        <template v-if="column.dataIndex === 'workspaces'">
          <a-tooltip v-if="assignMap[record.id] && assignMap[record.id].length">
            <template #title>
              <div v-for="item in assignMap[record.id]" :key="item.workspaceId + item.objectId">
                {{ item.workspaceName }} / {{ item.objectName }}
              </div>
            </template>
            <a-space :size="2" wrap>
              <a-tag v-for="item in assignMap[record.id].slice(0, 2)" :key="item.workspaceId">{{ item.workspaceName }}</a-tag>
              <a-tag v-if="assignMap[record.id].length > 2">+{{ assignMap[record.id].length - 2 }}</a-tag>
            </a-space>
          </a-tooltip>
          <span v-else>-</span>
        </template>
            <template v-if="column.dataIndex === 'name'">
              <a-tooltip :title="text">
                <a-button style="padding: 0" type="link" size="small" @click="handleEdit(record)"> {{ text }}</a-button>
              </a-tooltip>
            </template>
            <template v-else-if="column.tooltip">
              <a-tooltip :title="text"> {{ text }}</a-tooltip>
            </template>
            <template v-else-if="column.dataIndex === 'host'">
              <a-tooltip :title="`${text}:${record.port}`"> {{ text }}:{{ record.port }}</a-tooltip>
            </template>

            <template v-else-if="column.dataIndex === 'osName'">
              <a-popover :title="$t('i18n_b7ea5e506c')">
                <template #content>
                  <p>{{ $t('i18n_c17aefeebf') }}{{ record.osName }}</p>
                  <p>{{ $t('i18n_f425f59044') }}{{ record.osVersion }}</p>
                  <p>CPU{{ $t('i18n_045cd62da3') }}{{ record.osCpuIdentifierName }}</p>
                  <p>{{ $t('i18n_07a0e44145') }}{{ record.hostName }}</p>
                  <p>{{ $t('i18n_8a745296f4') }}{{ formatDuration(record.osSystemUptime) }}</p>
                </template>
                {{ text || $t('i18n_1622dc9b6b') }}
              </a-popover>
            </template>
            <template v-else-if="column.dataIndex === 'nodeId'">
              <template v-if="record.status !== 2">
                <!-- 禁用监控不显示 -->
                <a-popover v-if="record.jpomAgentPid > 0" :title="$t('i18n_caf335a345')">
                  <template #content>
                    <p>{{ $t('i18n_b17299f3fb') }}{{ record.jpomAgentPid }}</p>
                    <p v-for="engine in agentEngines(record)" :key="engine">{{ engineFullName(engine) }}</p>
                    <p v-if="record.javaVersion">java{{ $t('i18n_2684c4634d') }}{{ record.javaVersion }}</p>
                  </template>
                  <!-- 列宽有限：多种插件端合并成一个标签（Java/Go），进程号与详情放 tooltip -->
                  <a-tag :color="agentTagColor(record)">{{ agentTagText(record) }}</a-tag>
                </a-popover>
                <div v-else-if="record.javaVersion">
                  <a-button size="small" type="primary" @click="install(record)">{{ $t('i18n_334a1b5206') }}</a-button>
                </div>

                <a-tag v-else color="orange">no java</a-tag>
              </template>
              <template v-else>-</template>
            </template>
            <template v-else-if="column.dataIndex === 'dockerInfo'">
              <template v-if="record.status !== 2">
                <!-- 禁用监控不显示 -->
                <a-popover v-if="record.dockerInfo" :title="$t('i18n_5a7ea53d18')">
                  <template #content>
                    <p>{{ $t('i18n_461ec75a5a') }}{{ JSON.parse(record.dockerInfo).path }}</p>
                    <p>{{ $t('i18n_2684c4634d') }}{{ JSON.parse(record.dockerInfo).version }}</p>
                  </template>
                  <a-tag color="green">{{ $t('i18n_df9497ea98') }}</a-tag>
                </a-popover>

                <a-tag v-else>{{ $t('i18n_d7d11654a7') }}</a-tag>
              </template>
              <template v-else>-</template>
            </template>
            <template v-else-if="column.dataIndex === 'status'">
              <a-tooltip :title="`${record.statusMsg || $t('i18n_77e100e462')}`">
                <a-tag :color="statusMap[record.status] && statusMap[record.status].color">{{
                  (statusMap[record.status] && statusMap[record.status].desc) || $t('i18n_1622dc9b6b')
                }}</a-tag>
              </a-tooltip>
            </template>
            <template v-else-if="column.dataIndex === 'renderSize'">
              <a-tooltip placement="topLeft" :title="renderSize(text)">
                <span>{{ renderSize(text) }}</span>
              </a-tooltip>
            </template>
            <template v-else-if="column.dataIndex === 'osOccupyMemory'">
              <a-tooltip
                placement="topLeft"
                :title="`${$t('i18n_ca32cdfd59')}${formatPercent(record.osOccupyMemory)},${$t(
                  'i18n_a0a3d583b9'
                )}${renderSize(record.osMoneyTotal)}`"
              >
                <span>{{ formatPercent(record.osOccupyMemory) }}/{{ renderSize(record.osMoneyTotal) }}</span>
              </a-tooltip>
            </template>

            <template v-else-if="column.dataIndex === 'osMaxOccupyDisk'">
              <a-popover :title="$t('i18n_a74b62f4bb')">
                <template #content>
                  <p>{{ $t('i18n_7e359f4b71') }}{{ renderSize(record.osFileStoreTotal) }}</p>
                  <p>{{ $t('i18n_de17fc0b78') }}{{ formatPercent(record.osMaxOccupyDisk) }}</p>
                  <p>{{ $t('i18n_ba452d57f2') }}{{ record.osMaxOccupyDiskName }}</p>
                </template>
                <span>{{ formatPercent(record.osMaxOccupyDisk) }} / {{ renderSize(record.osFileStoreTotal) }}</span>
              </a-popover>
            </template>

            <template v-else-if="column.dataIndex === 'osOccupyCpu'">
              <a-tooltip
                placement="topLeft"
                :title="`CPU${$t('i18n_afb9fe400b')}${formatPercent2Number(record.osOccupyCpu)}%,CPU${$t(
                  'i18n_40349f5514'
                )}${record.osCpuCores}`"
              >
                <span>{{ (formatPercent2Number(record.osOccupyCpu) || '-') + '%' }} / {{ record.osCpuCores }}</span>
              </a-tooltip>
            </template>

            <template v-else-if="column.dataIndex === 'operation'">
              <a-space>
                <a-dropdown>
                  <a-button size="small" type="primary" @click="handleTerminal(record, false)"
                    >{{ $t('i18n_4722bc0c56') }}<DownOutlined
                  /></a-button>
                  <template #overlay>
                    <a-menu>
                      <a-menu-item key="1">
                        <a-button size="small" type="primary" @click="handleTerminal(record, true)">
                          <FullscreenOutlined />{{ $t('i18n_a3296ef4f6') }}
                        </a-button>
                      </a-menu-item>
                    </a-menu>
                  </template>
                </a-dropdown>
                <a-button size="small" type="primary" @click="openAssetWs(record)">{{
                  $t('i18n_asset_assign_entry')
                }}</a-button>
                <!-- 授权只有「配置管理 → 授权管理 → SSH/FTP 通道」一个写入口，这里做直达（少点两层，不在此处编辑） -->
                <a-button size="small" type="primary" @click="goChannelGrant">{{
                  $t('i18n_wl_ssh_grant')
                }}</a-button>
                <a-button size="small" type="primary" @click="handleFile(record)">{{ $t('i18n_2a0c4740f1') }}</a-button>
                <!-- 只有「无法连接(0)」与「监控已暂停(3)」允许立即重试；禁用监控(2)点了也只会被跳过，改为展示原因 -->
                <a-button
                  v-if="record.status === 0 || record.status === 3"
                  size="small"
                  type="primary"
                  :loading="retryLoadingId === record.id"
                  @click="handleRetryMonitor(record)"
                  >{{ $t('i18n_7f913a4654') }}</a-button
                >
                <a-tooltip v-else-if="record.status === 2" :title="record.statusMsg || $t('i18n_46158d0d6e')">
                  <a-tag color="orange">{{ $t('i18n_46158d0d6e') }}</a-tag>
                </a-tooltip>

                <a-dropdown>
                  <a @click="(e) => e.preventDefault()">
                    {{ $t('i18n_0ec9eaf9c3') }}
                    <DownOutlined />
                  </a>
                  <template #overlay>
                    <a-menu>
                      <a-menu-item>
                        <a-button size="small" type="primary" @click="handleEdit(record)">{{
                          $t('i18n_95b351c862')
                        }}</a-button>
                      </a-menu-item>
                      <a-menu-item>
                        <a-button size="small" type="primary" danger @click="handleDelete(record)">{{
                          $t('i18n_2f4aaddde3')
                        }}</a-button>
                      </a-menu-item>
                      <a-menu-item>
                        <a-button size="small" type="primary" @click="handleViewLog(record)">{{
                          $t('i18n_3ed3733078')
                        }}</a-button>
                      </a-menu-item>
                    </a-menu>
                  </template>
                </a-dropdown>
              </a-space>
            </template>
          </template>
        </CustomTable>
        <!-- 编辑区 -->
        <!-- 工作空间分配与授权（统一入口：分配 / 关联 / 授权 合并） -->
    <CustomDrawer
      v-if="assetWsVisible"
      destroy-on-close
      placement="right"
      width="760"
      :title="`${$t('i18n_asset_assign_entry')} · ${assetWsRow.name || ''}`"
      :open="assetWsVisible"
      @close="assetWsVisible = false"
    >
      <assetWorkspaceDrawer
        v-if="assetWsVisible"
        type="ssh"
        :asset-id="assetWsRow.id"
        :asset-name="assetWsRow.name"
        @close="assetWsVisible = false"
      />
    </CustomDrawer>

    <CustomModal
          v-if="editSshVisible"
          v-model:open="editSshVisible"
          destroy-on-close
          :confirm-loading="confirmLoading"
          width="600px"
          :title="$t('i18n_7a30792e2a')"
          :mask-closable="false"
          @ok="handleEditSshOk"
        >
          <a-form ref="editSshForm" :rules="rules" :model="temp" :label-col="{ span: 4 }" :wrapper-col="{ span: 18 }">
            <a-form-item :label="$t('i18n_10f6fc171a')" name="name">
              <a-input v-model:value="temp.name" :max-length="50" :placeholder="$t('i18n_10f6fc171a')" />
            </a-form-item>
            <a-form-item :label="$t('i18n_1014b33d22')" name="group">
              <custom-select
                v-model:value="temp.groupName"
                :data="groupList"
                :input-placeholder="$t('i18n_bd0362bed3')"
                :select-placeholder="$t('i18n_9cac799f2f')"
              >
                <template #suffix>
                  <a-tooltip>
                    <template #title>
                      <div>
                        {{ $t('i18n_bd7c7abc8c') }}
                      </div>
                      <div>
                        {{ $t('i18n_f92d505ff5') }}
                      </div>
                    </template>
                    <QuestionCircleOutlined />
                  </a-tooltip>
                </template>
              </custom-select>
            </a-form-item>
            <a-form-item label="Host" name="host">
              <a-input-group compact name="host">
                <a-input v-model:value="temp.host" style="width: 70%" :placeholder="$t('i18n_3d83a07747')" />
                <a-form-item-rest>
                  <a-input-number
                    v-model:value="temp.port"
                    style="width: 30%"
                    :min="1"
                    :placeholder="$t('i18n_39c7644388')"
                  />
                </a-form-item-rest>
              </a-input-group>
            </a-form-item>
            <a-form-item :label="$t('i18n_b33c7279b3')" name="connectType">
              <a-radio-group v-model:value="temp.connectType" :options="options" />
            </a-form-item>
            <a-form-item name="user">
              <template #label>
                <a-tooltip>
                  {{ $t('i18n_819767ada1') }}
                  <template #title>
                    {{ $t('i18n_f0a1428f65') }}<b>$ref.wEnv.xxxx</b> xxxx {{ $t('i18n_c1b72e7ded') }}</template
                  >
                  <QuestionCircleOutlined v-if="!temp.id" />
                </a-tooltip>
              </template>
              <a-input v-model:value="temp.user" :placeholder="$t('i18n_1fd02a90c3')">
                <template #suffix>
                  <a-tooltip v-if="temp.id" :title="$t('i18n_b408105d69')">
                    <a-button size="small" type="primary" danger @click="handerRestHideField(temp)">{{
                      $t('i18n_4403fca0c0')
                    }}</a-button>
                  </a-tooltip>
                </template>
              </a-input>
            </a-form-item>
            <!-- 新增时需要填写 -->
            <!--				<a-form-item v-if="temp.type === 'add'" label="Password" name="password">-->
            <!--					<a-input-password v-model="temp.password" placeholder="密码"/>-->
            <!--				</a-form-item>-->
            <!-- 修改时可以不填写 -->
            <a-form-item
              :name="`${temp.type === 'add' && temp.connectType === 'PASS' ? 'password' : 'password-update'}`"
            >
              <template #label>
                <a-tooltip>
                  {{ $t('i18n_a810520460') }}
                  <template #title>
                    {{ $t('i18n_63dd96a28a') }}<b>$ref.wEnv.xxxx</b> xxxx {{ $t('i18n_c1b72e7ded') }}</template
                  >
                  <QuestionCircleOutlined v-if="!temp.id" />
                </a-tooltip>
              </template>
              <!-- <a-input-password v-model="temp.password" :placeholder="`${temp.type === 'add' ? '密码' : '密码若没修改可以不用填写'}`" /> -->
              <custom-input
                :input="temp.password"
                :env-list="envVarList"
                :placeholder="`${temp.type === 'add' ? $t('i18n_a810520460') : $t('i18n_6c08692a3a')}`"
                @change="
                  (v) => {
                    temp = { ...temp, password: v }
                  }
                "
              >
              </custom-input>
            </a-form-item>
            <a-form-item v-if="temp.connectType === 'PUBKEY'" name="privateKey">
              <template #label>
                <a-tooltip placement="topLeft">
                  {{ $t('i18n_fcef976c7a') }}
                  <template #title>{{ $t('i18n_a2a0f52afe') }} </template>
                  <QuestionCircleOutlined v-if="temp.type !== 'edit'" />
                </a-tooltip>
              </template>

              <a-textarea
                v-model:value="temp.privateKey"
                :auto-size="{ minRows: 3, maxRows: 5 }"
                :placeholder="$t('i18n_22482533ff')"
              />
            </a-form-item>
            <a-form-item :label="$t('i18n_6143a714d0')" name="charset">
              <a-input v-model:value="temp.charset" :placeholder="$t('i18n_6143a714d0')" />
            </a-form-item>
            <a-form-item :label="$t('i18n_67425c29a5')" name="timeout">
              <a-input-number
                v-model:value="temp.timeout"
                :min="1"
                :placeholder="$t('i18n_cb156269db')"
                style="width: 100%"
              />
            </a-form-item>
            <!-- 终端会话录制开关 + 精确命令索引（注入 shell integration）开关：随表单一起提交，默认关闭 -->
            <a-form-item :label="$t('i18n_94378b31c2')" name="terminalRecord">
              <template #help>{{ $t('i18n_c1cb3e1bd5') }}</template>
              <a-switch
                :checked="!!temp.terminalRecord"
                @change="
                  (checked) => {
                    temp = { ...temp, terminalRecord: checked }
                  }
                "
              />
            </a-form-item>
            <a-form-item :label="$t('i18n_45a28913bb')" name="terminalRecordShellIntegration">
              <template #help>{{ $t('i18n_3e3f962efa') }}</template>
              <a-switch
                :checked="!!temp.terminalRecordShellIntegration"
                :disabled="!temp.terminalRecord"
                @change="
                  (checked) => {
                    temp = { ...temp, terminalRecordShellIntegration: checked }
                  }
                "
              />
            </a-form-item>
            <a-form-item :label="$t('i18n_649231bdee')">
              <template #help>{{ $t('i18n_wl_suffix_readonly_help') }}</template>
              <a-textarea :value="temp.allowEditSuffix" :rows="3" style="resize: none" readonly />
              <a-button size="small" type="link" @click="goGrantManage">{{ $t('i18n_wl_go_manage') }}</a-button>
            </a-form-item>
          </a-form>
        </CustomModal>
        <!-- 安装节点 -->
        <CustomModal
          v-if="nodeVisible"
          v-model:open="nodeVisible"
          destroy-on-close
          width="80%"
          :title="$t('i18n_f1b2828c75')"
          :footer="null"
          :mask-closable="false"
          @cancel="
            () => {
              nodeVisible = false
              loadData()
            }
          "
        >
          <fastInstall v-if="nodeVisible"></fastInstall>
        </CustomModal>

        <!-- 文件管理 -->
        <CustomDrawer
          v-if="drawerVisible"
          destroy-on-close
          :title="`${temp.name} ${$t('i18n_8780e6b3d1')}`"
          placement="right"
          width="90vw"
          :open="drawerVisible"
          @close="
            () => {
              drawerVisible = false
            }
          "
        >
          <ssh-file v-if="drawerVisible" :machine-ssh-id="temp.id" />
        </CustomDrawer>
        <!-- Terminal -->
        <CustomModal
          v-if="terminalVisible"
          v-model:open="terminalVisible"
          destroy-on-close
          :style="{
            maxWidth: '100vw',
            top: terminalFullscreen ? 0 : false,
            paddingBottom: 0
          }"
          :width="terminalFullscreen ? '100vw' : '80vw'"
          :body-style="{
            padding: '0 10px',
            paddingTop: '10px',
            marginRight: '10px',
            height: `${terminalFullscreen ? 'calc(100vh - 80px)' : '70vh'}`,
            display: 'flex',
            flexDirection: 'column'
          }"
          :title="temp.name"
          :footer="null"
          :mask-closable="false"
        >
          <terminal2 v-if="terminalVisible" :machine-ssh-id="temp.id" />
        </CustomModal>
        <!-- 操作日志 -->
        <CustomModal
          v-if="viewOperationLog"
          v-model:open="viewOperationLog"
          destroy-on-close
          :title="$t('i18n_cda84be2f6')"
          width="80vw"
          :footer="null"
          :mask-closable="false"
        >
          <OperationLog v-if="viewOperationLog" :machine-ssh-id="temp.id"></OperationLog>
        </CustomModal>
        <!-- 分配到其他工作空间 -->
        <CustomDrawer
      v-if="syncToWorkspaceVisible"
      v-model:open="syncToWorkspaceVisible"
      destroy-on-close
      placement="right"
      width="600"
      :title="$t('i18n_asset_assign_batch')"
      :open="syncToWorkspaceVisible"
      @close="syncToWorkspaceVisible = false"
    >
      <assetAssignBatch
        v-if="syncToWorkspaceVisible"
        type="ssh"
        :ids="batchIds"
        :items="batchItems"
        :swarm-id="batchSwarmId"
        @done="
          () => {
            syncToWorkspaceVisible = false
            loadData()
          }
        "
      />
    </CustomDrawer>
      </a-tab-pane>
      <a-tab-pane key="2" :tab="$t('i18n_d7c077c6f6')"> <OperationLog type="machinessh"></OperationLog></a-tab-pane>
    </a-tabs>
  </div>
</template>
<script>
import {
  machineSshListData,
  machineSshListGroup,
  machineSshEdit,
  machineSshDelete,
  machineSshRetryMonitor,
  machineListGroupWorkspaceSsh,
  machineSshSaveWorkspaceConfig,
  machineSshDistribute,
  restHideField,
  importTemplate,
  exportData,
  importData,
  statusMap
} from '@/api/system/assets-ssh'
import {
  COMPUTED_PAGINATION,
  PAGE_DEFAULT_LIST_QUERY,
  parseTime,
  CHANGE_PAGE,
  renderSize,
  formatPercent,
  formatDuration,
  formatPercent2Number
} from '@/utils/const'
import fastInstall from '@/pages/node/fast-install.vue'
import assetWorkspaceDrawer from '@/pages/system/assets/asset-workspace-drawer.vue'
import assetAssignBatch from '@/pages/system/assets/asset-assign-batch.vue'
import CustomSelect from '@/components/customSelect'
import CustomInput from '@/components/customInput'
import SshFile from '@/pages/ssh/ssh-file'
import Terminal2 from '@/pages/ssh/terminal.vue'
import OperationLog from '@/pages/system/assets/ssh/operation-log'
import { deleteForeSsh } from '@/api/ssh'
import { loadAssignMap } from '@/utils/workspace-assign'
import { openGrantManage } from '@/utils/grant-link'
import { getWorkspaceEnvAll, getWorkSpaceListAll } from '@/api/workspace'

// 抽屉按需加载：SSH 列表页 chunk 较大，避免抽屉模块影响列表首屏

export default {
  components: {
    assetAssignBatch,
    assetWorkspaceDrawer,
    fastInstall,
    CustomSelect,
    Terminal2,
    SshFile,
    OperationLog,
    CustomInput
  },
  data() {
    return {
      loading: true,
      assetWsVisible: false,
      assetWsRow: {},
      batchIds: '',
      batchSwarmId: '',
      assignMap: {},
      groupList: [],
      list: [],
      listQuery: Object.assign({}, PAGE_DEFAULT_LIST_QUERY),
      editSshVisible: false,
      temp: {},
      // 正在「立即重试」的资产 id
      retryLoadingId: '',
      statusMap,
      // tempPwd: '',
      options: [
        { label: this.$t('i18n_a810520460'), value: 'PASS' },
        { label: this.$t('i18n_d40b511510'), value: 'PUBKEY' }
      ],

      columns: [
        {
          title: this.$t('i18n_d7ec2d3fea'),
          dataIndex: 'name',
          width: 120,
          sorter: true,
          ellipsis: true
        },
        {
          title: this.$t('i18n_wl_bound_workspaces'),
          dataIndex: 'workspaces',
          width: 200
        },

        {
          title: 'Host',
          dataIndex: 'host',
          width: 120,
          sorter: true,
          ellipsis: true
        },
        // { title: "Port", dataIndex: "port", sorter: true, width: 80, ellipsis: true,},
        {
          title: this.$t('i18n_819767ada1'),
          dataIndex: 'user',
          sorter: true,
          width: '80px',
          ellipsis: true,
          tooltip: true
        },
        {
          title: this.$t('i18n_cdc478d90c'),
          dataIndex: 'osName',
          width: 120,
          sorter: true,
          ellipsis: true
        },
        {
          title: 'CPU',
          dataIndex: 'osOccupyCpu',
          sorter: true,
          width: '100px',
          ellipsis: true
        },
        {
          title: this.$t('i18n_9932551cd5'),
          dataIndex: 'osOccupyMemory',
          sorter: true,
          width: '100px',
          ellipsis: true
        },
        {
          title: this.$t('i18n_1d650a60a5'),
          dataIndex: 'osMaxOccupyDisk',
          sorter: true,
          width: '100px',
          ellipsis: true
        },
        // { title: "编码格式", dataIndex: "charset", sorter: true, width: 120, ellipsis: true,},
        {
          title: this.$t('i18n_7912615699'),
          dataIndex: 'status',
          ellipsis: true,
          align: 'center',
          width: '100px'
        },
        {
          title: this.$t('i18n_b86224e030'),
          dataIndex: 'nodeId',

          // 同一台机器可能同时跑 Java 与 Go 两种插件端，列宽要放得下两个标签；不加 ellipsis 以免把第二个标签裁掉
          width: '150px'
        },
        {
          title: 'docker',
          dataIndex: 'dockerInfo',

          width: '80px',
          ellipsis: true
        },
        {
          title: this.$t('i18n_eca37cb072'),
          dataIndex: 'createTimeMillis',
          ellipsis: true,
          sorter: true,
          customRender: ({ text }) => parseTime(text),
          width: '170px'
        },
        {
          title: this.$t('i18n_1303e638b5'),
          dataIndex: 'modifyTimeMillis',
          sorter: true,
          ellipsis: true,
          customRender: ({ text }) => parseTime(text),
          width: '170px'
        },
        {
          title: this.$t('i18n_2b6bc0f293'),
          dataIndex: 'operation',

          width: '1%',
          align: 'center',
          // ellipsis: true,
          fixed: 'right'
        }
      ],

      // 表单校验规则
      rules: {
        name: [{ required: true, message: this.$t('i18n_06e2f88f42'), trigger: 'blur' }],
        host: [{ required: true, message: this.$t('i18n_81485b76d8'), trigger: 'blur' }],
        port: [{ required: true, message: this.$t('i18n_8d0fa2ee2d'), trigger: 'blur' }],
        connectType: [
          {
            required: true,
            message: this.$t('i18n_4ed1662cae'),
            trigger: 'blur'
          }
        ],

        user: [{ required: true, message: this.$t('i18n_3103effdfd'), trigger: 'blur' }],
        password: [{ required: true, message: this.$t('i18n_209f2b8e91'), trigger: 'blur' }]
      },
      nodeVisible: false,

      terminalVisible: false,
      terminalFullscreen: false,
      viewOperationLog: false,
      drawerVisible: false,
      syncToWorkspaceVisible: false,
      workspaceList: [],
      tableSelections: [],
      envVarList: [],
      confirmLoading: false
    }
  },
  computed: {
    batchItems() {
      const ids = (this.batchIds || '').split(',').filter(Boolean)
      return (this.list || [])
        .filter((row) => ids.includes(row.id))
        .map((row) => ({ id: row.id, name: row.name, kind: 'ssh' }))
    },
    pagination() {
      return COMPUTED_PAGINATION(this.listQuery)
    },
    rowSelection() {
      return {
        onChange: (selectedRowKeys) => {
          this.tableSelections = selectedRowKeys
        },
        selectedRowKeys: this.tableSelections
      }
    },
    activePage() {
      return this.$attrs.routerUrl === this.$route.path
    }
  },
  created() {
    this.loadData()
    this.loadGroupList()
    this.getWorkEnvList()
  },
  methods: {
    goGrantManage() {
      // 编辑弹窗先关掉再跳，否则弹窗盖住目标页面
      this.editSshVisible = false
      openGrantManage(this.$router, { usage: 'SSH_EDIT_SUFFIX' })
    },
    // 行「授权」直达：目录/后缀/禁止命令统一在「配置管理 → 授权管理 → SSH/FTP 通道」维护（单一写入口）
    // 本行没有弹窗/抽屉，不需要先关闭任何浮层；不要先开「工作空间」抽屉再跳，否则覆盖层会盖住目标页
    goChannelGrant() {
      openGrantManage(this.$router, { usage: 'SSH_FILE_DIR' })
    },
    /** 重置筛选条件：清空筛选字段并重新查询（FilterBar 的重置按钮） */
    resetFilter() {
      this.listQuery = Object.assign({}, PAGE_DEFAULT_LIST_QUERY)
      this.loadData()
    },
    formatDuration,
    renderSize,
    formatPercent,
    formatPercent2Number,
    getWorkEnvList() {
      getWorkspaceEnvAll({
        workspaceId: 'GLOBAL'
      }).then((res) => {
        if (res.code === 200) {
          this.envVarList = res.data
        }
      })
    },
    // 已分配到哪些工作空间（列表列）
    refreshAssignMap() {
      loadAssignMap('ssh', this.list || []).then((map) => {
        this.assignMap = map
      })
    },
    // 加载数据
    loadData(pointerEvent) {
      this.loading = true
      this.listQuery.page = pointerEvent?.altKey || pointerEvent?.ctrlKey ? 1 : this.listQuery.page
      machineSshListData(this.listQuery).then((res) => {
        if (res.code === 200) {
          this.list = res.data.result
          this.listQuery.total = res.data.total
          this.refreshAssignMap()
          //
        }
        this.loading = false
      })
    },
    // 获取所有的分组
    loadGroupList() {
      machineSshListGroup().then((res) => {
        if (res.data) {
          this.groupList = res.data
        }
      })
    },
    // 新增 SSH
    handleAdd() {
      this.temp = {
        charset: 'UTF-8',
        port: 22,
        timeout: 5,
        connectType: 'PASS'
      }
      this.editSshVisible = true
      // @author jzy 08-04
      this.$refs['editSshForm'] && this.$refs['editSshForm'].resetFields()
    },
    // 修改
    handleEdit(record) {
      this.temp = Object.assign({}, record, {
        allowEditSuffix: record.allowEditSuffix ? JSON.parse(record.allowEditSuffix).join('\r\n') : ''
      })

      this.temp = {
        ...this.temp,

        timeout: record.timeout || 5
      }
      this.editSshVisible = true
      // @author jzy 08-04
      this.$refs['editSshForm'] && this.$refs['editSshForm'].resetFields()
      this.loadGroupList()
    },
    // 提交 SSH 数据
    handleEditSshOk() {
      // 检验表单
      this.$refs['editSshForm'].validate().then(() => {
        // 提交数据
        this.confirmLoading = true
        const payload = { ...this.temp }
        // 可编辑后缀已统一到授权管理，旧接口参数不再提交（服务端也已停止写入）
        delete payload.allowEditSuffix
        machineSshEdit(payload)
          .then((res) => {
            if (res.code === 200) {
              $notification.success({
                message: res.msg
              })
              this.editSshVisible = false
              this.loadData()
              this.loadGroupList()
            }
          })
          .finally(() => {
            this.confirmLoading = false
          })
      })
    },
    openAssetWs(record) {
      this.assetWsRow = { ...record }
      this.assetWsVisible = true
    },
    // 分页、排序、筛选变化时触发
    changePage(pagination, filters, sorter) {
      this.listQuery = CHANGE_PAGE(this.listQuery, { pagination, sorter })
      this.loadData()
    },
    // 安装节点
    install() {
      this.nodeVisible = true
    },
    // 节点状态：监控探测到的插件端引擎，同一台机器可能同时跑 Java 与 Go 两种插件端
    agentEngines(record) {
      const engines = String((record && record.jpomEngine) || '')
        .toLowerCase()
        .split(',')
        .map((item) => item.trim())
        .filter((item) => item === 'java' || item === 'go')
      // 只有进程号没有引擎的历史数据（升级后首次监控前）：按历史行为当作 Java
      if (!engines.length && record && record.jpomAgentPid > 0) {
        return ['java']
      }
      return engines
    },
    engineShortName(engine) {
      return engine === 'go' ? 'Go' : 'Java'
    },
    engineFullName(engine) {
      return engine === 'go' ? this.$t('i18n_11b8cdd4a6') : this.$t('i18n_ac0399d13b')
    },
    // 节点状态列宽有限：多个插件端合并展示为「Java/Go」，避免第二个标签被操作列遮住
    agentTagText(record) {
      return this.agentEngines(record)
        .map((engine) => this.engineShortName(engine))
        .join('/')
    },
    agentTagColor(record) {
      return this.agentEngines(record).includes('go') ? 'green' : 'blue'
    },
    // 进入终端
    handleTerminal(record, terminalFullscreen) {
      this.temp = Object.assign({}, record)
      this.terminalVisible = true
      this.terminalFullscreen = terminalFullscreen
    },
    // 立即重试监控：凭据改好后不用等退避结束或重启服务
    handleRetryMonitor(record) {
      this.retryLoadingId = record.id
      machineSshRetryMonitor({ id: record.id })
        .then((res) => {
          if (res.code === 200 && res.data) {
            if (res.data.status === 1) {
              $notification.success({ message: res.msg })
            } else {
              // 仍连不上时把服务端原因（含暂停/停止提示）展示出来
              $notification.warning({ message: res.data.statusMsg || res.msg })
            }
            this.loadData()
          } else if (res.code !== 200) {
            // 频率限制等业务拦截：服务端已给出可读提示，不要静默失败
            $notification.warning({ message: res.msg })
          }
        })
        .finally(() => {
          this.retryLoadingId = ''
        })
    },
    // 删除
    handleDelete(record) {
      $confirm({
        title: this.$t('i18n_c4535759ee'),
        content: this.$t('i18n_0aa639865c'),
        zIndex: 1009,
        okText: this.$t('i18n_e83a256e4f'),
        cancelText: this.$t('i18n_625fb26b4b'),
        onOk: () => {
          return machineSshDelete({
            id: record.id
          }).then((res) => {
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

    // 操作日志
    handleViewLog(record) {
      this.temp = Object.assign({}, record)
      this.viewOperationLog = true
    },
    // 查看工作空间的 ssh
    // 授权直达：只关联了一个工作空间时直接打开授权表单（少一层），多个时回落到「关联」列表
    // 配置 ssh
    // 提交 SSH 配置 数据
    // 删除工作空间的数据
    // 文件管理
    handleFile(record) {
      this.temp = Object.assign({}, record)

      this.drawerVisible = true
    },
    // 加载工作空间数据
    loadWorkSpaceListAll() {
      getWorkSpaceListAll().then((res) => {
        if (res.code === 200) {
          this.workspaceList = res.data
        }
      })
    },
    // 同步到其他工作情况
    syncToWorkspaceShow(item) {
      this.batchIds = item ? item.id : (this.tableSelections || []).join(',')
      this.batchSwarmId = item && item.swarmId ? item.swarmId : ''
      this.syncToWorkspaceVisible = true
    },
    // 清除隐藏字段
    handerRestHideField(record) {
      $confirm({
        title: this.$t('i18n_c4535759ee'),
        zIndex: 1009,
        content: this.$t('i18n_f7f340d946'),
        okText: this.$t('i18n_e83a256e4f'),
        cancelText: this.$t('i18n_625fb26b4b'),
        onOk: () => {
          return restHideField(record.id).then((res) => {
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
    // 下载导入模板
    handlerImportTemplate() {
      window.open(importTemplate(), '_blank')
    },
    handlerExportData() {
      window.open(exportData({ ...this.listQuery }), '_blank')
    },
    beforeUpload(file) {
      const formData = new FormData()
      formData.append('file', file)
      importData(formData).then((res) => {
        if (res.code === 200) {
          $notification.success({
            message: res.msg
          })
          this.loadData()
        }
      })
    }
  }
}
</script>