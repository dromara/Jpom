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
  <div class="pipeline-editor">
    <a-spin :spinning="loading">
      <adaptive-form :label-width="112" :label-width-tight="96" :tight-width="560" :inline-min-width="360">
        <a-row :gutter="16">
          <a-col :span="12">
            <a-form-item :label="$t('i18n_pipeline_name')">
              <a-input
                v-model:value="form.name"
                data-testid="pipeline-name"
                :max-length="80"
                :placeholder="$t('i18n_pipeline_name_placeholder')"
              />
            </a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item :label="$t('i18n_829abe5a8d')">
              <!-- 分组与在线构建 / 项目 / 仓库 / SSH 同一套交互：虚拟逻辑分组 + 定制下拉框（可选已有、可直接新增） -->
              <custom-select
                v-model:value="form.groupName"
                data-testid="pipeline-group"
                :max-length="50"
                :data="groupList"
                :input-placeholder="$t('i18n_bd0362bed3')"
                :select-placeholder="$t('i18n_3e8c9c54ee')"
              >
                <template #suffix>
                  <a-tooltip>
                    <template #title>
                      <div>{{ $t('i18n_bd7c7abc8c') }}</div>
                    </template>
                    <QuestionCircleOutlined />
                  </a-tooltip>
                </template>
              </custom-select>
            </a-form-item>
          </a-col>
        </a-row>
      </adaptive-form>

      <!-- 配置方式：编排（画布 + 分步表单）或以 YAML 为准；两者是同一份定义的两种写法 -->
      <div class="config-view-switch" data-testid="pipeline-view-switch">
        <a-segmented v-model:value="viewMode" :options="viewModeOptions" @change="onViewModeChange" />
        <span class="view-tip" data-testid="pipeline-view-tip">{{ viewModeTip }}</span>
      </div>

      <!-- 步骤指示器：把「仓库源 / 事件通知 / 阶段编排」分开，避免一屏堆到底（参照在线构建编辑页） -->
      <a-steps
        v-if="!yamlMode"
        :current="stepsCurrent"
        size="small"
        class="editor-steps"
        :items="stepsItems"
        data-testid="pipeline-steps"
        @change="handleStepChange"
      />

      <!-- 失效引用：引用的对象已被删除时，进入编辑页就给出可定位的提示（不再只弹后端「无效的仓库信息」） -->
      <a-alert
        v-if="refIssues.length"
        type="warning"
        show-icon
        class="ref-invalid-alert"
        data-testid="pipeline-ref-invalid-alert"
        :message="$t('i18n_pipeline_ref_invalid_tip')"
        :description="refIssueText(refIssues)"
      />

      <!-- 步骤 1：仓库源 -->
      <div v-show="!yamlMode && stepsCurrent === 0" data-testid="pipeline-step-source">
        <a-card :title="$t('i18n_pipeline_source_title')" size="small" class="block">
          <template #extra>
            <a-button type="primary" data-testid="pipeline-add-source" @click="addSource">
              <PlusOutlined />
              {{ $t('i18n_pipeline_source_add') }}
            </a-button>
          </template>
          <div class="card-hint">{{ $t('i18n_pipeline_source_tip') }}</div>
          <div v-if="!sources.length" class="empty-hint">{{ $t('i18n_pipeline_source_empty') }}</div>
          <div v-for="(source, index) in sources" :key="source.key" class="source-card">
            <div class="source-head">
              <b>{{ $t('i18n_pipeline_source_index', { index: index + 1 }) }}</b>
              <a-button size="small" type="primary" danger @click="removeSource(index)">
                <DeleteOutlined />
                {{ $t('i18n_2f4aaddde3') }}
              </a-button>
            </div>
            <div
              v-if="sourceIssues(source.id).length"
              class="ref-invalid-tip"
              :data-testid="'pipeline-source-ref-invalid-' + index"
            >
              {{ $t('i18n_pipeline_ref_source_missing') }}：{{ refIssueText(sourceIssues(source.id)) }}
            </div>
            <a-form layout="vertical" class="source-form">
              <a-row :gutter="12">
                <a-col :xs="24" :sm="24" :md="6">
                  <a-form-item :label="$t('i18n_pipeline_source_id')">
                    <a-input v-model:value="source.id" :placeholder="$t('i18n_pipeline_source_id_placeholder')" />
                  </a-form-item>
                </a-col>
                <a-col :xs="24" :sm="24" :md="12">
                  <a-form-item :label="$t('i18n_pipeline_build_repo')">
                    <a-select
                      v-model:value="source.repoId"
                      style="width: 100%"
                      show-search
                      option-filter-prop="label"
                      :options="repoOptions"
                      :loading="repoLoading"
                      :placeholder="$t('i18n_pipeline_repo_placeholder')"
                      :data-testid="'pipeline-source-repo-' + index"
                      @change="() => onRepoChange(source)"
                    />
                  </a-form-item>
                </a-col>
                <a-col :xs="24" :sm="24" :md="6">
                  <a-form-item :label="$t('i18n_pipeline_source_mount')" :help="$t('i18n_pipeline_source_mount_locked')">
                    <a-input :value="sourceMount(source)" readonly />
                  </a-form-item>
                </a-col>
              </a-row>
              <a-row :gutter="12">
                <a-col :xs="24" :sm="24" :md="4">
                  <a-form-item :label="$t('i18n_pipeline_ref_type')">
                    <a-select v-model:value="source.refType" :options="refTypeOptions" />
                  </a-form-item>
                </a-col>
                <a-col :xs="24" :sm="24" :md="14">
                  <a-form-item
                    :label="source.refType === 'tag' ? $t('i18n_pipeline_ref_tag') : $t('i18n_pipeline_ref_branch')"
                  >
                    <a-select
                      v-model:value="source.refName"
                      style="width: 100%"
                      show-search
                      allow-clear
                      :disabled="!source.repoId"
                      :options="refOptions(source)"
                      :loading="!!branchLoading[source.repoId]"
                      :placeholder="
                        source.repoId ? $t('i18n_pipeline_ref_placeholder') : $t('i18n_pipeline_ref_need_repo')
                      "
                      :not-found-content="branchLoading[source.repoId] ? $t('i18n_pipeline_branch_loading') : undefined"
                    >
                      <template #suffixIcon>
                        <ReloadOutlined @click="source.repoId && loadBranches(source.repoId, true)" />
                      </template>
                    </a-select>
                  </a-form-item>
                </a-col>
                <a-col :xs="24" :sm="24" :md="6">
                  <a-form-item :label="$t('i18n_0253279fb8')">
                    <a-input-number
                      v-model:value="source.cloneDepth"
                      style="width: 100%"
                      :min="0"
                      :placeholder="$t('i18n_pipeline_clone_depth_placeholder')"
                    />
                  </a-form-item>
                </a-col>
              </a-row>
            </a-form>
          </div>
        </a-card>
      </div>

      <!-- 步骤 2：阶段编排 + 配置 -->
      <div
        v-show="!yamlMode && stepsCurrent === 1"
        class="step-pane step-pane-stages"
        data-testid="pipeline-step-stages"
      >
        <!-- 阶段不完整时进页面就提示，而不是等到点保存才被拒：历史数据（早期由接口写入）也能一眼看到问题 -->
        <a-alert
          v-if="invalidStageList.length"
          type="warning"
          show-icon
          class="stage-warning"
          data-testid="pipeline-stage-invalid-alert"
          :message="$t('i18n_pipeline_stage_invalid_open', { count: invalidStageList.length })"
        >
          <template #description>
            <a-space wrap>
              <a-tag
                v-for="item in invalidStageList"
                :key="item.key"
                color="red"
                class="invalid-stage-tag"
                @click="locateStage(item)"
              >
                {{ (item.name || item.id) + ' - ' + stageInvalidReason(item) }}
              </a-tag>
            </a-space>
          </template>
        </a-alert>
        <div ref="stageLayout" class="stage-layout block">
          <a-card
            v-show="!canvasCollapsed"
            :title="$t('i18n_pipeline_stage_title')"
            size="small"
            class="stage-canvas-card"
          >
            <template #extra>
              <a-space>
                <a-dropdown trigger="click">
                  <a-button type="primary" data-testid="pipeline-add-stage">
                    <PlusOutlined />
                    {{ $t('i18n_pipeline_stage_add') }}
                  </a-button>
                  <template #overlay>
                    <a-menu @click="({ key }) => addStage(key)">
                      <a-menu-item key="BUILD" data-testid="pipeline-add-stage-exec">
                        {{ $t('i18n_pipeline_stage_type_exec') }}
                      </a-menu-item>
                      <a-menu-item key="RELEASE" data-testid="pipeline-add-stage-release">
                        {{ $t('i18n_pipeline_stage_type_release') }}
                      </a-menu-item>
                      <a-menu-item key="NOTIFY" data-testid="pipeline-add-stage-notify">
                        {{ $t('i18n_pipeline_stage_type_notify') }}
                      </a-menu-item>
                    </a-menu>
                  </template>
                </a-dropdown>
                <!-- 「收起/展开阶段配置」只保留分割线上的按钮（pipeline-toggle-config）：
                     卡片头部再放一个会让同一个动作出现两个入口，且头部那个没做「画布/配置互斥」 -->
              </a-space>
            </template>
            <div class="canvas-wrap">
              <PipelineCanvas
                v-if="stages.length"
                :stages="stages"
                :selected="selectedIndex"
                @select="(index) => (selectedIndex = index)"
                @reorder="onReorder"
              />
              <a-empty v-else :image="Empty.PRESENTED_IMAGE_SIMPLE" :description="$t('i18n_pipeline_stage_empty')">
                <a-button type="primary" @click="addStage('BUILD')">{{ $t('i18n_pipeline_stage_add') }}</a-button>
              </a-empty>
            </div>
            <div class="canvas-tip">{{ $t('i18n_pipeline_canvas_tip') }}</div>
          </a-card>
          <!-- 可拖拽分割线：拖拽改宽、双击复位；两侧按钮分别折叠/展开「阶段编排」「阶段配置」 -->
          <div
            class="stage-splitter"
            :title="$t('i18n_pipeline_config_splitter_tip')"
            data-testid="pipeline-config-splitter"
            @mousedown.prevent="startResizeConfig"
            @dblclick="resetConfigWidth"
          >
            <button
              type="button"
              class="stage-splitter-btn"
              :title="canvasCollapsed ? $t('i18n_pipeline_canvas_expand') : $t('i18n_pipeline_canvas_collapse')"
              data-testid="pipeline-toggle-canvas"
              @mousedown.stop.prevent
              @click.stop.prevent="toggleCanvas"
            >
              <MenuUnfoldOutlined v-if="canvasCollapsed" />
              <MenuFoldOutlined v-else />
            </button>
            <span class="stage-splitter-bar"></span>
            <button
              type="button"
              class="stage-splitter-btn"
              :title="configCollapsed ? $t('i18n_pipeline_stage_expand') : $t('i18n_pipeline_stage_collapse')"
              data-testid="pipeline-toggle-config"
              @mousedown.stop.prevent
              @click.stop.prevent="toggleConfig"
            >
              <MenuUnfoldOutlined v-if="configCollapsed" />
              <MenuFoldOutlined v-else />
            </button>
          </div>
          <a-card
            v-show="!configCollapsed"
            :title="$t('i18n_pipeline_stage_config')"
            size="small"
            class="stage-config-card"
            :style="configCardStyle"
          >
            <template #extra>
              <a-space v-if="current && current.id">
                <a-button :disabled="selectedIndex <= 0" @click="moveStage(-1)">{{ $t('i18n_315eacd193') }}</a-button>
                <a-button :disabled="selectedIndex >= stages.length - 1" @click="moveStage(1)">{{
                  $t('i18n_17acd250da')
                }}</a-button>
                <a-popconfirm :title="$t('i18n_pipeline_stage_remove_confirm')" @confirm="removeStage(selectedIndex)">
                  <a-button danger data-testid="pipeline-stage-remove">{{ $t('i18n_2f4aaddde3') }}</a-button>
                </a-popconfirm>
              </a-space>
            </template>
            <a-alert
              v-if="current && current.id && stageIssues(current.id).length"
              type="warning"
              show-icon
              class="ref-invalid-stage"
              data-testid="pipeline-stage-ref-invalid"
              :message="$t('i18n_pipeline_ref_stage_missing')"
              :description="refIssueText(stageIssues(current.id))"
            />
            <a-empty
              v-if="!current || !current.id"
              :image="Empty.PRESENTED_IMAGE_SIMPLE"
              :description="$t('i18n_pipeline_stage_select_tip')"
            />
            <adaptive-form
              v-else
              class="stage-form"
              :inline-min-width="420"
              :tight-width="620"
              :label-width="112"
              :label-width-tight="88"
            >
              <a-row :gutter="8">
                <a-col :span="24">
                  <a-form-item :label="$t('i18n_pipeline_stage_name')">
                    <a-input
                      v-model:value="current.name"
                      data-testid="pipeline-stage-name"
                      :max-length="50"
                      :placeholder="$t('i18n_pipeline_stage_name_placeholder')"
                    />
                  </a-form-item>
                </a-col>
                <a-col :span="24">
                  <a-form-item :label="$t('i18n_pipeline_stage_key')">
                    <a-input
                      v-model:value="current.id"
                      :max-length="40"
                      :placeholder="$t('i18n_pipeline_stage_key_placeholder')"
                    />
                  </a-form-item>
                </a-col>
                <a-col :span="24">
                  <a-form-item :label="$t('i18n_pipeline_stage_enabled')">
                    <a-switch v-model:checked="current.enabled" data-testid="pipeline-stage-enabled" />
                  </a-form-item>
                </a-col>
                <a-col :span="24">
                  <a-form-item :label="$t('i18n_pipeline_stage_fail_fast')">
                    <a-radio-group v-model:value="current.failFast">
                      <a-radio :value="true">{{ $t('i18n_pipeline_stage_fail_fast_on') }}</a-radio>
                      <a-radio :value="false">{{ $t('i18n_pipeline_stage_fail_fast_off') }}</a-radio>
                    </a-radio-group>
                  </a-form-item>
                </a-col>
              </a-row>

              <a-form-item :label="$t('i18n_pipeline_env_vars')" :help="$t('i18n_pipeline_env_vars_tip')">
                <a-space wrap>
                  <a-popover trigger="click" placement="rightTop" :title="$t('i18n_pipeline_env_vars')">
                    <template #content>
                      <a-table
                        size="small"
                        bordered
                        :pagination="false"
                        row-key="name"
                        :columns="envVarColumns"
                        :data-source="envVariableList"
                        :scroll="{ x: 520 }"
                        class="env-var-table"
                      />
                    </template>
                    <a-button type="link" size="small">
                      <InfoCircleOutlined />
                      {{ $t('i18n_pipeline_env_vars_view') }}
                    </a-button>
                  </a-popover>
                </a-space>
              </a-form-item>

              <!-- 执行（构建产物 / 仅命令）:同一个执行器,是否产出产物由开关决定,数据层仍是 BUILD/COMMAND 两个枚举值 -->
              <template v-if="current.type === 'BUILD' || current.type === 'COMMAND'">
                <a-divider orientation="left">{{ $t('i18n_17a74824de') }}</a-divider>
                <a-form-item
                  :label="$t('i18n_pipeline_stage_artifact_toggle')"
                  :help="$t('i18n_pipeline_stage_artifact_toggle_help')"
                >
                  <a-switch
                    :checked="current.type === 'BUILD'"
                    data-testid="pipeline-stage-artifact-toggle"
                    @change="(checked) => setStageArtifact(current, checked)"
                  />
                </a-form-item>
                <a-form-item :label="$t('i18n_pipeline_executor')">
                  <a-radio-group v-model:value="current.executor">
                    <a-radio value="local">{{ $t('i18n_pipeline_executor_local') }}</a-radio>
                    <a-radio value="container">{{ $t('i18n_pipeline_executor_container') }}</a-radio>
                    <a-radio value="node">{{ $t('i18n_pipeline_executor_node') }}</a-radio>
                  </a-radio-group>
                </a-form-item>
                <a-form-item v-if="current.executor === 'container'" :label="$t('i18n_3477228591')">
                  <a-auto-complete
                    v-model:value="current.image"
                    :options="dockerTagOptions"
                    :placeholder="$t('i18n_pipeline_image_placeholder')"
                    style="width: 100%"
                  />
                </a-form-item>
                <template v-if="current.executor === 'node'">
                  <a-form-item :label="$t('i18n_pipeline_build_node')">
                    <a-select
                      v-model:value="current.nodeId"
                      show-search
                      option-filter-prop="label"
                      :options="nodeOptions"
                      :placeholder="$t('i18n_pipeline_build_node')"
                      data-testid="pipeline-stage-node"
                    />
                  </a-form-item>
                  <a-form-item :label="$t('i18n_pipeline_build_repo')">
                    <a-select
                      v-model:value="current.repoId"
                      style="width: 100%"
                      show-search
                      option-filter-prop="label"
                      :options="repoOptions"
                      :placeholder="$t('i18n_pipeline_repo_placeholder')"
                      data-testid="pipeline-stage-repo"
                      @change="() => onRepoChange(current)"
                    />
                  </a-form-item>
                  <a-form-item :label="$t('i18n_pipeline_ref')">
                    <a-row :gutter="8">
                      <a-col :span="9">
                        <a-select v-model:value="current.refType" style="width: 100%" :options="refTypeOptions" />
                      </a-col>
                      <a-col :span="15">
                        <a-select
                          v-model:value="current.refName"
                          style="width: 100%"
                          show-search
                          allow-clear
                          :disabled="!current.repoId"
                          :options="refOptions(current)"
                          :loading="!!branchLoading[current.repoId]"
                          :placeholder="
                            current.repoId ? $t('i18n_pipeline_ref_placeholder') : $t('i18n_pipeline_ref_need_repo')
                          "
                          data-testid="pipeline-stage-ref"
                        />
                      </a-col>
                    </a-row>
                  </a-form-item>
                  <a-form-item :label="$t('i18n_c972010694')">
                    <a-input
                      v-model:value="current.resultDirFile"
                      :placeholder="$t('i18n_pipeline_result_dir_placeholder')"
                      data-testid="pipeline-stage-result-dir"
                    />
                  </a-form-item>
                </template>
                <a-form-item v-else :label="$t('i18n_pipeline_work_dir')" :help="$t('i18n_pipeline_work_dir_tip')">
                  <a-select
                    v-model:value="current.cwd"
                    style="width: 100%"
                    allow-clear
                    show-search
                    :options="workDirOptions"
                    :placeholder="$t('i18n_pipeline_work_dir_placeholder')"
                  />
                </a-form-item>
                <a-form-item :label="$t('i18n_c2ee58c247')">
                  <code-editor
                    v-model:content="current.run"
                    :show-tool="false"
                    :options="{ mode: 'shell' }"
                    height="clamp(180px, 34vh, 420px)"
                    :placeholder="$t('i18n_pipeline_command_placeholder')"
                  />
                </a-form-item>
                <a-form-item v-if="current.type === 'BUILD'" :label="$t('i18n_c972010694')">
                  <a-select
                    v-model:value="current.outputs"
                    mode="tags"
                    :open="false"
                    :placeholder="$t('i18n_pipeline_outputs_placeholder')"
                    style="width: 100%"
                  />
                </a-form-item>
                <a-form-item :label="$t('i18n_3867e350eb')">
                  <a-textarea
                    v-model:value="current.env"
                    :auto-size="{ minRows: 3, maxRows: 8 }"
                    :placeholder="$t('i18n_pipeline_env_placeholder')"
                  />
                </a-form-item>
                <a-form-item :label="$t('i18n_pipeline_attach_env')" :help="$t('i18n_pipeline_attach_env_help')">
                  <a-input
                    v-model:value="current.attachEnv"
                    placeholder=".env,conf/build.env"
                    data-testid="pipeline-stage-attach-env"
                  />
                </a-form-item>
                <a-form-item
                  v-if="current.executor !== 'node'"
                  :label="$t('i18n_pipeline_exec_mode')"
                  :help="$t('i18n_pipeline_exec_mode_help')"
                >
                  <a-select
                    v-model:value="current.commandExecMode"
                    style="width: 100%"
                    data-testid="pipeline-stage-exec-mode"
                  >
                    <a-select-option value="default">{{ $t('i18n_18c63459a2') }}</a-select-option>
                    <a-select-option value="apache_exec">{{ $t('i18n_c9daf4ad6b') }}</a-select-option>
                  </a-select>
                </a-form-item>
              </template>

              <!-- 发布 -->
              <template v-if="current.type === 'RELEASE'">
                <a-divider orientation="left">{{ $t('i18n_f98994f7ec') }}</a-divider>
                <a-form-item :label="$t('i18n_pipeline_release_from')">
                  <a-select
                    v-model:value="current.from"
                    allow-clear
                    :options="artifactStageOptions"
                    :placeholder="$t('i18n_pipeline_release_from_tip')"
                  />
                </a-form-item>
                <a-form-item :label="$t('i18n_pipeline_release_strategy')">
                  <a-radio-group v-model:value="current.parallel">
                    <a-radio :value="false">{{ $t('i18n_pipeline_release_seq') }}</a-radio>
                    <a-radio :value="true">{{ $t('i18n_pipeline_release_parallel_label') }}</a-radio>
                  </a-radio-group>
                </a-form-item>
                <a-form-item :label="$t('i18n_pipeline_release_strict')">
                  <a-switch v-model:checked="current.strictlyEnforce" />
                </a-form-item>
                <a-form-item :label="$t('i18n_pipeline_release_exclude')">
                  <a-input
                    v-model:value="current.excludeReleaseAnt"
                    :placeholder="$t('i18n_pipeline_release_exclude_tip')"
                  />
                </a-form-item>
                <a-form-item :label="$t('i18n_pipeline_release_targets')" :help="$t('i18n_pipeline_target_file_storage_tip')">
                  <div class="target-list">
                    <div v-for="(target, ti) in current.targets" :key="ti" class="target-card">
                      <div class="target-head">
                        <a-select
                          v-model:value="target.method"
                          style="width: 160px"
                          :options="methodOptions"
                          :data-testid="'pipeline-target-method-' + ti"
                          @change="() => onTargetMethodChange(target)"
                        />
                        <a-button type="text" danger @click="removeTarget(ti)">
                          <DeleteOutlined />
                        </a-button>
                      </div>
                      <div class="target-form">
                        <!-- 版本快照：只对「节点分发 / 项目 / SSH 项目」可用（ADR-0027），其余方式置灰并说明原因 -->
                        <a-form-item
                          :label="$t('i18n_pipeline_target_version_snapshot')"
                          :help="
                            [1, 2, 7].includes(target.method)
                              ? $t('i18n_pipeline_target_version_snapshot_help')
                              : $t('i18n_pipeline_target_version_snapshot_unsupported')
                          "
                        >
                          <a-space>
                            <a-switch
                              v-model:checked="target.versionSnapshot"
                              :disabled="![1, 2, 7].includes(target.method)"
                              :data-testid="'pipeline-target-version-snapshot-' + ti"
                            />
                            <a-input-number
                              v-model:value="target.versionKeepCount"
                              :min="1"
                              :disabled="![1, 2, 7].includes(target.method) || !target.versionSnapshot"
                              :placeholder="$t('i18n_pipeline_target_version_keep')"
                              style="width: 160px"
                            />
                          </a-space>
                        </a-form-item>
                        <!-- 节点分发 -->
                        <template v-if="target.method === 1">
                          <a-form-item :label="$t('i18n_pipeline_target_dispatch')">
                            <a-select
                              v-model:value="target.targetId"
                              show-search
                              option-filter-prop="label"
                              :options="dispatchOptions"
                              :placeholder="$t('i18n_pipeline_target_dispatch')"
                            />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_target_secondary_dir')">
                            <a-input
                              v-model:value="target.secondaryDirectory"
                              :placeholder="$t('i18n_pipeline_secondary_dir_placeholder')"
                            />
                          </a-form-item>
                        </template>
                        <!-- 项目 -->
                        <template v-if="target.method === 2">
                          <a-form-item :label="$t('i18n_3bf3c0a8d6')">
                            <a-select
                              v-model:value="target.nodeId"
                              show-search
                              option-filter-prop="label"
                              :options="nodeOptions"
                              :placeholder="$t('i18n_pipeline_build_node')"
                              @change="() => loadProjects(target)"
                            />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_31ecc0e65b')">
                            <a-select
                              v-model:value="target.projectId"
                              show-search
                              option-filter-prop="label"
                              :options="projectOptions(target)"
                              :placeholder="$t('i18n_31ecc0e65b')"
                              :data-testid="'pipeline-target-project-' + ti"
                            />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_target_project_after_opt')">
                            <a-select
                              v-model:value="target.afterOpt"
                              :options="afterOptOptions"
                              :placeholder="$t('i18n_pipeline_after_opt_placeholder')"
                            />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_target_secondary_dir')">
                            <a-input
                              v-model:value="target.secondaryDirectory"
                              :placeholder="$t('i18n_pipeline_secondary_dir_placeholder')"
                            />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_target_clear_old')">
                            <a-switch v-model:checked="target.clearOld" />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_target_diff_sync')">
                            <a-switch v-model:checked="target.diffSync" :disabled="!target.clearOld" />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_target_close_first')">
                            <a-switch v-model:checked="target.closeFirst" />
                          </a-form-item>
                        </template>
                        <!-- SSH -->
                        <template v-if="target.method === 3">
                          <a-form-item :label="$t('i18n_pipeline_target_ssh')">
                            <a-select
                              v-model:value="target.ids"
                              mode="multiple"
                              show-search
                              option-filter-prop="label"
                              :options="sshOptions"
                              :placeholder="$t('i18n_pipeline_target_ssh')"
                            />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_dbb2df00cf')">
                            <a-auto-complete
                              v-model:value="target.releasePath"
                              :options="sshDirOptions(target)"
                              :placeholder="$t('i18n_pipeline_target_path_placeholder')"
                              style="width: 100%"
                            />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_e44f59f2d9')">
                            <code-editor
                              v-model:content="target.beforeCommand"
                              :show-tool="false"
                              :options="{ mode: 'shell' }"
                              height="clamp(120px, 22vh, 260px)"
                              :placeholder="$t('i18n_pipeline_before_command_placeholder')"
                            />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_923f8d2688')">
                            <code-editor
                              v-model:content="target.afterCommand"
                              :show-tool="false"
                              :options="{ mode: 'shell' }"
                              height="clamp(120px, 22vh, 260px)"
                              :placeholder="$t('i18n_pipeline_after_command_placeholder')"
                            />
                          </a-form-item>
                        </template>
                        <!-- 本地命令 -->
                        <template v-if="target.method === 4">
                          <a-form-item :label="$t('i18n_923f8d2688')">
                            <code-editor
                              v-model:content="target.afterCommand"
                              :show-tool="false"
                              :options="{ mode: 'shell' }"
                              height="clamp(120px, 22vh, 260px)"
                              :placeholder="$t('i18n_pipeline_after_command_placeholder')"
                              :data-testid="'pipeline-target-command-' + ti"
                            />
                          </a-form-item>
                        </template>
                        <!-- 容器镜像 -->
                        <template v-if="target.method === 5">
                          <a-form-item :label="$t('i18n_pipeline_docker_from_tag')">
                            <a-input v-model:value="target.docker.fromTag" placeholder="openjdk:8" />
                          </a-form-item>
                          <a-form-item label="Dockerfile">
                            <a-input v-model:value="target.docker.dockerfile" placeholder="Dockerfile" />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_docker_tag')">
                            <a-input v-model:value="target.docker.dockerTag" placeholder="app:latest" />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_docker_build_args')">
                            <a-input v-model:value="target.docker.dockerBuildArgs" placeholder="KEY=VALUE" />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_docker_labels')">
                            <a-input
                              v-model:value="target.docker.dockerImagesLabels"
                              :placeholder="$t('i18n_pipeline_docker_labels_placeholder')"
                            />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_docker_network')">
                            <a-auto-complete
                              v-model:value="target.docker.dockerImagesNetworkMode"
                              :options="networkOptions"
                              :placeholder="$t('i18n_pipeline_docker_network_placeholder')"
                            />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_docker_swarm')">
                            <a-select
                              v-model:value="target.docker.dockerSwarmId"
                              allow-clear
                              show-search
                              option-filter-prop="label"
                              :options="swarmOptions"
                              :placeholder="$t('i18n_pipeline_docker_swarm_placeholder')"
                            />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_docker_service')">
                            <a-input
                              v-model:value="target.docker.dockerSwarmServiceName"
                              :placeholder="$t('i18n_pipeline_docker_service_placeholder')"
                            />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_docker_push')">
                            <a-switch v-model:checked="target.docker.pushToRepository" />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_docker_push_after_delete')">
                            <a-switch
                              v-model:checked="target.docker.pushToRepositoryAfterDelete"
                              :disabled="!target.docker.pushToRepository"
                            />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_docker_pull')">
                            <a-switch v-model:checked="target.docker.dockerBuildPull" />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_docker_no_cache')">
                            <a-switch v-model:checked="target.docker.dockerNoCache" />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_docker_tag_increment')">
                            <a-switch v-model:checked="target.docker.dockerTagIncrement" />
                          </a-form-item>
                        </template>
                        <!-- FTP -->
                        <template v-if="target.method === 6">
                          <a-form-item :label="$t('i18n_pipeline_target_ftp')">
                            <a-select
                              v-model:value="target.ids"
                              mode="multiple"
                              show-search
                              option-filter-prop="label"
                              :options="ftpOptions"
                              :placeholder="$t('i18n_pipeline_target_ftp')"
                            />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_dbb2df00cf')">
                            <a-auto-complete
                              v-model:value="target.releaseFtpPath"
                              :options="ftpDirOptions(target)"
                              :placeholder="$t('i18n_pipeline_target_path_placeholder')"
                              style="width: 100%"
                            />
                          </a-form-item>
                        </template>
                        <!-- SSH 项目 -->
                        <template v-if="target.method === 7">
                          <a-form-item :label="$t('i18n_8215da30b4')">
                            <a-select
                              v-model:value="target.ids"
                              mode="multiple"
                              show-search
                              option-filter-prop="label"
                              :options="sshProjectOptions"
                              :placeholder="$t('i18n_8215da30b4')"
                            />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_923f8d2688')">
                            <code-editor
                              v-model:content="target.afterCommand"
                              :show-tool="false"
                              :options="{ mode: 'shell' }"
                              height="clamp(120px, 22vh, 260px)"
                              :placeholder="$t('i18n_pipeline_after_command_placeholder')"
                            />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_target_clear_old')">
                            <a-switch v-model:checked="target.clearOld" />
                          </a-form-item>
                        </template>
                        <!-- 文件中心 -->
                        <template v-if="target.method === 8">
                          <a-form-item :label="$t('i18n_pipeline_target_keep_day')">
                            <a-input-number
                              v-model:value="target.fileStorageKeepDay"
                              style="width: 100%"
                              :min="1"
                              :precision="0"
                              allow-clear
                              :placeholder="$t('i18n_pipeline_target_keep_day_placeholder')"
                              :data-testid="'pipeline-target-keep-day-' + ti"
                            />
                          </a-form-item>
                          <a-form-item :label="$t('i18n_pipeline_target_alias_code')">
                            <a-input
                              v-model:value="target.aliasCode"
                              :max-length="50"
                              :placeholder="$t('i18n_pipeline_target_alias_code_placeholder')"
                              :data-testid="'pipeline-target-alias-code-' + ti"
                            />
                          </a-form-item>
                        </template>
                      </div>
                    </div>
                    <a-button type="dashed" block data-testid="pipeline-add-target" @click="addTarget">
                      <PlusOutlined />
                      {{ $t('i18n_pipeline_target_add') }}
                    </a-button>
                  </div>
                </a-form-item>
              </template>

              <!-- 通知 -->
              <template v-if="current.type === 'NOTIFY'">
                <a-divider orientation="left">{{ $t('i18n_pipeline_stage_type_notify') }}</a-divider>
                <a-form-item :label="$t('i18n_pipeline_notify_scripts')">
                  <a-select
                    v-model:value="current.scripts"
                    mode="multiple"
                    show-search
                    option-filter-prop="label"
                    :options="scriptOptions"
                    :placeholder="$t('i18n_pipeline_notify_scripts')"
                    :data-testid="'pipeline-notify-scripts'"
                  />
                </a-form-item>
                <a-form-item :label="$t('i18n_pipeline_notify_event')">
                  <a-select
                    v-model:value="current.event"
                    :options="eventOptions"
                    :placeholder="$t('i18n_pipeline_notify_event_placeholder')"
                  />
                </a-form-item>
              </template>

              <a-alert
                v-if="!stageValid(current)"
                type="warning"
                show-icon
                class="stage-warning"
                :message="stageInvalidReason(current)"
              />
            </adaptive-form>
          </a-card>
        </div>
      </div>
      <!-- 步骤 3：运行选项（定时 / 缓存 / 差异构建 / 产物与记录保留；默认全关，与升级前行为一致） -->
      <div v-show="!yamlMode && stepsCurrent === 2" data-testid="pipeline-step-options">
        <a-card :title="$t('i18n_pipeline_options_title')" size="small" class="block options-card">
          <div class="card-hint">{{ $t('i18n_pipeline_options_tip') }}</div>
          <!-- 标签布局与「阶段配置」同一套：容器可拖拽，标签列按像素走 adaptive-form；
               分组用分割线，一行一组字段，禁用项在 help 里写清原因与出路。
               本步骤字段名最长 6 字（产物保留天数），窄档仍给 112px，避免窄容器下标签折成两行 -->
          <adaptive-form class="options-form" :inline-min-width="420" :label-width="112" :label-width-tight="112">
            <a-divider orientation="left">{{ $t('i18n_pipeline_options_group_trigger') }}</a-divider>
            <a-row :gutter="16">
              <a-col :xs="24" :md="12">
                <a-form-item
                  :label="$t('i18n_pipeline_option_cron')"
                  :help="$canExecute() === false ? $t('i18n_64e45f7cc4') : $t('i18n_pipeline_option_cron_help')"
                >
                  <a-space>
                    <a-input
                      v-model:value="options.autoBuildCron"
                      :placeholder="'0 0 2 * * ?'"
                      :disabled="$canExecute() === false"
                      data-testid="pipeline-option-cron"
                    />
                    <a-button
                      v-if="$canExecute() === false && options.autoBuildCron"
                      size="small"
                      @click="() => (options.autoBuildCron = '')"
                    >
                      {{ $t('i18n_288f0c404c') }}
                    </a-button>
                  </a-space>
                </a-form-item>
              </a-col>
              <a-col :xs="24" :md="12">
                <a-form-item :label="$t('i18n_pipeline_option_cache')" :help="$t('i18n_pipeline_option_cache_help')">
                  <a-switch v-model:checked="options.cacheBuild" data-testid="pipeline-option-cache" />
                </a-form-item>
              </a-col>
            </a-row>

            <a-divider orientation="left">{{ $t('i18n_pipeline_options_group_diff') }}</a-divider>
            <a-form-item :label="$t('i18n_pipeline_option_diff')" :help="$t('i18n_pipeline_option_diff_help')">
              <a-switch v-model:checked="options.checkRepositoryDiff" data-testid="pipeline-option-diff" />
            </a-form-item>
            <a-row :gutter="16">
              <a-col :xs="24" :md="12">
                <a-form-item
                  :label="$t('i18n_pipeline_option_diff_include')"
                  :help="
                    options.checkRepositoryDiff
                      ? $t('i18n_diff_include_desc')
                      : $t('i18n_pipeline_option_diff_path_disabled')
                  "
                >
                  <a-input
                    v-model:value="options.diffIncludePath"
                    :disabled="!options.checkRepositoryDiff"
                    placeholder="/modules/**"
                  />
                </a-form-item>
              </a-col>
              <a-col :xs="24" :md="12">
                <a-form-item
                  :label="$t('i18n_pipeline_option_diff_exclude')"
                  :help="
                    options.checkRepositoryDiff
                      ? $t('i18n_diff_exclude_desc')
                      : $t('i18n_pipeline_option_diff_path_disabled')
                  "
                >
                  <a-input
                    v-model:value="options.diffExcludePath"
                    :disabled="!options.checkRepositoryDiff"
                    placeholder="/**/*.md"
                  />
                </a-form-item>
              </a-col>
            </a-row>

            <a-divider orientation="left">{{ $t('i18n_pipeline_options_group_retention') }}</a-divider>
            <a-form-item
              :label="$t('i18n_pipeline_option_save_file')"
              :help="$t('i18n_pipeline_option_save_file_help')"
            >
              <a-switch v-model:checked="options.saveBuildFile" data-testid="pipeline-option-save-file" />
            </a-form-item>
            <a-row :gutter="16">
              <a-col :xs="24" :md="8">
                <a-form-item :label="$t('i18n_pipeline_option_keep_day')">
                  <a-input-number v-model:value="options.resultKeepDay" :min="0" class="option-number" />
                </a-form-item>
              </a-col>
              <a-col :xs="24" :md="8">
                <a-form-item :label="$t('i18n_pipeline_option_keep_count')">
                  <a-input-number v-model:value="options.resultKeepCount" :min="0" class="option-number" />
                </a-form-item>
              </a-col>
              <a-col :xs="24" :md="8">
                <a-form-item :label="$t('i18n_pipeline_option_max_history')">
                  <a-input-number v-model:value="options.maxHistoryCount" :min="0" class="option-number" />
                </a-form-item>
              </a-col>
            </a-row>
            <div class="field-tip option-tip">{{ $t('i18n_pipeline_option_retention_zero') }}</div>
          </adaptive-form>
        </a-card>
      </div>

      <!-- 步骤 4：事件通知（Hooks） -->
      <div v-show="!yamlMode && stepsCurrent === 3" data-testid="pipeline-step-hooks">
        <a-alert
          v-if="hookIssues().length"
          type="warning"
          show-icon
          class="ref-invalid-hook"
          data-testid="pipeline-hook-ref-invalid"
          :message="$t('i18n_pipeline_ref_hook_missing')"
          :description="refIssueText(hookIssues())"
        />
        <a-card :title="$t('i18n_pipeline_hooks_title')" size="small" class="block hooks-card">
          <div class="card-hint">{{ $t('i18n_pipeline_hooks_tip') }}</div>

          <a-divider orientation="left">{{ $t('i18n_pipeline_hook_scripts') }}</a-divider>
          <a-alert
            v-if="!serverScriptLoading && !serverScripts.length"
            type="info"
            show-icon
            class="hook-alert"
            :message="$t('i18n_pipeline_hook_script_empty')"
          />
          <div v-if="!hooks.scripts.length" class="empty-hint">{{ $t('i18n_pipeline_hooks_empty') }}</div>
          <div
            v-for="(hook, hi) in hooks.scripts"
            :key="hook.key"
            class="hook-card"
            :class="{ 'hook-card-invalid': !scriptHookValid(hook) }"
          >
            <div class="hook-head">
              <b>{{ $t('i18n_pipeline_hook_script_index', { index: hi + 1 }) }}</b>
              <a-space>
                <span class="hook-switch-label">{{ $t('i18n_pipeline_hook_enabled') }}</span>
                <a-switch
                  v-model:checked="hook.enabled"
                  size="small"
                  :data-testid="'pipeline-hook-script-enabled-' + hi"
                />
                <a-button size="small" type="text" danger @click="removeHookScript(hi)">
                  <DeleteOutlined />
                  {{ $t('i18n_2f4aaddde3') }}
                </a-button>
              </a-space>
            </div>
            <a-form layout="vertical" class="hook-form">
              <a-row :gutter="12">
                <a-col :xs="24" :sm="12">
                  <a-form-item :label="$t('i18n_pipeline_hook_events')">
                    <a-select
                      v-model:value="hook.events"
                      mode="multiple"
                      allow-clear
                      :max-tag-count="2"
                      :options="hookEventOptions"
                      :placeholder="$t('i18n_pipeline_hook_events_placeholder')"
                      :data-testid="'pipeline-hook-script-events-' + hi"
                      @change="(value) => onHookEventsChange(hook, value)"
                    />
                  </a-form-item>
                </a-col>
                <a-col :xs="24" :sm="12">
                  <a-form-item :label="$t('i18n_pipeline_hook_script')">
                    <a-select
                      v-model:value="hook.scriptId"
                      show-search
                      allow-clear
                      option-filter-prop="label"
                      :options="serverScriptOptions"
                      :placeholder="$t('i18n_pipeline_hook_script_placeholder')"
                      :not-found-content="$t('i18n_pipeline_hook_script_empty')"
                      :data-testid="'pipeline-hook-script-id-' + hi"
                    />
                  </a-form-item>
                </a-col>
              </a-row>
              <div v-if="!scriptHookValid(hook)" class="hook-error">{{ scriptHookReason(hook) }}</div>
            </a-form>
          </div>
          <a-button
            type="dashed"
            block
            data-testid="pipeline-add-hook-script"
            :disabled="!serverScripts.length"
            @click="addHookScript"
          >
            <PlusOutlined />
            {{ $t('i18n_pipeline_hook_script_add') }}
          </a-button>
          <div v-if="!serverScripts.length" class="field-tip">{{ $t('i18n_pipeline_hook_script_disabled_tip') }}</div>

          <a-divider orientation="left">{{ $t('i18n_pipeline_hook_webhook') }}</a-divider>
          <div
            v-for="(hook, hi) in hooks.webhooks"
            :key="hook.key"
            class="hook-card"
            :class="{ 'hook-card-invalid': !webhookHookValid(hook) }"
          >
            <div class="hook-head">
              <b>{{ $t('i18n_pipeline_hook_webhook_index', { index: hi + 1 }) }}</b>
              <a-space>
                <span class="hook-switch-label">{{ $t('i18n_pipeline_hook_enabled') }}</span>
                <a-switch
                  v-model:checked="hook.enabled"
                  size="small"
                  :data-testid="'pipeline-hook-webhook-enabled-' + hi"
                />
                <a-button size="small" type="text" danger @click="removeHookWebhook(hi)">
                  <DeleteOutlined />
                  {{ $t('i18n_2f4aaddde3') }}
                </a-button>
              </a-space>
            </div>
            <a-form layout="vertical" class="hook-form">
              <a-row :gutter="12">
                <a-col :xs="24" :sm="10">
                  <a-form-item :label="$t('i18n_pipeline_hook_url')">
                    <a-input
                      v-model:value="hook.url"
                      :max-length="500"
                      :placeholder="$t('i18n_pipeline_hook_url_placeholder')"
                      :data-testid="'pipeline-hook-webhook-url-' + hi"
                    />
                  </a-form-item>
                </a-col>
                <a-col :xs="24" :sm="8">
                  <a-form-item :label="$t('i18n_pipeline_hook_events')">
                    <a-select
                      v-model:value="hook.events"
                      mode="multiple"
                      allow-clear
                      :max-tag-count="2"
                      :options="hookEventOptions"
                      :placeholder="$t('i18n_pipeline_hook_events_placeholder')"
                      :data-testid="'pipeline-hook-webhook-events-' + hi"
                      @change="(value) => onHookEventsChange(hook, value)"
                    />
                  </a-form-item>
                </a-col>
                <a-col :xs="12" :sm="3">
                  <a-form-item :label="$t('i18n_pipeline_hook_method')">
                    <a-select v-model:value="hook.method" :options="hookMethodOptions" />
                  </a-form-item>
                </a-col>
                <a-col :xs="12" :sm="3">
                  <a-form-item :label="$t('i18n_pipeline_hook_body_type')">
                    <a-select
                      v-model:value="hook.bodyType"
                      :options="hookBodyTypeOptions"
                      :disabled="hook.method === 'GET'"
                    />
                  </a-form-item>
                </a-col>
              </a-row>
              <a-form-item :label="$t('i18n_pipeline_hook_headers')">
                <a-textarea
                  v-model:value="hook.headers"
                  :auto-size="{ minRows: 2, maxRows: 6 }"
                  :placeholder="$t('i18n_pipeline_hook_headers_placeholder')"
                />
              </a-form-item>
              <div v-if="!webhookHookValid(hook)" class="hook-error">{{ webhookHookReason(hook) }}</div>
            </a-form>
          </div>
          <a-button type="dashed" block data-testid="pipeline-add-hook-webhook" @click="addHookWebhook">
            <PlusOutlined />
            {{ $t('i18n_pipeline_hook_webhook_add') }}
          </a-button>
        </a-card>
      </div>

      <!-- YAML 配置：与编排视图同源，改 YAML 等于改画布与表单，保存时由服务端按 YAML 编译定义 -->
      <div v-if="yamlMode" class="step-pane" data-testid="pipeline-yaml-pane">
        <PipelineYamlEditor
          v-model:content="yamlText"
          :repos="repos"
          :notice="yamlRegenerated"
          @parsed="onYamlParsed"
          @refresh="regenerateYaml(true)"
          @input="onYamlInput"
        />
      </div>
    </a-spin>
  </div>
</template>

<script>
import { message, Empty } from 'ant-design-vue'
import {
  getPipelineGet,
  savePipeline,
  getPipelineGroupAll,
  getPipelineRefIntegrity,
  pipelineHookEventCodes,
  pipelineYamlLoad,
  pipelineYamlParse,
  pipelineYamlDump
} from '@/api/pipeline'
import { getRepositoryList, getSharedRepositoryList } from '@/api/repository'
import { getBuildNodeList, getBranchList, releaseMethodMap } from '@/api/build-info'
import { getSshListAll } from '@/api/ssh'
import { getSshProjectList } from '@/api/ssh-project'
import { getDishPatchListAll, afterOptList } from '@/api/dispatch'
import { getFtpListAll } from '@/api/ftp'
import { dockerAllTag } from '@/api/docker-api'
import { dockerSwarmListAll } from '@/api/docker-swarm'
import axios from '@/api/config'
import PipelineCanvas from './PipelineCanvas.vue'
import PipelineYamlEditor from './PipelineYamlEditor.vue'
import AdaptiveForm from '@/components/adaptiveForm/index.vue'

let seed = 0
const nextKey = () => ++seed

const createDocker = () => ({
  fromTag: '',
  dockerfile: 'Dockerfile',
  dockerTag: '',
  dockerBuildArgs: '',
  dockerImagesLabels: '',
  dockerImagesNetworkMode: 'bridge',
  dockerSwarmId: undefined,
  dockerSwarmServiceName: '',
  pushToRepository: false,
  pushToRepositoryAfterDelete: false,
  dockerBuildPull: false,
  dockerNoCache: false,
  dockerTagIncrement: false
})

const createTarget = () => ({
  method: 3,
  targetId: undefined,
  nodeId: undefined,
  projectId: undefined,
  ids: [],
  afterOpt: 0,
  secondaryDirectory: '',
  releasePath: '',
  releaseFtpPath: '',
  beforeCommand: '',
  afterCommand: '',
  clearOld: false,
  diffSync: false,
  closeFirst: false,
  // 文件中心（method 8）：保留天数留空即长期保留，别名码留空由服务端生成
  fileStorageKeepDay: undefined,
  aliasCode: '',
  docker: createDocker()
})

// 事件脚本行（type=script）：选择事件 + 一个服务端脚本
const createHookScript = () => ({
  key: nextKey(),
  events: [],
  scriptId: undefined,
  enabled: true
})

// Webhook 行（type=webhook）：地址 + 请求方式 + 请求体格式 + 事件 + 自定义请求头
const createHookWebhook = () => ({
  key: nextKey(),
  url: '',
  method: 'POST',
  bodyType: 'json',
  events: [],
  headers: '',
  enabled: true
})

export default {
  name: 'PipelineEdit',
  components: { PipelineCanvas, PipelineYamlEditor, AdaptiveForm },
  props: {
    id: { type: String, default: '' },
    // 当前步骤（与父级抽屉 footer 的「上一步 / 下一步」双向同步）
    editSteps: { type: Number, default: 0 }
  },
  emits: ['close', 'saved', 'update:editSteps'],
  data() {
    return {
      Empty,
      loading: false,
      saving: false,
      // 运行选项（optionsJson）：默认全关，与旧数据行为一致
      options: {
        autoBuildCron: '',
        checkRepositoryDiff: false,
        diffIncludePath: '',
        diffExcludePath: '',
        cacheBuild: false,
        saveBuildFile: true,
        resultKeepDay: 0,
        resultKeepCount: 0,
        maxHistoryCount: 0
      },
      configCollapsed: false,
      stepsCurrent: this.editSteps || 0,
      // 右侧「阶段配置」宽度（百分比）：可拖拽分割线调整并记住；窄屏可缩到 26%，双击分割线复位
      configWidth: this.readConfigWidth(),
      // 左右互斥折叠：canvasCollapsed 隐藏画布把宽度全给配置，configCollapsed 反之
      canvasCollapsed: false,
      stepsItems: [
        { title: this.$t('i18n_pipeline_source_title') },
        { title: this.$t('i18n_pipeline_stage_title') },
        // 运行选项是流水线级开关（定时/缓存/差异/保留），与「事件通知」是两件事：
        // 放在事件通知之前单列一步，避免被当成通知的一部分而漏配
        { title: this.$t('i18n_pipeline_options_title') },
        // 事件通知放最后：流程配好后的收尾动作（钩子是「运行结束后做什么」，不是流水线配置）
        { title: this.$t('i18n_pipeline_hooks_title') }
      ],
      form: { id: '', name: '', groupName: '' },
      // 配置方式：visual＝编排（画布 + 分步表单）| yaml＝以 YAML 原文为准（保存时由服务端编译成定义）
      viewMode: 'visual',
      yamlText: '',
      yamlLoading: false,
      // yamlText 是按哪一份编排状态生成的：编排侧一改动（指纹变化）就不再复用它，避免"切过去看到旧配置"
      yamlBaseFingerprint: '',
      // 刚从编排重新生成过 YAML（覆盖了旧文本/注释）时给一次提示
      yamlRegenerated: false,
      // 分组候选项（虚拟逻辑分组：后端按当前工作空间去重返回，不是独立管理的分组数据）
      groupList: [],
      sources: [],
      stages: [],
      selectedIndex: -1,
      repos: [],
      repoLoading: false,
      nodes: [],
      sshList: [],
      ftpList: [],
      dispatchList: [],
      sshProjects: [],
      scripts: [],
      dockerTags: [],
      swarmList: [],
      branchCache: {},
      branchLoading: {},
      // 失效引用（服务端体检结果）：用来把「点进去才报无效仓库」变成进入即可定位的标红提示
      refIssues: [],
      projectMap: {},
      // 事件通知（Hooks）：按类型分组维护，序列化时合并为一个数组
      hooks: { scripts: [], webhooks: [] },
      serverScripts: [],
      serverScriptLoading: false
    }
  },
  computed: {
    configCardStyle() {
      // 画布收起时，配置面板接管整行宽度（不能只写 width:auto，否则只按内容撑开）
      if (this.canvasCollapsed) {
        return { flex: '1 1 auto', width: 'auto' }
      }
      return { flex: '0 0 auto', width: this.configWidth + '%' }
    },
    yamlMode() {
      return this.viewMode === 'yaml'
    },
    viewModeOptions() {
      return [
        { label: this.$t('i18n_pipeline_view_visual'), value: 'visual' },
        { label: this.$t('i18n_pipeline_view_yaml'), value: 'yaml' }
      ]
    },
    viewModeTip() {
      return this.yamlMode ? this.$t('i18n_pipeline_yaml_mode_tip') : this.$t('i18n_pipeline_visual_mode_tip')
    },
    current() {
      return this.stages[this.selectedIndex] || {}
    },
    invalidStageList() {
      return this.stages.filter((stage) => !this.stageValid(stage))
    },
    repoOptions() {
      return this.repos.map((repo) => {
        let label = repo.name + (repo.gitUrl ? '（' + repo.gitUrl + '）' : '')
        // 共享给当前空间的仓库要标出来源，否则同名/同地址时无法判断该用哪个
        if (repo.shared && repo.shareOwnerWorkspaceName) {
          label += ' · ' + this.$t('i18n_12daa4e02f') + ':' + repo.shareOwnerWorkspaceName
        }
        return { value: repo.id, label: label }
      })
    },
    nodeOptions() {
      return this.nodes.map((node) => ({
        value: node.id,
        label: node.name + (node.online ? '' : '（' + this.$t('i18n_pipeline_node_offline') + '）')
      }))
    },
    refTypeOptions() {
      return [
        { value: 'branch', label: this.$t('i18n_pipeline_ref_branch') },
        { value: 'tag', label: this.$t('i18n_pipeline_ref_tag') }
      ]
    },
    methodOptions() {
      const list = []
      Object.keys(releaseMethodMap).forEach((key) => {
        const value = Number(key)
        // 0 = 不发布，流水线里没有意义（发布阶段至少一个目标）
        if (value === 0) return
        list.push({ value, label: releaseMethodMap[key] })
      })
      return list
    },
    afterOptOptions() {
      return afterOptList.map((item) => ({ value: item.value, label: item.title }))
    },
    dispatchOptions() {
      return this.dispatchList.map((item) => ({ value: item.id, label: item.name }))
    },
    sshOptions() {
      return this.sshList.map((item) => ({ value: item.id, label: item.name, disabled: !item.fileDirs }))
    },
    ftpOptions() {
      return this.ftpList.map((item) => ({ value: item.id, label: item.name, disabled: !item.fileDirs }))
    },
    sshProjectOptions() {
      return this.sshProjects.map((item) => ({ value: item.id, label: item.name }))
    },
    scriptOptions() {
      return this.scripts.map((item) => ({
        value: item.id,
        label: item.tag + (item.description ? ' - ' + item.description : '')
      }))
    },
    eventOptions() {
      return [
        { value: 'run_finished', label: this.$t('i18n_pipeline_notify_event_finish') },
        { value: 'stage_failed', label: this.$t('i18n_pipeline_notify_event_fail') }
      ]
    },
    serverScriptOptions() {
      return this.serverScripts.map((item) => ({
        value: item.id,
        label: item.name + (item.description ? '（' + item.description + '）' : '')
      }))
    },
    hookEventOptions() {
      return pipelineHookEventCodes.map((code) => ({ value: code, label: this.$t('i18n_pipeline_hook_event_' + code) }))
    },
    hookMethodOptions() {
      return [
        { value: 'POST', label: 'POST' },
        { value: 'GET', label: 'GET' }
      ]
    },
    hookBodyTypeOptions() {
      return [
        { value: 'json', label: 'JSON' },
        { value: 'form', label: 'form' }
      ]
    },
    dockerTagOptions() {
      return this.dockerTags.map((tag) => ({ value: tag }))
    },
    networkOptions() {
      return [{ value: 'bridge' }, { value: 'host' }, { value: 'none' }, { value: 'container:<name|id>' }]
    },
    swarmOptions() {
      return this.swarmList.map((item) => ({ value: item.id, label: item.name }))
    },
    workDirOptions() {
      const options = [{ value: '', label: this.$t('i18n_pipeline_work_dir_root') }]
      this.sources
        .filter((source) => source.id)
        .forEach((source) => {
          const dir = this.sourceMount(source)
          // 目录名与源标识一致时不再重复展示（旧配置的自定义目录才带上源标识）
          options.push({ value: dir, label: dir === source.id ? dir : dir + ' — ' + source.id })
        })
      // 旧配置的 cwd 不在源目录里：保留为一个显式选项，避免静默改成根目录
      const currentCwd = this.current && this.current.cwd
      if (currentCwd && !options.some((item) => item.value === currentCwd)) {
        options.push({ value: currentCwd, label: currentCwd + '（' + this.$t('i18n_pipeline_work_dir_custom') + '）' })
      }
      return options
    },
    envVariableList() {
      const list = [
        { name: 'PIPELINE_ID', desc: this.$t('i18n_pipeline_var_id') },
        { name: 'PIPELINE_RUN', desc: this.$t('i18n_pipeline_var_run') },
        { name: 'PIPELINE_STAGE_ID', desc: this.$t('i18n_pipeline_var_stage') },
        { name: 'PIPELINE_WORKSPACE', desc: this.$t('i18n_pipeline_var_workspace') }
      ]
      this.sources
        .filter((source) => source.id)
        .forEach((source) => {
          const prefix = 'PIPELINE_SOURCE_' + source.id.toUpperCase()
          list.push({ name: prefix + '_DIR', desc: this.$t('i18n_pipeline_var_source_dir', { id: source.id }) })
          list.push({ name: prefix + '_COMMIT', desc: this.$t('i18n_pipeline_var_source_commit', { id: source.id }) })
        })
      this.stages
        .filter((stage) => stage.id && (stage.type === 'BUILD' || stage.type === 'COMMAND'))
        .forEach((stage) => {
          list.push({
            name: 'PIPELINE_STAGE_' + stage.id.toUpperCase() + '_ARTIFACT',
            desc: this.$t('i18n_pipeline_var_stage_artifact', { name: stage.name || stage.id })
          })
        })
      return list
    },
    envVarColumns() {
      return [
        { title: this.$t('i18n_pipeline_env_var_name'), dataIndex: 'name', key: 'name', width: 320 },
        { title: this.$t('i18n_pipeline_env_var_desc'), dataIndex: 'desc', key: 'desc' }
      ]
    },
    artifactStageOptions() {
      return this.stages
        .filter((stage) => (stage.type === 'BUILD' || stage.type === 'COMMAND') && stage.id)
        .map((stage) => ({ value: stage.id, label: stage.name + '（' + stage.id + '）' }))
    }
  },
  watch: {
    // 父级（抽屉 footer 的「上一步 / 下一步」）改动时必须同步到子组件，
    // 否则按钮只改父级计数、内容仍停在原步骤（独立验收 D-1）
    editSteps: {
      handler(v) {
        const total = this.stepsItems.length
        const next = typeof v === 'number' ? Math.max(0, Math.min(total - 1, v)) : 0
        if (next !== this.stepsCurrent) {
          this.stepsCurrent = next
        }
      },
      immediate: true
    }
  },
  mounted() {
    this.loadRefs()
    this.loadGroupList()
    if (this.id) {
      this.loadDetail()
      this.loadRefIssues()
    }
  },
  methods: {
    readConfigWidth() {
      const v = Number(localStorage.getItem('pipeline-stage-config-width'))
      return v >= 26 && v <= 62 ? v : 42
    },
    toggleCanvas() {
      this.canvasCollapsed = !this.canvasCollapsed
      // 两侧不能同时收起：收起画布时确保配置可见
      if (this.canvasCollapsed) {
        this.configCollapsed = false
      }
    },
    toggleConfig() {
      this.configCollapsed = !this.configCollapsed
      if (this.configCollapsed) {
        this.canvasCollapsed = false
      }
    },
    resetConfigWidth() {
      this.configWidth = 42
      localStorage.setItem('pipeline-stage-config-width', '42')
    },
    /** 拖拽分割线调整「阶段配置」宽度：26%~62%，松手后记住 */
    startResizeConfig(event) {
      const layout = this.$refs.stageLayout
      if (!layout) {
        return
      }
      const rect = layout.getBoundingClientRect()
      const onMove = (ev) => {
        const percent = ((rect.right - ev.clientX) / rect.width) * 100
        this.configWidth = Number(Math.min(62, Math.max(26, percent)).toFixed(2))
      }
      const onUp = () => {
        document.removeEventListener('mousemove', onMove)
        document.removeEventListener('mouseup', onUp)
        document.body.style.userSelect = ''
        localStorage.setItem('pipeline-stage-config-width', String(this.configWidth))
      }
      document.body.style.userSelect = 'none'
      document.addEventListener('mousemove', onMove)
      document.addEventListener('mouseup', onUp)
      event.preventDefault()
    },
    /**
     * 事件选择互斥：「全部事件」与具体事件不能同时存在
     * <p>
     * AntD 的 change 只给最终数组，但数组顺序就是选择顺序：最后一项是 all 说明刚选了「全部事件」，
     * 其余情况说明是在已选 all 后又点了具体事件——两种都收敛成一个语义明确的取值。
     * </p>
     */
    onHookEventsChange(hook, value) {
      const list = Array.isArray(value) ? value.slice() : []
      if (list.length <= 1 || list.indexOf('all') === -1) {
        return
      }
      hook.events = list[list.length - 1] === 'all' ? ['all'] : list.filter((code) => code !== 'all')
    },
    handleStepChange(current) {
      this.stepsCurrent = current
      this.$emit('update:editSteps', current)
    },
    setStep(step) {
      const next = Math.max(0, Math.min(this.stepsItems.length - 1, step))
      this.stepsCurrent = next
      this.$emit('update:editSteps', next)
    },
    loadDetail() {
      this.loading = true
      getPipelineGet({ id: this.id })
        .then((res) => {
          if (res.code === 200) {
            const data = res.data || {}
            this.form = { id: data.id, name: data.name, groupName: data.groupName }
            this.sources = this.parseSources(data.sourcesJson)
            this.stages = this.parseStages(data.stagesJson)
            this.hooks = this.parseHooks(data.hooksJson)
            this.options = this.parseOptions(data.optionsJson)
            // 存过 YAML 原文说明这条流水线以 YAML 为准：打开即进 YAML 视图
            this.yamlText = data.yamlText || ''
            this.viewMode = data.yamlText ? 'yaml' : 'visual'
            this.yamlBaseFingerprint = this.yamlText ? this.payloadFingerprint(this.currentPayload()) : ''
            this.selectedIndex = this.stages.length ? 0 : -1
            // 节点/项目、分支等联动数据：回显时补齐
            this.sources.forEach((source) => {
              if (source.repoId) this.loadBranches(source.repoId)
            })
            this.stages.forEach((stage) => {
              if (stage.repoId) this.loadBranches(stage.repoId)
              if (stage.type === 'RELEASE') {
                ;(stage.targets || []).forEach((target) => {
                  if (target.method === 2 && target.nodeId) this.loadProjects(target)
                })
              }
            })
          } else {
            message.warning(res.msg)
          }
        })
        .finally(() => {
          this.loading = false
        })
    },
    // 引用体检：存在性判断统一在服务端（口径与删除端一致），界面只负责把失效位置标出来
    loadRefIssues() {
      getPipelineRefIntegrity()
        .then((res) => {
          if (res.code === 200) {
            this.refIssues = (res.data && res.data[this.id]) || []
          }
        })
        .catch(() => {})
    },
    refIssuesOf(scope, locator) {
      return this.refIssues.filter((item) => item.scope === scope && (!locator || item.locator === locator))
    },
    sourceIssues(id) {
      return this.refIssuesOf('source', id)
    },
    stageIssues(id) {
      return this.refIssuesOf('stage', id)
    },
    hookIssues() {
      return this.refIssuesOf('hook')
    },
    // 失效提示文案：按「类型 + 位置」拼给用户，告诉他去改哪一处
    refIssueText(items) {
      return (items || []).map((item) => item.where + ' → ' + item.id).join('；')
    },
    // 分组候选项：与在线构建编辑页一致，失败不阻断编辑（下拉仍可手工输入新分组）
    loadGroupList() {
      getPipelineGroupAll().then((res) => {
        if (res.code === 200) {
          this.groupList = res.data || []
        }
      })
    },
    loadRefs() {
      this.repoLoading = true
      getRepositoryList({ page: 1, limit: 100 })
        .then((res) => {
          if (res.code === 200) {
            this.repos = (res.data && res.data.result) || []
          }
        })
        // 共享给当前空间的仓库同样可被流水线引用：合并进候选项并标注来源
        .then(() => this.loadSharedRepos())
        .then((shared) => {
          const exists = new Set(this.repos.map((item) => item.id))
          this.repos = this.repos.concat(shared.filter((item) => !exists.has(item.id)))
        })
        .catch(() => {
          // 候选项加载失败不阻断编辑：已加载的部分仍可选用，运行期还有服务端可见性校验兜底
        })
        .finally(() => {
          this.repoLoading = false
        })
      getBuildNodeList().then((res) => {
        if (res.code === 200) this.nodes = res.data || []
      })
      getSshListAll().then((res) => {
        if (res.code === 200) this.sshList = res.data || []
      })
      getFtpListAll().then((res) => {
        if (res.code === 200) this.ftpList = res.data || []
      })
      getDishPatchListAll().then((res) => {
        if (res.code === 200) this.dispatchList = res.data || []
      })
      getSshProjectList({ page: 1, limit: 100 }).then((res) => {
        if (res.code === 200) this.sshProjects = (res.data && res.data.result) || []
      })
      axios({ url: '/system/assets/script-library/list-data', method: 'post', data: {} }).then((res) => {
        if (res.code === 200) this.scripts = (res.data && res.data.result) || []
      })
      // 事件通知里的「服务端脚本」来自服务端脚本列表（/script/list-all 无独立 api 导出，直调）
      this.serverScriptLoading = true
      axios({ url: '/script/list-all', method: 'get' })
        .then((res) => {
          if (res.code === 200) this.serverScripts = res.data || []
        })
        .finally(() => {
          this.serverScriptLoading = false
        })
      dockerAllTag().then((res) => {
        if (res.code === 200) this.dockerTags = res.data || []
      })
      dockerSwarmListAll().then((res) => {
        if (res.code === 200) this.swarmList = res.data || []
      })
    },
    // 共享仓库可能不止一页：按 total 逐页取完再合并，避免固定 limit=100 时后面的仓库在候选里消失。
    // 单页大小与仓库列表页保持一致（服务端 limit 上限 200），页数上限 50 用于兜住异常返回。
    async loadSharedRepos() {
      const pageSize = 100
      const maxPage = 50
      const shared = []
      let total = 0
      for (let page = 1; page <= maxPage; page++) {
        const res = await getSharedRepositoryList({ page, limit: pageSize })
        if (res.code !== 200) {
          break
        }
        const rows = (res.data && res.data.result) || []
        total = (res.data && res.data.total) || rows.length
        shared.push(...rows.map((item) => ({ ...item, shared: true })))
        if (shared.length >= total || rows.length === 0) {
          break
        }
      }
      return shared
    },
    loadBranches(repoId, force) {
      if (!repoId) return
      const repo = this.repos.find((item) => item.id === repoId)
      // 仓库已不在列表里：不再请求分支接口（否则只会拿到「无效的仓库信息」这种无解报错），
      // 失效原因与出路由本页顶部的失效引用提示统一说明
      if (!repo) return
      // SVN 仓库没有分支/标签接口，按在线构建同口径只对 GIT（repoType=0）拉取
      if (repo.repoType !== 0) return
      if (!force && this.branchCache[repoId]) return
      this.branchLoading = { ...this.branchLoading, [repoId]: true }
      getBranchList({ repositoryId: repoId })
        .then((res) => {
          if (res.code === 200) {
            this.branchCache = {
              ...this.branchCache,
              [repoId]: {
                branch: (res.data && res.data.branch) || [],
                tags: (res.data && res.data.tags) || []
              }
            }
          }
        })
        .finally(() => {
          this.branchLoading = { ...this.branchLoading, [repoId]: false }
        })
    },
    refOptions(ctx) {
      if (!ctx || !ctx.repoId) return []
      const cache = this.branchCache[ctx.repoId]
      if (!cache) return []
      const list = ctx.refType === 'tag' ? cache.tags : cache.branch
      return list.map((item) => ({ value: item, label: item }))
    },
    composeRef(ctx) {
      if (!ctx || !ctx.refType || !ctx.refName) return ''
      return ctx.refType + ':' + ctx.refName
    },
    parseRef(ctx, ref) {
      const text = ref || ''
      if (text.indexOf('tag:') === 0) {
        ctx.refType = 'tag'
        ctx.refName = text.slice(4)
      } else if (text.indexOf('branch:') === 0) {
        ctx.refType = 'branch'
        ctx.refName = text.slice(7)
      } else {
        ctx.refType = 'branch'
        ctx.refName = undefined
      }
    },
    sourceMount(source) {
      if (!source) return ''
      // 挂载目录 = 源标识（旧配置带自定义 mount 时保持原值，避免路径漂移）
      return source.mount || source.id || ''
    },
    onRepoChange(ctx) {
      if (!ctx) return
      ctx.refName = undefined
      if (ctx.repoId) this.loadBranches(ctx.repoId)
    },
    loadProjects(target) {
      if (!target.nodeId) return
      this.post('/node/project_list', { nodeId: target.nodeId, page: 1, limit: 100 }).then((res) => {
        if (res.code === 200) {
          this.projectMap = { ...this.projectMap, [target.nodeId]: (res.data && res.data.result) || [] }
        }
      })
    },
    projectOptions(target) {
      const list = this.projectMap[target.nodeId] || []
      return list.map((item) => ({ value: item.id, label: item.name }))
    },
    post(url, data) {
      return axios({ url, method: 'post', data })
    },
    parseFileDirs(asset) {
      if (!asset || !asset.fileDirs) return []
      try {
        const list = JSON.parse(asset.fileDirs)
        return (list || []).map((dir) => (dir + '/').replace(new RegExp('//', 'gm'), '/'))
      } catch (e) {
        return []
      }
    },
    sshDirOptions(target) {
      const options = []
      ;(target.ids || []).forEach((id) => {
        const asset = this.sshList.find((item) => item.id === id)
        this.parseFileDirs(asset).forEach((dir) => options.push({ value: dir }))
      })
      return options
    },
    ftpDirOptions(target) {
      const options = []
      ;(target.ids || []).forEach((id) => {
        const asset = this.ftpList.find((item) => item.id === id)
        this.parseFileDirs(asset).forEach((dir) => options.push({ value: dir }))
      })
      return options
    },
    // 运行选项回显：空/脏 JSON 一律回落默认（与后端 PipelineOptions.parse 同口径）
    parseOptions(json) {
      const defaults = {
        autoBuildCron: '',
        checkRepositoryDiff: false,
        diffIncludePath: '',
        diffExcludePath: '',
        cacheBuild: false,
        saveBuildFile: true,
        resultKeepDay: 0,
        resultKeepCount: 0,
        maxHistoryCount: 0
      }
      if (!json) return defaults
      try {
        const data = typeof json === 'string' ? JSON.parse(json) : json
        return Object.assign(defaults, data || {})
      } catch (e) {
        return defaults
      }
    },

    parseHooks(json) {
      let list = []
      try {
        list = JSON.parse(json || '[]') || []
      } catch (e) {
        list = []
      }
      const result = { scripts: [], webhooks: [] }
      list.forEach((raw) => {
        if (!raw) return
        if (raw.type === 'webhook') {
          result.webhooks.push({
            key: nextKey(),
            url: raw.url || '',
            // 只认契约里的两种取值，历史/异常值回落到默认
            method: raw.method === 'GET' ? 'GET' : 'POST',
            bodyType: raw.bodyType === 'form' ? 'form' : 'json',
            events: raw.events || [],
            headers: raw.headers || '',
            enabled: raw.enabled !== false
          })
        } else if (raw.type === 'script') {
          result.scripts.push({
            key: nextKey(),
            events: raw.events || [],
            scriptId: raw.scriptId,
            enabled: raw.enabled !== false
          })
        }
      })
      return result
    },
    addHookScript() {
      this.hooks.scripts.push(createHookScript())
    },
    removeHookScript(index) {
      this.hooks.scripts.splice(index, 1)
    },
    addHookWebhook() {
      this.hooks.webhooks.push(createHookWebhook())
    },
    removeHookWebhook(index) {
      this.hooks.webhooks.splice(index, 1)
    },
    isValidHookUrl(url) {
      return /^https?:\/\/[^\s]+$/i.test((url || '').trim())
    },
    scriptHookValid(hook) {
      return !!(hook && hook.events && hook.events.length && hook.scriptId)
    },
    scriptHookReason(hook) {
      const reasons = []
      if (!hook || !hook.events || !hook.events.length) reasons.push(this.$t('i18n_pipeline_hook_invalid_events'))
      if (!hook || !hook.scriptId) reasons.push(this.$t('i18n_pipeline_hook_invalid_script'))
      return reasons.join('；')
    },
    webhookHookValid(hook) {
      return !!(hook && hook.events && hook.events.length && this.isValidHookUrl(hook.url))
    },
    webhookHookReason(hook) {
      const reasons = []
      if (!hook || !hook.events || !hook.events.length) reasons.push(this.$t('i18n_pipeline_hook_invalid_events'))
      if (!hook || !this.isValidHookUrl(hook.url)) reasons.push(this.$t('i18n_pipeline_hook_invalid_url'))
      return reasons.join('；')
    },
    /**
     * 保存前的 hooks 校验：返回第一条不合法行的描述（空字符串表示全部通过）
     * 前端只做交互提示，服务端仍会再校验一次
     */
    firstHookError() {
      for (let index = 0; index < this.hooks.scripts.length; index++) {
        const hook = this.hooks.scripts[index]
        if (!this.scriptHookValid(hook)) {
          return (
            this.$t('i18n_pipeline_hook_script_row_invalid', { index: index + 1 }) + '：' + this.scriptHookReason(hook)
          )
        }
      }
      for (let index = 0; index < this.hooks.webhooks.length; index++) {
        const hook = this.hooks.webhooks[index]
        if (!this.webhookHookValid(hook)) {
          return (
            this.$t('i18n_pipeline_hook_webhook_row_invalid', { index: index + 1 }) +
            '：' +
            this.webhookHookReason(hook)
          )
        }
      }
      return ''
    },
    serializeHooks() {
      const list = []
      this.hooks.scripts.forEach((hook) => {
        list.push({
          type: 'script',
          enabled: hook.enabled !== false,
          events: hook.events || [],
          scriptId: hook.scriptId
        })
      })
      this.hooks.webhooks.forEach((hook) => {
        list.push({
          type: 'webhook',
          enabled: hook.enabled !== false,
          events: hook.events || [],
          url: (hook.url || '').trim(),
          method: hook.method === 'GET' ? 'GET' : 'POST',
          bodyType: hook.bodyType === 'form' ? 'form' : 'json',
          headers: (hook.headers || '').trim()
        })
      })
      return list
    },
    parseSources(json) {
      let list = []
      try {
        list = JSON.parse(json || '[]') || []
      } catch (e) {
        list = []
      }
      return list.map((item) => {
        const source = {
          key: nextKey(),
          id: item.id,
          repoId: item.repoId,
          // 旧配置的 mount 原样保留（只读展示）；新源为空表示跟随源标识
          mount: item.mount || undefined,
          cloneDepth: item.cloneDepth,
          refType: 'branch',
          refName: undefined
        }
        this.parseRef(source, item.ref)
        return source
      })
    },
    parseTarget(raw) {
      const target = createTarget()
      target.method = raw.method
      const extra = raw.extra || {}
      const id = raw.id || ''
      if (target.method === 1) {
        target.targetId = id
      } else if (target.method === 2) {
        const parts = String(id).split(':')
        target.nodeId = parts[0]
        target.projectId = parts[1]
      } else if (target.method === 3 || target.method === 6 || target.method === 7) {
        target.ids = id ? String(id).split(',') : []
      } else if (target.method === 8) {
        // 文件中心：目标 id 为空，配置都在 extra 里
        target.fileStorageKeepDay =
          extra.fileStorageKeepDay === undefined || extra.fileStorageKeepDay === null || extra.fileStorageKeepDay === ''
            ? undefined
            : Number(extra.fileStorageKeepDay)
        target.aliasCode = extra.aliasCode || ''
      }
      target.versionSnapshot = !!extra.versionSnapshot
      target.versionKeepCount =
        extra.versionKeepCount === undefined || extra.versionKeepCount === null || extra.versionKeepCount === ''
          ? undefined
          : Number(extra.versionKeepCount)
      target.afterOpt = extra.afterOpt === undefined ? 0 : extra.afterOpt
      target.secondaryDirectory = extra.projectSecondaryDirectory || ''
      target.releasePath = extra.releasePath || ''
      target.releaseFtpPath = extra.releaseFtpPath || ''
      target.beforeCommand = extra.releaseBeforeCommand || ''
      target.afterCommand = extra.releaseCommand || ''
      target.clearOld = !!extra.clearOld
      target.diffSync = !!extra.diffSync
      target.closeFirst = !!extra.projectUploadCloseFirst
      target.docker = {
        fromTag: extra.fromTag || '',
        dockerfile: extra.dockerfile || '',
        dockerTag: extra.dockerTag || '',
        dockerBuildArgs: extra.dockerBuildArgs || '',
        dockerImagesLabels: extra.dockerImagesLabels || '',
        dockerImagesNetworkMode: extra.dockerImagesNetworkMode || 'bridge',
        dockerSwarmId: extra.dockerSwarmId,
        dockerSwarmServiceName: extra.dockerSwarmServiceName || '',
        pushToRepository: !!extra.pushToRepository,
        pushToRepositoryAfterDelete: !!extra.pushToRepositoryAfterDelete,
        dockerBuildPull: !!extra.dockerBuildPull,
        dockerNoCache: !!extra.dockerNoCache,
        dockerTagIncrement: !!extra.dockerTagIncrement
      }
      return target
    },
    parseStages(json) {
      let list = []
      try {
        list = JSON.parse(json || '[]') || []
      } catch (e) {
        list = []
      }
      return list.map((raw) => {
        const config = raw.config || {}
        const stage = {
          key: nextKey(),
          id: raw.id,
          name: raw.name,
          type: raw.type,
          enabled: raw.enabled !== false,
          failFast: raw.failFast !== false,
          executor: config.executor || 'local',
          cwd: config.cwd || '',
          run: config.run || '',
          outputs: config.outputs || [],
          resultDirFile: config.resultDirFile || '/',
          image: config.image || '',
          nodeId: config.nodeId,
          repoId: config.repoId,
          env: config.env || '',
          attachEnv: config.attachEnv || '',
          commandExecMode: config.commandExecMode || 'default',
          refType: 'branch',
          refName: undefined,
          from: config.from,
          parallel: config.parallel === true,
          strictlyEnforce: config.strictlyEnforce === true,
          excludeReleaseAnt: config.excludeReleaseAnt || '',
          targets: (config.targets || []).map((target) => this.parseTarget(target)),
          scripts: config.scripts || [],
          event: config.event || 'run_finished'
        }
        this.parseRef(stage, config.ref)
        return stage
      })
    },
    typeLabel(type) {
      const map = {
        // 新增执行节点只有一个入口：默认开「产出构建产物」，落库类型仍写 BUILD
        BUILD: this.$t('i18n_pipeline_stage_type_exec'),
        // 旧命令阶段（历史数据）保留原名，不因改名丢掉用户语义
        COMMAND: this.$t('i18n_pipeline_stage_type_command'),
        RELEASE: this.$t('i18n_pipeline_stage_type_release'),
        NOTIFY: this.$t('i18n_pipeline_stage_type_notify')
      }
      return map[type] || type
    },
    /** 执行节点的「产出构建产物」开关：开=BUILD（收集 outputs），关=COMMAND（不收集） */
    setStageArtifact(stage, checked) {
      if (!stage) return
      if (checked) {
        stage.type = 'BUILD'
        if (!stage.outputs || !stage.outputs.length) stage.outputs = ['**/*']
        return
      }
      stage.type = 'COMMAND'
      // 关掉产物就清空匹配规则：留着会被服务端按产物语义收集，和开关显示的状态不一致
      stage.outputs = []
    },
    nextStageId() {
      let index = this.stages.length + 1
      let candidate = 'stage' + index
      const used = this.stages.map((stage) => stage.id)
      while (used.indexOf(candidate) > -1) {
        index++
        candidate = 'stage' + index
      }
      return candidate
    },
    addSource() {
      this.sources.push({
        key: nextKey(),
        id: 'source' + (this.sources.length + 1),
        repoId: undefined,
        mount: undefined,
        cloneDepth: undefined,
        refType: 'branch',
        refName: undefined
      })
    },
    removeSource(index) {
      this.sources.splice(index, 1)
    },
    addStage(type) {
      const stage = {
        key: nextKey(),
        id: this.nextStageId(),
        name: this.typeLabel(type),
        type,
        enabled: true,
        failFast: true,
        executor: 'local',
        cwd: '',
        run: '',
        outputs: type === 'BUILD' ? ['**/*'] : [],
        resultDirFile: '/',
        image: '',
        nodeId: undefined,
        repoId: undefined,
        env: '',
        refType: 'branch',
        refName: undefined,
        from: undefined,
        parallel: false,
        strictlyEnforce: false,
        excludeReleaseAnt: '',
        targets: [],
        scripts: [],
        event: 'run_finished'
      }
      if (type === 'RELEASE') stage.targets = [createTarget()]
      this.stages.push(stage)
      this.selectedIndex = this.stages.length - 1
      if (this.configCollapsed) this.configCollapsed = false
    },
    /** 点提示里的标签定位到该阶段（画布选中 + 展开配置） */
    locateStage(stage) {
      const index = this.stages.indexOf(stage)
      if (index < 0) return
      this.selectedIndex = index
      this.configCollapsed = false
    },
    removeStage(index) {
      this.stages.splice(index, 1)
      if (this.selectedIndex >= this.stages.length) this.selectedIndex = this.stages.length - 1
    },
    moveStage(delta) {
      const from = this.selectedIndex
      const to = from + delta
      if (from < 0 || to < 0 || to >= this.stages.length) return
      const item = this.stages.splice(from, 1)[0]
      this.stages.splice(to, 0, item)
      this.selectedIndex = to
    },
    onReorder(payload) {
      const from = payload.from
      const to = payload.to
      if (from === to || from < 0 || to < 0 || from >= this.stages.length) return
      const item = this.stages.splice(from, 1)[0]
      this.stages.splice(to, 0, item)
      this.selectedIndex = to
    },
    addTarget() {
      if (!this.current.targets) this.current.targets = []
      this.current.targets.push(createTarget())
    },
    removeTarget(index) {
      this.current.targets.splice(index, 1)
    },
    onTargetMethodChange(target) {
      target.targetId = undefined
      target.projectId = undefined
      target.ids = []
      // 切换发布方式时清掉文件中心专属配置，避免残留值被带到新方式
      target.fileStorageKeepDay = undefined
      target.aliasCode = ''
      // 版本快照只对「节点分发 / 项目 / SSH 项目」可用（ADR-0027），切到其它方式必须清掉
      if (![1, 2, 7].includes(target.method)) {
        target.versionSnapshot = false
        target.versionKeepCount = undefined
      }
    },
    stageValid(stage) {
      if (!stage || !stage.id || !stage.name) return false
      // 执行节点（构建产物 / 仅命令）共用一份校验：两者配置面相同，不再按类型分叉
      if (stage.type === 'BUILD' || stage.type === 'COMMAND') {
        if (!stage.run) return false
        if (stage.executor === 'node' && (!stage.nodeId || !stage.repoId)) return false
        if (stage.executor === 'container' && !stage.image) return false
      }
      if (stage.type === 'RELEASE') {
        if (!stage.targets || !stage.targets.length) return false
        return stage.targets.every((target) => this.targetValid(target))
      }
      if (stage.type === 'NOTIFY' && (!stage.scripts || !stage.scripts.length)) return false
      return true
    },
    targetValid(target) {
      if (!target) return false
      if (target.method === 1) return !!target.targetId
      if (target.method === 2) return !!(target.nodeId && target.projectId)
      if (target.method === 3 || target.method === 6 || target.method === 7) return !!(target.ids && target.ids.length)
      // 文件中心：保留天数与别名码都可空，始终可用
      if (target.method === 8) return true
      return true
    },
    stageInvalidReason(stage) {
      if (!stage.id || !stage.name) return this.$t('i18n_pipeline_stage_invalid_basic')
      if ((stage.type === 'BUILD' || stage.type === 'COMMAND') && !stage.run)
        return this.$t('i18n_pipeline_stage_invalid_command')
      // 与服务端 PipelineStageValidator 同规则：两种执行类型都要校验节点/镜像
      if (
        (stage.type === 'BUILD' || stage.type === 'COMMAND') &&
        stage.executor === 'node' &&
        (!stage.nodeId || !stage.repoId)
      ) {
        return this.$t('i18n_pipeline_stage_invalid_node')
      }
      if ((stage.type === 'BUILD' || stage.type === 'COMMAND') && stage.executor === 'container' && !stage.image) {
        return this.$t('i18n_pipeline_stage_invalid_image')
      }
      if (stage.type === 'RELEASE' && (!stage.targets || !stage.targets.length))
        return this.$t('i18n_pipeline_stage_invalid_target')
      if (stage.type === 'RELEASE' && stage.targets && !stage.targets.every((target) => this.targetValid(target))) {
        return this.$t('i18n_pipeline_stage_invalid_target_detail')
      }
      if (stage.type === 'NOTIFY' && (!stage.scripts || !stage.scripts.length))
        return this.$t('i18n_pipeline_stage_invalid_notify')
      return ''
    },
    serializeTarget(target, stage) {
      const result = { method: target.method, extra: {} }
      const extra = result.extra
      // 阶段级发布开关：与在线构建同名字段，逐目标下发给发布实现
      if (stage && stage.strictlyEnforce) extra.strictlyEnforce = true
      if (stage && stage.excludeReleaseAnt) extra.excludeReleaseAnt = stage.excludeReleaseAnt
      if (target.method === 1) {
        result.id = target.targetId
        extra.projectSecondaryDirectory = target.secondaryDirectory
      } else if (target.method === 2) {
        result.id = (target.nodeId || '') + ':' + (target.projectId || '')
        extra.afterOpt = target.afterOpt
        extra.projectSecondaryDirectory = target.secondaryDirectory
        extra.clearOld = target.clearOld
        extra.diffSync = target.diffSync
        extra.projectUploadCloseFirst = target.closeFirst
      } else if (target.method === 3) {
        result.id = (target.ids || []).join(',')
        extra.releasePath = target.releasePath
        extra.releaseBeforeCommand = target.beforeCommand
        extra.releaseCommand = target.afterCommand
      } else if (target.method === 4) {
        result.id = ''
        extra.releaseCommand = target.afterCommand
      } else if (target.method === 5) {
        result.id = ''
        Object.keys(target.docker || {}).forEach((key) => {
          extra[key] = target.docker[key]
        })
      } else if (target.method === 6) {
        result.id = (target.ids || []).join(',')
        extra.releaseFtpPath = target.releaseFtpPath
      } else if (target.method === 7) {
        result.id = (target.ids || []).join(',')
        extra.releaseCommand = target.afterCommand
        extra.clearOld = target.clearOld
      } else if (target.method === 8) {
        // 文件中心：id 固定为空串，保留天数留空表示长期保留（不下发该键）
        result.id = ''
        if (
          target.fileStorageKeepDay !== undefined &&
          target.fileStorageKeepDay !== null &&
          target.fileStorageKeepDay !== ''
        ) {
          extra.fileStorageKeepDay = Math.floor(Number(target.fileStorageKeepDay))
        }
        extra.aliasCode = target.aliasCode || ''
      }
      // 版本快照只对「节点分发 / 项目 / SSH 项目」产生版本落点，其余方式不下发（服务端也会再校验）
      if ([1, 2, 7].includes(target.method) && target.versionSnapshot) {
        extra.versionSnapshot = true
        if (
          target.versionKeepCount !== undefined &&
          target.versionKeepCount !== null &&
          target.versionKeepCount !== ''
        ) {
          extra.versionKeepCount = Math.floor(Number(target.versionKeepCount))
        }
      }
      return result
    },
    buildStageConfig(stage) {
      if (stage.type === 'BUILD' || stage.type === 'COMMAND') {
        const config = {
          executor: stage.executor,
          cwd: stage.cwd,
          run: stage.run,
          env: stage.env,
          attachEnv: stage.attachEnv,
          commandExecMode: stage.commandExecMode || 'default'
        }
        if (stage.executor === 'container') {
          config.image = stage.image
        }
        if (stage.executor === 'node') {
          config.nodeId = stage.nodeId
          config.repoId = stage.repoId
          config.ref = this.composeRef(stage)
          config.resultDirFile = stage.resultDirFile || '/'
        }
        // 旧数据里 COMMAND 可能带过 outputs（YAML/接口写入）：保留原值，避免保存时静默丢字段；
        // 新数据由「产出构建产物」开关控制，关闭时 outputs 会被显式清空
        if (stage.type === 'BUILD' || (stage.outputs && stage.outputs.length)) {
          config.outputs = stage.outputs || []
        }
        return config
      }
      if (stage.type === 'RELEASE') {
        return {
          from: stage.from,
          parallel: stage.parallel,
          failFast: stage.failFast,
          strictlyEnforce: stage.strictlyEnforce,
          excludeReleaseAnt: stage.excludeReleaseAnt,
          targets: (stage.targets || []).map((target) => this.serializeTarget(target, stage))
        }
      }
      if (stage.type === 'NOTIFY') {
        return { scripts: stage.scripts, event: stage.event }
      }
      return {}
    },
    /**
     * 当前编辑态 → 四段 JSON（编排视图保存、YAML 视图首次生成、导出共用同一份组装逻辑）
     */
    currentPayload() {
      const sourcesJson = JSON.stringify(
        this.sources
          .filter((source) => source.id && source.repoId)
          .map((source) => ({
            id: source.id,
            repoId: source.repoId,
            ref: this.composeRef(source),
            // 新源挂载目录跟随源标识；旧配置保留原自定义 mount
            mount: source.mount || source.id,
            cloneDepth: source.cloneDepth
          }))
      )
      const stagesJson = JSON.stringify(
        this.stages.map((stage) => ({
          id: stage.id,
          name: stage.name,
          type: stage.type,
          enabled: stage.enabled,
          failFast: stage.failFast,
          config: this.buildStageConfig(stage)
        }))
      )
      const hooksJson = JSON.stringify(this.serializeHooks())
      const optionsJson = JSON.stringify(this.options)
      return { sourcesJson, stagesJson, hooksJson, optionsJson }
    },
    onViewModeChange(value) {
      if (value === 'yaml') {
        this.enterYamlMode()
      } else {
        this.backToVisual()
      }
    },
    /**
     * 进入 YAML：存过原文用原文（注释与排版不丢），新流水线按当前编辑态生成一份预览
     */
    /**
     * 编排状态的指纹：四段 JSON 拼起来的轻量摘要（只用于判断"编排侧有没有改过"）
     */
    payloadFingerprint(payload) {
      const text = [payload.sourcesJson, payload.stagesJson, payload.hooksJson, payload.optionsJson].join('|')
      let hash = 0
      for (let i = 0; i < text.length; i++) {
        hash = ((hash << 5) - hash + text.charCodeAt(i)) | 0
      }
      return hash + ':' + text.length
    },
    /**
     * 进入 YAML 视图（双向同步的"编排 → YAML"方向）
     * <p>
     * 编排侧没改过就沿用已有文本（保住注释与排版）；改过就必须重新生成，
     * 否则用户在编排里改的配置一切到 YAML 就"看不见了"。
     * </p>
     */
    enterYamlMode() {
      const payload = this.currentPayload()
      const fingerprint = this.payloadFingerprint(payload)
      if (this.yamlText && this.yamlBaseFingerprint === fingerprint) {
        return
      }
      // 这一支才可能覆盖旧文本：记下来决定是否提示"已被覆盖"（新建流水线首次进 YAML 没有旧文本）
      const hadYamlText = !!this.yamlText
      // 还没拿到过文本、且库里存过原文：优先用库里的（注释与排版是用户写的那份）
      if (!this.yamlText && this.form.id) {
        this.yamlLoading = true
        pipelineYamlLoad({ id: this.form.id })
          .then((res) => {
            if (res.code === 200) {
              this.yamlText = res.data.yaml || ''
              this.yamlBaseFingerprint = fingerprint
            } else {
              message.error(res.msg)
            }
          })
          .finally(() => {
            this.yamlLoading = false
          })
        return
      }
      this.regenerateYaml(hadYamlText)
    },
    /**
     * 按当前编排重新生成 YAML（手动点「按当前编排重新生成」也走这里）
     *
     * @param {boolean} tip 是否提示"已覆盖刚才的文本"
     */
    regenerateYaml(tip) {
      const payload = this.currentPayload()
      const fingerprint = this.payloadFingerprint(payload)
      this.yamlLoading = true
      pipelineYamlDump({
        name: this.form.name,
        sourcesJson: payload.sourcesJson,
        stagesJson: payload.stagesJson,
        hooksJson: payload.hooksJson,
        optionsJson: payload.optionsJson
      })
        .then((res) => {
          if (res.code === 200) {
            this.yamlText = res.data.yaml || ''
            this.yamlBaseFingerprint = fingerprint
            this.yamlRegenerated = !!tip
          } else {
            message.error(res.msg)
          }
        })
        .finally(() => {
          this.yamlLoading = false
        })
    },
    /**
     * 切回编排：必须先把 YAML 解析成定义，否则画布与表单显示的是旧配置（改完切回来发现改动没了）
     */
    backToVisual() {
      if (!this.yamlText || !this.yamlText.trim()) {
        this.viewMode = 'visual'
        return
      }
      pipelineYamlParse({ yaml: this.yamlText }).then((res) => {
        if (res.code === 200) {
          this.onYamlParsed(res.data)
          this.viewMode = 'visual'
        } else {
          this.viewMode = 'yaml'
          message.error(this.$t('i18n_pipeline_yaml_switch_blocked'))
        }
      })
    },
    /**
     * 把解析结果回填到画布与表单（与打开详情时同一套解析方法）
     */
    onYamlParsed(data) {
      if (!data) return
      // 文本与编排此刻一致：记下这份指纹，切回 YAML 时沿用用户写的原文（不重新生成格式化）
      this.yamlRegenerated = false
      this.sources = this.parseSources(data.sourcesJson)
      this.stages = this.parseStages(data.stagesJson)
      this.hooks = this.parseHooks(data.hooksJson)
      this.options = this.parseOptions(data.optionsJson)
      if (this.selectedIndex >= this.stages.length) {
        this.selectedIndex = this.stages.length ? 0 : -1
      }
      this.sources.forEach((source) => {
        if (source.repoId) this.loadBranches(source.repoId)
      })
      this.stages.forEach((stage) => {
        if (stage.repoId) this.loadBranches(stage.repoId)
        if (stage.type === 'RELEASE') {
          ;(stage.targets || []).forEach((target) => {
            if (target.method === 2 && target.nodeId) this.loadProjects(target)
          })
        }
      })
      this.yamlBaseFingerprint = this.payloadFingerprint(this.currentPayload())
    },
    /**
     * YAML 内容被编辑：旧文本已被改动，"刚重新生成"的提示失效
     */
    onYamlInput() {
      this.yamlRegenerated = false
    },
    /**
     * 以 YAML 为准保存：解析 → 校验 → 同一个保存接口（服务端也会按 YAML 再编译一次）
     */
    saveYaml() {
      if (!this.yamlText || !this.yamlText.trim()) {
        message.warning(this.$t('i18n_pipeline_yaml_empty_tip'))
        return
      }
      this.saving = true
      this.$emit('saving-change', true)
      pipelineYamlParse({ yaml: this.yamlText })
        .then((res) => {
          if (res.code !== 200) {
            message.error(res.msg)
            return null
          }
          this.onYamlParsed(res.data)
          return savePipeline({
            id: this.form.id,
            name: this.form.name,
            group: this.form.groupName,
            sourcesJson: res.data.sourcesJson,
            stagesJson: res.data.stagesJson,
            hooksJson: res.data.hooksJson,
            optionsJson: res.data.optionsJson,
            yamlText: this.yamlText
          })
        })
        .then((res) => {
          if (!res) return
          if (res.code === 200) {
            message.success(this.$t('i18n_pipeline_save_success'))
            this.$emit('saved')
            this.$emit('close')
          } else {
            message.error(res.msg)
          }
        })
        .finally(() => {
          this.saving = false
          this.$emit('saving-change', false)
        })
    },
    handleSave() {
      if (!this.form.name) {
        this.setStep(0)
        message.warning(this.$t('i18n_pipeline_name_required'))
        return
      }
      // YAML 模式：以文本为准，先让服务端解析校验（与运行期同一份实现），再走同一个保存接口
      if (this.yamlMode) {
        this.saveYaml()
        return
      }
      // 仓库源不完整时直接指出第几行：以前是把没有仓库的源静默过滤掉再保存，
      // 用户保存成功后才发现「源没了」——静默丢配置比报错更难排查
      const incompleteSourceIndex = this.sources.findIndex((source) => !source.repoId)
      if (incompleteSourceIndex > -1) {
        this.setStep(0)
        message.error(this.$t('i18n_pipeline_source_incomplete', { index: incompleteSourceIndex + 1 }))
        return
      }
      if (!this.stages.length) {
        this.setStep(1)
        message.warning(this.$t('i18n_pipeline_stage_required'))
        return
      }
      const invalid = this.stages.find((stage) => !this.stageValid(stage))
      if (invalid) {
        this.setStep(1)
        message.error(
          this.$t('i18n_pipeline_stage_invalid') +
            '：' +
            (invalid.name || invalid.id) +
            ' - ' +
            this.stageInvalidReason(invalid)
        )
        this.selectedIndex = this.stages.indexOf(invalid)
        this.configCollapsed = false
        return
      }
      const ids = this.stages.map((stage) => stage.id)
      const duplicated = ids.filter((id, index) => ids.indexOf(id) !== index)
      if (duplicated.length) {
        this.setStep(1)
        message.error(this.$t('i18n_pipeline_stage_key_duplicate') + '：' + duplicated.join(','))
        return
      }
      // 与服务端同一条规则（i18n.pipeline_exec_stage_required）：至少一个启用的执行阶段（构建产物或仅命令）
      const hasExecStage = this.stages.some(
        (stage) => stage.enabled && (stage.type === 'BUILD' || stage.type === 'COMMAND')
      )
      if (!hasExecStage) {
        this.setStep(1)
        message.error(this.$t('i18n_pipeline_build_stage_required'))
        return
      }
      // 事件通知与阶段校验分开：行内标红之外，保存前再指明具体第几行
      const hookError = this.firstHookError()
      if (hookError) {
        this.setStep(3)
        message.error(hookError)
        return
      }
      const payload = this.currentPayload()
      this.saving = true
      this.$emit('saving-change', true)
      savePipeline({
        id: this.form.id,
        name: this.form.name,
        group: this.form.groupName,
        sourcesJson: payload.sourcesJson,
        stagesJson: payload.stagesJson,
        hooksJson: payload.hooksJson,
        optionsJson: payload.optionsJson,
        // 编排视图保存即「以编排为准」：显式传空，让服务端清掉旧的 YAML 原文
        yamlText: ''
      })
        .then((res) => {
          if (res.code === 200) {
            message.success(this.$t('i18n_pipeline_save_success'))
            this.$emit('saved')
            this.$emit('close')
          } else {
            message.error(res.msg)
          }
        })
        .finally(() => {
          this.saving = false
          this.$emit('saving-change', false)
        })
    }
  }
}
</script>

<style scoped>
.pipeline-editor {
  padding-bottom: 56px;
}
.block {
  margin-top: 8px;
}
/* 失效引用：红色系取自主题 token，避免暗色主题下写死浅色底 */
.ref-invalid-alert {
  margin: 8px 0;
}
.ref-invalid-stage {
  margin-bottom: 8px;
}
.ref-invalid-tip {
  margin: 4px 0 8px;
  padding: 4px 8px;
  border-radius: 4px;
  font-size: 12px;
  line-height: 18px;
  color: var(--jp-color-error-text);
  background: var(--jp-color-error-bg);
  border: 1px solid var(--jp-color-error-border);
}
.block-tip {
  margin-bottom: 8px;
}
.empty-hint {
  padding: 12px 0;
  color: var(--jp-color-text-tertiary);
  font-size: 13px;
}
.field-tip {
  color: var(--jp-color-text-tertiary);
  font-size: 12px;
  line-height: 18px;
  margin-top: 2px;
}
.env-var-table {
  max-width: 560px;
}
.card-hint {
  color: var(--jp-color-text-tertiary);
  font-size: 12px;
  margin: -4px 0 8px;
}
/* 运行选项：分组分割线收紧（卡片内一行一组字段），数值框不跟着列宽拉长 */
.options-card :deep(.ant-divider) {
  margin: 8px 0 12px;
  font-size: 12px;
}
.options-form :deep(.ant-form-item) {
  margin-bottom: 14px;
}
.option-number {
  width: 100%;
  max-width: 200px;
}
.option-tip {
  margin-top: -6px;
}
.source-card {
  border: 1px solid var(--jp-color-border-secondary);
  border-radius: 8px;
  padding: 10px 12px 2px;
  margin-bottom: 8px;
  background: var(--jp-color-fill-alter);
}
.source-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 4px;
}
.source-form :deep(.ant-form-item) {
  margin-bottom: 10px;
}
.source-form :deep(.ant-form-item-label) {
  padding-bottom: 2px;
}
.source-row {
  margin-bottom: 8px;
}
.hooks-card :deep(.ant-divider) {
  margin: 8px 0;
}
.hook-alert {
  margin-bottom: 8px;
}
.hook-card {
  border: 1px solid var(--jp-color-border-secondary);
  border-radius: 8px;
  padding: 10px 12px 2px;
  margin-bottom: 8px;
  background: var(--jp-color-fill-alter);
}
/* 未选事件 / 地址非法：整行标红，配合下方行内原因 */
.hook-card-invalid {
  border-color: var(--jp-color-error-border);
  background: var(--jp-color-error-bg);
}
.hook-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 4px;
}
.hook-switch-label {
  color: var(--jp-color-text-tertiary);
  font-size: 12px;
}
.hook-form :deep(.ant-form-item) {
  margin-bottom: 10px;
}
.hook-form :deep(.ant-form-item-label) {
  padding-bottom: 2px;
}
.hook-error {
  color: var(--jp-color-error-text);
  font-size: 12px;
  line-height: 18px;
  padding-bottom: 8px;
}
.canvas-wrap {
  /* 高度由卡片 flex 分配（见 .stage-canvas-card），不再按视口猜数字 */
  flex: 1 1 auto;
  min-height: 240px;
}
.canvas-tip {
  color: var(--jp-color-text-tertiary);
  font-size: 12px;
  margin-top: 6px;
}
.target-list {
  width: 100%;
}
.target-card {
  border: 1px solid var(--jp-color-border-secondary);
  border-radius: 8px;
  padding: 8px;
  margin-bottom: 8px;
  background: var(--jp-color-fill-alter);
}
.target-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 4px;
}
.target-form :deep(.ant-form-item) {
  margin-bottom: 8px;
}
.stage-form :deep(.ant-form-item) {
  margin-bottom: 10px;
}
.stage-warning {
  margin-top: 8px;
}
/* 阶段不完整提示里的标签：点击定位到具体阶段 */
.invalid-stage-tag {
  cursor: pointer;
  margin-bottom: 4px;
}
.pipeline-editor {
  /* 高度交给抽屉：editor 占满 body，各步骤内用 flex 分配，不再用 100vh-420px 这类魔法数字 */
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  padding-bottom: 0;
}
.pipeline-editor :deep(.ant-spin-nested-loading),
.pipeline-editor :deep(.ant-spin-container) {
  flex: 1 1 auto;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.step-pane-stages {
  /* 阶段编排这一步要吃掉剩余高度，画布与配置卡片才能等高铺满 */
  flex: 1 1 auto;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.stage-layout {
  display: flex;
  align-items: stretch;
  flex: 1 1 auto;
  min-height: 0;
}
.stage-canvas-card,
.stage-config-card {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
}
.stage-canvas-card {
  flex: 1 1 auto;
}
.stage-config-card {
  flex: 0 0 auto;
}
.stage-canvas-card :deep(.ant-card-body),
.stage-config-card :deep(.ant-card-body) {
  flex: 1 1 auto;
  min-height: 0;
  overflow-y: auto;
}
/* 画布卡片 body 必须是 flex 列，否则 .canvas-wrap 的 flex:1 无处可依 → .vue-flow 高度 0（节点看不见） */
.stage-canvas-card :deep(.ant-card-body) {
  display: flex;
  flex-direction: column;
  overflow: hidden;
}
/* 可拖拽分割线：视觉上是一条浅色竖条，hover 变主色，光标为 col-resize */
.stage-splitter {
  flex: 0 0 18px;
  margin-left: 4px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  cursor: col-resize;
}
.stage-splitter-btn {
  border: none;
  background: transparent;
  color: var(--jp-color-text-tertiary);
  cursor: pointer;
  padding: 0;
  line-height: 1;
  font-size: 12px;
}
.stage-splitter-btn:hover {
  color: var(--jp-color-primary);
}
.stage-splitter-bar {
  width: 4px;
  height: 46px;
  border-radius: 2px;
  background: var(--jp-color-border);
  transition: background 0.2s;
}
.stage-splitter:hover .stage-splitter-bar {
  background: var(--jp-color-primary);
}
.config-view-switch {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 8px 0 4px;
  flex-wrap: wrap;
}
.view-tip {
  color: var(--jp-color-text-tertiary);
  font-size: 12px;
  line-height: 18px;
}
.editor-steps {
  /* 步骤条与下方区块留出呼吸感，并随主题色 */
  margin: 4px 0 12px;
  padding: 10px 12px;
  border: 1px solid var(--jp-color-border-secondary);
  border-radius: var(--jp-radius-lg);
  background: var(--jp-color-fill-alter);
}
</style>
