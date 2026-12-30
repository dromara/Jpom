//
// Copyright (c) 2019 Of Him Code Technology Studio
// Jpom is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
// 			http://license.coscl.org.cn/MulanPSL2
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
// See the Mulan PSL v2 for more details.
//

package config

import (
	"path/filepath"
	"testing"
)

// TestShippedApplicationYmlLoads 保证随包样例配置一定能被解析。
//
// 发布包会带 conf/application.yml，样例一旦有语法错误（重复键、缩进错），
// 全新安装或照抄样例的用户会直接启动失败；此前 Go 门禁对样例配置是盲区。
func TestShippedApplicationYmlLoads(t *testing.T) {
	path := filepath.Join("..", "..", "conf", "application.yml")
	cfg, err := Load(path)
	if err != nil {
		t.Fatalf("shipped conf/application.yml must be loadable: %v", err)
	}
	if got := cfg.Jpom.Project.Log.MaxSearchLines; got != 20000 {
		t.Fatalf("project.log.max-search-lines=%d want 20000", got)
	}
	if got := cfg.BuildKeepJobs(); got != 8 {
		t.Fatalf("build.keep-jobs=%d want 8", got)
	}
	if got := cfg.BuildKeepCompletedSeconds(); got != 600 {
		t.Fatalf("build.keep-completed-seconds=%d want 600", got)
	}
	if got := cfg.Jpom.Tunnel.MaxRequestBody(); got != 1<<30 {
		t.Fatalf("tunnel.max-request-body-bytes=%d want 1GiB", got)
	}
	if got := cfg.ProjectMaxViewBytes(); got != 10<<20 {
		t.Fatalf("project.file.max-view-bytes=%d want 10MiB", got)
	}
	if got := cfg.Jpom.System.MaxMemoryBytes; got != 0 {
		t.Fatalf("system.max-memory-bytes=%d want 0（默认不设软限）", got)
	}
}
