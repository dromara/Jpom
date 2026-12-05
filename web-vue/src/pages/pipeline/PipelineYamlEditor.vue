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
  <a-card size="small" class="yaml-card" :title="$t('i18n_pipeline_yaml_title')">
    <template #extra>
      <a-space wrap>
        <a-button size="small" :loading="checking" data-testid="pipeline-yaml-check" @click="onCheck">
          {{ $t('i18n_pipeline_yaml_check') }}
        </a-button>
        <a-button size="small" data-testid="pipeline-yaml-refresh" @click="onRefresh">
          {{ $t('i18n_pipeline_yaml_refresh') }}
        </a-button>
        <a-button size="small" data-testid="pipeline-yaml-format" @click="onFormat">
          {{ $t('i18n_pipeline_yaml_format') }}
        </a-button>
        <a-button size="small" data-testid="pipeline-yaml-download" @click="onDownload">
          {{ $t('i18n_pipeline_yaml_download') }}
        </a-button>
        <a-button size="small" data-testid="pipeline-yaml-pull" @click="openPull">
          {{ $t('i18n_pipeline_yaml_pull') }}
        </a-button>
      </a-space>
    </template>
    <!-- 错误与成功都只留一块位置：校验结果要能一眼看到，而不是散在角落 -->
    <a-alert
      v-if="error"
      type="error"
      show-icon
      class="yaml-alert"
      :message="error"
      data-testid="pipeline-yaml-error"
    />
    <a-alert
      v-else-if="okText"
      type="success"
      show-icon
      class="yaml-alert"
      :message="okText"
      data-testid="pipeline-yaml-ok"
    />
    <a-alert
      v-else-if="notice"
      type="info"
      show-icon
      class="yaml-alert"
      :message="$t('i18n_pipeline_yaml_regenerated')"
      data-testid="pipeline-yaml-regenerated"
    />
    <div class="yaml-tip">{{ $t('i18n_pipeline_yaml_tip') }}</div>
    <code-editor
      :content="content"
      :options="{ mode: 'yaml', tabSize: 2 }"
      :show-tool="true"
      height="56vh"
      :placeholder="$t('i18n_pipeline_yaml_placeholder')"
      @update:content="onContentChange"
    />
    <a-modal
      v-model:open="pullVisible"
      :title="$t('i18n_pipeline_yaml_pull_title')"
      :confirm-loading="pulling"
      data-testid="pipeline-yaml-pull-modal"
      @ok="onPullOk"
    >
      <a-form layout="vertical">
        <a-form-item :label="$t('i18n_pipeline_build_repo')">
          <a-select
            v-model:value="pullForm.repoId"
            show-search
            option-filter-prop="label"
            :options="repoOptions"
            :placeholder="$t('i18n_pipeline_repo_placeholder')"
          />
        </a-form-item>
        <a-form-item :label="$t('i18n_pipeline_yaml_pull_ref')">
          <a-input v-model:value="pullForm.ref" :placeholder="$t('i18n_pipeline_yaml_pull_ref_placeholder')" />
        </a-form-item>
        <a-form-item :label="$t('i18n_pipeline_yaml_pull_path')">
          <a-input v-model:value="pullForm.path" placeholder="pipeline.yml" />
        </a-form-item>
      </a-form>
    </a-modal>
  </a-card>
</template>

<script>
import { message } from 'ant-design-vue'
import { pipelineYamlParse, pipelineYamlDump, pipelineYamlPull } from '@/api/pipeline'

/**
 * 流水线 YAML 编辑面
 * <p>
 * 只做「文本的编辑与校验」：解析在后端（与运行期同一份实现），前端不内置第二套 YAML 解析器，
 * 这样界面提示的行列位置与保存时被拒绝的位置永远一致。
 * </p>
 */
export default {
  name: 'PipelineYamlEditor',
  props: {
    content: { type: String, default: '' },
    repos: { type: Array, default: () => [] },
    // 刚从编排侧重新生成（覆盖了旧文本/注释）时给一次说明
    notice: { type: Boolean, default: false }
  },
  emits: ['update:content', 'parsed', 'refresh', 'input'],
  data() {
    return {
      checking: false,
      pulling: false,
      pullVisible: false,
      error: '',
      okText: '',
      pullForm: { repoId: undefined, ref: '', path: 'pipeline.yml' }
    }
  },
  computed: {
    repoOptions() {
      return this.repos.map((repo) => ({
        value: repo.id,
        label: repo.name + (repo.gitUrl ? '（' + repo.gitUrl + '）' : '')
      }))
    }
  },
  methods: {
    onContentChange(value) {
      // 改动即清提示：上一次的「校验通过」不能留在新内容上误导用户
      this.error = ''
      this.okText = ''
      this.$emit('update:content', value)
      this.$emit('input')
    },
    /** 丢掉当前文本，按编排视图里的配置重新生成（双向同步的手动入口） */
    onRefresh() {
      this.error = ''
      this.okText = ''
      this.$emit('refresh')
    },
    onCheck() {
      if (!this.content || !this.content.trim()) {
        this.error = this.$t('i18n_pipeline_yaml_empty_tip')
        return Promise.resolve(null)
      }
      this.checking = true
      return pipelineYamlParse({ yaml: this.content })
        .then((res) => {
          if (res.code === 200) {
            this.error = ''
            this.okText = this.$t('i18n_pipeline_yaml_check_success', {
              sources: res.data.sourceCount,
              stages: res.data.stageCount,
              hooks: res.data.hookCount
            })
            this.$emit('parsed', res.data)
            return res.data
          }
          this.okText = ''
          this.error = res.msg
          return null
        })
        .catch((e) => {
          this.error = (e && e.message) || this.$t('i18n_pipeline_yaml_check_failed')
          return null
        })
        .finally(() => {
          this.checking = false
        })
    },
    onFormat() {
      // 格式化＝按服务端的生成规则重排一遍：顺带把 YAML 里的省略项与默认值补成规范写法
      this.onCheck().then((data) => {
        if (!data) return
        pipelineYamlDump({
          name: undefined,
          sourcesJson: data.sourcesJson,
          stagesJson: data.stagesJson,
          hooksJson: data.hooksJson,
          optionsJson: data.optionsJson
        }).then((res) => {
          if (res.code === 200) {
            this.$emit('update:content', res.data.yaml)
            this.error = ''
            this.okText = this.$t('i18n_pipeline_yaml_format_done')
          } else {
            this.error = res.msg
          }
        })
      })
    },
    onDownload() {
      const blob = new Blob([this.content || ''], { type: 'text/yaml;charset=utf-8' })
      const link = document.createElement('a')
      link.href = URL.createObjectURL(blob)
      link.download = 'pipeline.yml'
      link.click()
      URL.revokeObjectURL(link.href)
    },
    openPull() {
      this.pullVisible = true
      if (!this.pullForm.repoId && this.repos.length) {
        this.pullForm.repoId = this.repos[0].id
      }
    },
    onPullOk() {
      if (!this.pullForm.repoId) {
        message.warning(this.$t('i18n_pipeline_yaml_pull_need_repo'))
        return
      }
      this.pulling = true
      pipelineYamlPull({
        repoId: this.pullForm.repoId,
        ref: this.pullForm.ref,
        path: this.pullForm.path || 'pipeline.yml'
      })
        .then((res) => {
          if (res.code === 200) {
            this.pullVisible = false
            this.$emit('update:content', res.data.yaml)
            this.error = ''
            this.okText = this.$t('i18n_pipeline_yaml_pull_success', { path: res.data.path })
          } else {
            message.error(res.msg)
          }
        })
        .finally(() => {
          this.pulling = false
        })
    }
  }
}
</script>

<style scoped>
.yaml-card {
  margin-top: 8px;
}
.yaml-alert {
  margin-bottom: 8px;
}
.yaml-tip {
  color: var(--jp-color-text-tertiary);
  font-size: 12px;
  line-height: 18px;
  margin-bottom: 8px;
}
</style>
