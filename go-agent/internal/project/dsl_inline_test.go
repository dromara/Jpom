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
	"os"
	"path/filepath"
	"strings"
	"testing"
)

// dslInlineYaml 只写内联 script，不写任何 scriptId。
const dslInlineYaml = "description: inline\n" +
	"run:\n" +
	"  start:\n" +
	"    script: |\n" +
	"      echo inline-start\n" +
	"  status:\n" +
	"    script: echo running:4321:8080\n" +
	"  stop:\n" +
	"    script: echo inline-stop\n"

// dslBlankStatusYaml status 流程只有块、没有 script 也没有 scriptId。
const dslBlankStatusYaml = "run:\n" +
	"  start:\n" +
	"    script: echo inline-start\n" +
	"  status:\n" +
	"    scriptArgs: status\n"

// TestSaveInlineScriptProject 校验只写内联脚本的 DSL 项目能保存、流程信息标记 inline、status 能执行并解析出 PID。
func TestSaveInlineScriptProject(t *testing.T) {
	runtime, base := newTestRuntime(t)
	root := filepath.Join(base, "projects")
	if err := os.MkdirAll(filepath.Join(root, "inline"), 0o755); err != nil {
		t.Fatal(err)
	}
	writeWhitelist(t, runtime, root)

	values := map[string]any{
		"id":                 "DSLINLINE",
		"name":               "内联脚本项目",
		"runMode":            RunModeDsl,
		"whitelistDirectory": root,
		"lib":                "/inline",
		"dslContent":         dslInlineYaml,
	}
	if _, err := runtime.SaveProject(SaveParams{Values: values, WorkspaceID: "DEFAULT", UserName: "tester"}); err != nil {
		t.Fatalf("只写内联 script 的 DSL 项目必须能保存: %v", err)
	}
	info, _, err := runtime.Manager.Get("DSLINLINE")
	if err != nil {
		t.Fatal(err)
	}

	canReload, list, err := runtime.DslProcessInfo(info)
	if err != nil || canReload {
		t.Fatalf("DSL 流程信息错误: canReload=%v err=%v", canReload, err)
	}
	for _, item := range list {
		op := GetString(item, "process")
		if op == OpStart || op == OpStatus || op == OpStop {
			if GetBool(item, "status") != true || GetString(item, "type") != "inline" {
				t.Fatalf("%s 应为 inline 类型: %+v", op, item)
			}
		}
	}

	// status 内联脚本执行：末行 running:<pid>:<ports> 仍按原协议解析
	result := runtime.Status(info)
	if !result.Success || result.Pid == nil || *result.Pid != 4321 {
		t.Fatalf("内联 status 解析错误: %+v", result)
	}
	if result.Ports == nil || *result.Ports != "8080" {
		t.Fatalf("内联 status 端口错误: %+v", result)
	}

	// 临时脚本文件执行后必须被删除
	cacheDir := filepath.Join(base, "data", "script_run_cache")
	entries, readErr := os.ReadDir(cacheDir)
	if readErr == nil {
		for _, entry := range entries {
			if strings.HasSuffix(entry.Name(), ".sh") {
				t.Fatalf("内联脚本临时文件未清理: %s", entry.Name())
			}
		}
	}
}

// TestSaveInlineScriptMissingSource 校验 status 既没有 script 也没有 scriptId 时保存失败，文案点明 script 与流程。
func TestSaveInlineScriptMissingSource(t *testing.T) {
	runtime, base := newTestRuntime(t)
	root := filepath.Join(base, "projects")
	if err := os.MkdirAll(filepath.Join(root, "blank"), 0o755); err != nil {
		t.Fatal(err)
	}
	writeWhitelist(t, runtime, root)

	values := map[string]any{
		"id":                 "DSLBLANK",
		"name":               "缺少脚本来源",
		"runMode":            RunModeDsl,
		"whitelistDirectory": root,
		"lib":                "/blank",
		"dslContent":         dslBlankStatusYaml,
	}
	_, err := runtime.SaveProject(SaveParams{Values: values, WorkspaceID: "DEFAULT", UserName: "tester"})
	if err == nil || KindOf(err) != ErrValidation {
		t.Fatalf("status 缺少脚本来源应为 405: %v", err)
	}
	_, msg := LocalizeError(runtime.Lang(), err)
	if !strings.Contains(msg, "script") || !strings.Contains(msg, OpStatus) {
		t.Fatalf("报错必须点明 script 与流程: %s", msg)
	}
}

// dslStoppedYaml status 输出非 running，用于启动前置检查的场景（不会误判「程序已经在运行中」）。
const dslStoppedYaml = "run:\n" +
	"  start:\n" +
	"    script: echo inline-start\n" +
	"  status:\n" +
	"    script: echo stopped\n"

// TestCheckStartAllowsEmptyDslProjectDir 校验：只写内联脚本的 DSL 项目（项目目录为空）也能通过启动前置检查；
// 其它运行方式仍保留「目录内必须有文件」的前置检查。
func TestCheckStartAllowsEmptyDslProjectDir(t *testing.T) {
	runtime, base := newTestRuntime(t)
	root := filepath.Join(base, "projects")
	if err := os.MkdirAll(filepath.Join(root, "empty-dsl"), 0o755); err != nil {
		t.Fatal(err)
	}
	writeWhitelist(t, runtime, root)

	values := map[string]any{
		"id":                 "EMPTYDSL",
		"name":               "空目录 DSL",
		"runMode":            RunModeDsl,
		"whitelistDirectory": root,
		"lib":                "/empty-dsl",
		"dslContent":         dslStoppedYaml,
	}
	if _, err := runtime.SaveProject(SaveParams{Values: values, WorkspaceID: "DEFAULT", UserName: "tester"}); err != nil {
		t.Fatalf("保存空目录 DSL 项目失败: %v", err)
	}
	info, _, err := runtime.Manager.Get("EMPTYDSL")
	if err != nil {
		t.Fatal(err)
	}
	msg, err := runtime.checkStart(info, info)
	if err != nil || msg != "" {
		t.Fatalf("空目录的内联脚本 DSL 项目必须允许启动: msg=%q err=%v", msg, err)
	}

	// 对照：Jar 模式空目录仍然被拦住
	jarDir := filepath.Join(root, "empty-jar")
	if err := os.MkdirAll(jarDir, 0o755); err != nil {
		t.Fatal(err)
	}
	jarInfo := map[string]any{
		"id":                 "EMPTYJAR",
		"name":               "空目录 Jar",
		"runMode":            RunModeJar,
		"whitelistDirectory": root,
		"lib":                "/empty-jar",
	}
	msg, err = runtime.checkStart(jarInfo, jarInfo)
	if err != nil || msg == "" {
		t.Fatalf("Jar 模式空目录必须仍被拦住: msg=%q err=%v", msg, err)
	}
}
