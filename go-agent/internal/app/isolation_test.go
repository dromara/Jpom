//
// Copyright (c) 2019 Of Him Code Technology Studio
// Jpom is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
// 			http://license.coscl.org.cn/MulanPSL2
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
// See the Mulan PSL v2 for more details.
//

package app

import (
	"path/filepath"
	"testing"
	"time"

	"github.com/dromara/Jpom/go-agent/internal/config"
)

func TestParseServiceUnit(t *testing.T) {
	cases := []struct {
		name    string
		content string
		want    string
	}{
		{
			name:    "cgroup v1 多层级：cpu 控制器显示单元名",
			content: "12:cpu,cpuacct:/system.slice/jpom-agent.service\n11:memory:/system.slice/jpom-agent.service\n",
			want:    "jpom-agent.service",
		},
		{
			name:    "cgroup v2 统一层级",
			content: "0::/system.slice/jpom-agent-2.service\n",
			want:    "jpom-agent-2.service",
		},
		{
			name:    "user 单元同样视为托管（/user.slice/.../app.slice/x.service）",
			content: "0::/user.slice/user-1000.slice/user@1000.service/app.slice/jpom-agent.service\n",
			want:    "jpom-agent.service",
		},
		{
			name:    "裸进程在会话作用域：未托管",
			content: "0::/user.slice/user-1000.slice/session-3.scope\n",
			want:    "",
		},
		{
			name:    "容器内根 cgroup：未托管",
			content: "0::/\n",
			want:    "",
		},
		{
			name:    "空内容：未托管",
			content: "",
			want:    "",
		},
		{
			name:    "先出现 scope 再出现 service：取 service",
			content: "0::/user.slice/session-1.scope\n1:name=systemd:/system.slice/jpom-agent.service\n",
			want:    "jpom-agent.service",
		},
	}
	for _, tc := range cases {
		if got := ParseServiceUnit(tc.content); got != tc.want {
			t.Errorf("%s: ParseServiceUnit() = %q, want %q", tc.name, got, tc.want)
		}
	}
}

func TestHostIDOf(t *testing.T) {
	first := HostIDOf("5f0c1d2e3a4b5c6d7e8f901234567890")
	if len(first) != 12 {
		t.Fatalf("HostIDOf length = %d, want 12", len(first))
	}
	if HostIDOf("   5f0c1d2e3a4b5c6d7e8f901234567890\n") != first {
		t.Error("HostIDOf 应忽略首尾空白：同一主机必须得到同一摘要")
	}
	if HostIDOf("other-machine") == first {
		t.Error("不同 machine-id 不应得到同一摘要")
	}
	if HostIDOf("") != "" {
		t.Error("空 machine-id 应返回空串（表示无法判定）")
	}
}

// TestManifestReportsIsolation 保证 /info manifest 一定带托管事实键：
// 键缺失时 Server 会退化成「老版本」、同单元风险重新变成不可见。
func TestManifestReportsIsolation(t *testing.T) {
	base := t.TempDir()
	a := &App{
		Version:    "2.11.15.7",
		BaseDir:    base,
		Config:     config.Default(),
		DataDir:    filepath.Join(base, "data"),
		Pid:        4242,
		StartAt:    time.Now(),
		Executable: filepath.Join(base, "bin", "agent"),
	}
	manifest := a.Manifest()
	if _, ok := manifest["serviceUnit"].(string); !ok {
		t.Fatalf("manifest[serviceUnit] 应为字符串，实际 %T", manifest["serviceUnit"])
	}
	if _, ok := manifest["hostId"].(string); !ok {
		t.Fatalf("manifest[hostId] 应为字符串，实际 %T", manifest["hostId"])
	}
	facts := DetectIsolation()
	if manifest["serviceUnit"] != facts.ServiceUnit {
		t.Errorf("manifest[serviceUnit] = %v, want %q", manifest["serviceUnit"], facts.ServiceUnit)
	}
	if manifest["hostId"] != facts.HostID {
		t.Errorf("manifest[hostId] = %v, want %q", manifest["hostId"], facts.HostID)
	}
}
