/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
// ESLint 10 flat config（原 .eslintrc.json 的等价迁移）
import fs from 'node:fs'
import js from '@eslint/js'
import pluginVue from 'eslint-plugin-vue'
import tsPlugin from '@typescript-eslint/eslint-plugin'
import tsParser from '@typescript-eslint/parser'
import vueParser from 'vue-eslint-parser'
import prettierPlugin from 'eslint-plugin-prettier'
import prettierConfig from 'eslint-config-prettier'
import globals from 'globals'

function readGlobals(file) {
  try {
    const json = JSON.parse(fs.readFileSync(new URL(file, import.meta.url), 'utf8'))
    const globalsOut = {}
    for (const name of Object.keys(json.globals || {})) {
      globalsOut[name] = 'readonly'
    }
    return globalsOut
  } catch (e) {
    return {}
  }
}

const projectGlobals = {
  ...readGlobals('./.eslintrc-auto-import.json'),
  ...readGlobals('./.eslintrc-global-import.json')
}

export default [
  { ignores: ['dist/**', 'node_modules/**'] },
  js.configs.recommended,
  ...pluginVue.configs['flat/recommended'],
  {
    files: ['**/*.{js,mjs,cjs,ts,jsx,tsx,vue}'],
    languageOptions: {
      ecmaVersion: 'latest',
      sourceType: 'module',
      globals: { ...globals.browser, ...globals.node, ...projectGlobals },
      parser: vueParser,
      parserOptions: {
        parser: tsParser,
        ecmaFeatures: { jsx: true }
      }
    },
    plugins: {
      '@typescript-eslint': tsPlugin,
      prettier: prettierPlugin
    },
    rules: {
      ...prettierConfig.rules,
      'no-var': 'error',
      'no-unused-vars': 'off',
      '@typescript-eslint/no-unused-vars': ['error', { args: 'none' }],
      'vue/multi-word-component-names': 'off',
      'prettier/prettier': 'error'
    }
  }
]
