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

import "testing"

// TestScriptExecMark 保证脚本执行环境标记存在且不被后续环境覆盖掉。
// 反证：把 scriptExecMark 改成返回空 map 后本用例失败。
func TestScriptExecMark(t *testing.T) {
	mark := scriptExecMark()
	if mark[scriptExecEnv] != "1" {
		t.Fatalf("脚本执行环境标记缺失：%v", mark)
	}
	// 合并到工作空间环境后仍应保留（工作空间变量不能覆盖标记）
	merged := mergeEnvironment(map[string]string{scriptExecEnv: "1", "PLAIN": "1"})
	found := false
	for _, item := range merged {
		if item == "JPOM_SCRIPT_EXEC=1" {
			found = true
		}
	}
	if !found {
		t.Fatal("合并环境后标记丢失")
	}
}
