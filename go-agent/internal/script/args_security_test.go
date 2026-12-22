//
// Copyright (c) 2019 Of Him Code Technology Studio
// Jpom is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
// 			http://license.coscl.org.cn/MulanPSL2
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
// See the Mulan PSL v2 for more details.
//

package script

import (
	"testing"
)

// TestIsWindowsShellSafeArg 覆盖 Windows cmd.exe 元字符校验（报告 #11 V1）。
func TestIsWindowsShellSafeArg(t *testing.T) {
	safe := []string{"1", "--name=value", "C:\\Program Files\\Jpom", "a b", ""}
	for _, arg := range safe {
		if !IsWindowsShellSafeArg(arg) {
			t.Fatalf("safe arg rejected: %q", arg)
		}
	}
	for _, ch := range "&|<>^%!\"()\r\n\x00\t\x7f" {
		arg := "x" + string(ch) + "y"
		if IsWindowsShellSafeArg(arg) {
			t.Fatalf("unsafe char accepted: %q", ch)
		}
	}
}

// TestCheckWindowsShellArgs 覆盖注入参数必须被拒绝、正常参数放行。
func TestCheckWindowsShellArgs(t *testing.T) {
	if err := CheckWindowsShellArgs([]string{"1", "&", "whoami", ">", "E:\\poc.txt"}); err == nil {
		t.Fatal("injection args must be rejected")
	}
	if err := CheckWindowsShellArgs([]string{"1", "restart", "--name=a b"}); err != nil {
		t.Fatalf("normal args rejected: %v", err)
	}
	if err := CheckWindowsShellArgs(nil); err != nil {
		t.Fatalf("nil args rejected: %v", err)
	}
}

// TestToCommandListKeepsUnsafeArgsForPlatformCheck 确认解析层不悄悄改写参数，由平台校验统一拒绝。
func TestToCommandListKeepsUnsafeArgsForPlatformCheck(t *testing.T) {
	args := ToCommandList(`[{"value":"1"},{"value":"&"},{"value":"whoami"}]`)
	if len(args) != 3 || args[1] != "&" {
		t.Fatalf("unexpected args: %#v", args)
	}
	if err := CheckWindowsShellArgs(args); err == nil {
		t.Fatal("parsed injection args must be rejected")
	}
}
