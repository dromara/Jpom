//
// Copyright (c) 2019 Of Him Code Technology Studio
// Jpom is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
// 			http://license.coscl.org.cn/MulanPSL2
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
// See the Mulan PSL v2 for more details.
//

package project

import (
	"strings"
	"testing"

	"github.com/dromara/Jpom/go-agent/internal/i18n"
)

// TestNormalizeScriptTag 归一化规则：括号/引号/前导空格都不是标记的一部分（与 Java 插件端同一组字符）。
func TestNormalizeScriptTag(t *testing.T) {
	cases := map[string]string{
		"G@wwwsite":       "wwwsite",
		"g@wwwsite":       "wwwsite",
		" G@wwwsite ":     "wwwsite",
		"G@(\"wwwsite\")": "wwwsite",
		"G@(wwwsite)":     "wwwsite",
		"G@（wwwsite）":     "wwwsite",
		"G@‘wwwsite’":     "wwwsite",
		"G@()":            "",
		"G@":              "",
	}
	for input, want := range cases {
		if got := NormalizeScriptTag(input); got != want {
			t.Fatalf("NormalizeScriptTag(%q) = %q, want %q", input, got, want)
		}
	}
}

// TestDslProcessMessages 流程信息接口（/manage/getProjectItem）的文案要与执行路径一致：
// 标记不存在时点名标记且不残留占位符；scriptId 为空时点名流程。
func TestDslProcessMessages(t *testing.T) {
	lang := i18n.DefaultLang()
	_, msg := LocalizeError(lang, ValidationKey(keyScriptLibraryNotExist, "wwwsite"))
	if !strings.Contains(msg, "「wwwsite」") {
		t.Fatalf("library message must quote the tag: %s", msg)
	}
	if strings.Contains(msg, "{}") {
		t.Fatalf("library message must not leak the placeholder: %s", msg)
	}
	_, msg = LocalizeError(lang, ValidationKey(keyDslProcessScriptIDMissing, OpStatus))
	if !strings.Contains(msg, "status") || strings.Contains(msg, "{}") {
		t.Fatalf("missing scriptId message must name the process: %s", msg)
	}
}
