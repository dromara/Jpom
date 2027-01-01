/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */

import markdownit from 'markdown-it'
import Prism from 'prismjs'
import 'prismjs/components/prism-bash'
import 'prismjs/components/prism-java'
import 'prismjs/components/prism-json'
import 'prismjs/components/prism-markdown'
import 'prismjs/components/prism-python'
import 'prismjs/components/prism-sql'
import 'prismjs/components/prism-typescript'
import 'prismjs/components/prism-yaml'

/**
 * Jpom 助手消息的 Markdown 渲染（唯一装配点）
 * html: false 禁用原始 HTML，链接统一新窗口打开并带 noopener
 */
const languageAlias: Record<string, string> = {
  js: 'javascript',
  ts: 'typescript',
  sh: 'bash',
  shell: 'bash',
  py: 'python',
  yml: 'yaml',
  md: 'markdown'
}

const escapeHtml = (value: string) => {
  return value.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;')
}

const md = markdownit({
  html: false,
  linkify: true,
  breaks: true,
  highlight(code, lang) {
    const rawLang = (lang || '').trim().toLowerCase()
    const language = languageAlias[rawLang] || rawLang
    const prismLanguage = language && Prism.languages[language] ? language : ''
    let highlighted = escapeHtml(code)
    if (prismLanguage) {
      try {
        highlighted = Prism.highlight(code, Prism.languages[prismLanguage], prismLanguage)
      } catch {
        highlighted = escapeHtml(code)
      }
    }
    const className = language ? ` language-${escapeHtml(language)}` : ''
    return `<pre class="ai-code-block${className}"><code class="ai-code${className}">${highlighted}</code></pre>`
  }
})

const defaultLinkOpen =
  md.renderer.rules.link_open || ((tokens, idx, options, env, self) => self.renderToken(tokens, idx, options))
md.renderer.rules.link_open = (tokens, idx, options, env, self) => {
  tokens[idx].attrSet('target', '_blank')
  tokens[idx].attrSet('rel', 'noopener noreferrer')
  return defaultLinkOpen(tokens, idx, options, env, self)
}

export function renderAiMarkdown(content: string) {
  if (!content) {
    return ''
  }
  return md.render(content)
}
