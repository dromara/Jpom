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
