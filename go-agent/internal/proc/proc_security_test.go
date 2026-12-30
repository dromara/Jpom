//
// Copyright (c) 2019 Of Him Code Technology Studio
// Jpom is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
// 			http://license.coscl.org.cn/MulanPSL2
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
// See the Mulan PSL v2 for more details.
//

package proc

import (
	"os"
	"path/filepath"
	"runtime"
	"testing"
)

// TestSystemFastDelNestedDir 验证递归删除与返回值语义（true=文件仍存在）。
func TestSystemFastDelNestedDir(t *testing.T) {
	dir := t.TempDir()
	root := filepath.Join(dir, "a", "b")
	if err := os.MkdirAll(root, 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(root, "c.txt"), []byte("x"), 0o644); err != nil {
		t.Fatal(err)
	}
	if SystemFastDel(filepath.Join(dir, "a")) {
		t.Fatal("删除后不应仍存在")
	}
	if _, err := os.Lstat(filepath.Join(dir, "a")); !os.IsNotExist(err) {
		t.Fatalf("目录仍存在: %v", err)
	}
}

// TestSystemFastDelQuotePathNoShell 验证路径中的引号/分号不会被 Shell 解释。
func TestSystemFastDelQuotePathNoShell(t *testing.T) {
	dir := t.TempDir()
	marker := filepath.Join(t.TempDir(), "pwned")
	evil := filepath.Join(dir, "x'; touch "+marker+"; echo '")
	if err := os.MkdirAll(evil, 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(evil, "seed.txt"), []byte("x"), 0o644); err != nil {
		t.Fatal(err)
	}
	if SystemFastDel(evil) {
		t.Fatal("含引号目录应被正常删除")
	}
	if _, err := os.Lstat(marker); !os.IsNotExist(err) {
		t.Fatalf("路径中的单引号不得触发 Shell 命令: %v", err)
	}
}

// TestSystemFastDelMissing 路径不存在时返回 false。
func TestSystemFastDelMissing(t *testing.T) {
	if SystemFastDel(filepath.Join(t.TempDir(), "missing")) {
		t.Fatal("不存在路径应返回 false")
	}
}

// TestSystemFastDelSymlink 不跟随符号链接（删除链接本身）。
func TestSystemFastDelSymlink(t *testing.T) {
	if runtime.GOOS == "windows" {
		t.Skip("windows 创建符号链接需要额外权限")
	}
	dir := t.TempDir()
	target := filepath.Join(dir, "target")
	if err := os.MkdirAll(target, 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(target, "keep.txt"), []byte("keep"), 0o644); err != nil {
		t.Fatal(err)
	}
	link := filepath.Join(dir, "link")
	if err := os.Symlink(target, link); err != nil {
		t.Fatal(err)
	}
	SystemFastDel(link)
	if _, err := os.Lstat(link); !os.IsNotExist(err) {
		t.Fatalf("符号链接本身应被删除: %v", err)
	}
	if _, err := os.Lstat(target); err != nil {
		t.Fatalf("符号链接目标不应被删除: %v", err)
	}
}

// TestSystemFastDelReadOnly 只读文件也能被删除。
func TestSystemFastDelReadOnly(t *testing.T) {
	dir := t.TempDir()
	file := filepath.Join(dir, "readonly.txt")
	if err := os.WriteFile(file, []byte("x"), 0o444); err != nil {
		t.Fatal(err)
	}
	if err := os.Chmod(file, 0o444); err != nil {
		t.Fatal(err)
	}
	if SystemFastDel(dir) {
		t.Fatal("目录应被删除")
	}
}
