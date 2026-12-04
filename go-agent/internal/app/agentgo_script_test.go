//
// Copyright (c) 2019 Of Him Code Technology Studio
// Jpom is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
// 			http://license.coscl.org.cn/MulanPSL2
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
// See the Mulan PSL v2 for more details.
//

//go:build !windows

package app

import (
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"testing"
	"time"
)

// 这些用例验证 AgentGo.sh 的启停契约（不经网络、不依赖真实二进制）：
//  1. start 让进程拥有自己的会话（SID == PID）：syscall.Exec 自升级不改 SID，
//     不脱离调用方会话时，调用方一侧的清理会把升级后的新进程连带终止；
//  2. status 以 pid 文件为准；
//  3. stop 结束进程并清理 pid 文件；
//  4. -k 守护在进程被 SIGTERM 杀掉后自动拉起，stop 之后不再复活。

const stubAgentScript = `#!/usr/bin/env bash
base=""
while [ $# -gt 0 ]; do
  case "$1" in
    -base) base="$2"; shift 2 ;;
    *) shift ;;
  esac
done
if [ -z "$base" ]; then
  echo "missing -base" >&2
  exit 2
fi
mkdir -p "$base/bin"
echo $$ > "$base/bin/agent.pid"
trap 'rm -f "$base/bin/agent.pid"; exit 0' TERM INT
while :; do sleep 0.2; done
`

type agentGoHarness struct {
	test *testing.T
	base string
}

func newAgentGoHarness(t *testing.T) *agentGoHarness {
	t.Helper()
	base := filepath.Join(t.TempDir(), "agent")
	bin := filepath.Join(base, "bin")
	if err := os.MkdirAll(bin, 0o755); err != nil {
		t.Fatalf("mkdir bin failed: %v", err)
	}
	script, err := os.ReadFile(filepath.Join("..", "..", "script", "AgentGo.sh"))
	if err != nil {
		t.Fatalf("read AgentGo.sh failed: %v", err)
	}
	if err := os.WriteFile(filepath.Join(bin, "AgentGo.sh"), script, 0o755); err != nil {
		t.Fatalf("write AgentGo.sh failed: %v", err)
	}
	if err := os.WriteFile(filepath.Join(bin, "agent"), []byte(stubAgentScript), 0o755); err != nil {
		t.Fatalf("write stub agent failed: %v", err)
	}
	h := &agentGoHarness{test: t, base: base}
	t.Cleanup(func() {
		_, _ = h.run("stop")
	})
	return h
}

func (h *agentGoHarness) run(args ...string) (string, error) {
	command := append([]string{filepath.Join(h.base, "bin", "AgentGo.sh")}, args...)
	cmd := exec.Command("bash", command...)
	cmd.Dir = h.base
	output, err := cmd.CombinedOutput()
	return string(output), err
}

func (h *agentGoHarness) pid() (int, bool) {
	content, err := os.ReadFile(filepath.Join(h.base, "bin", "agent.pid"))
	if err != nil {
		return 0, false
	}
	pid, err := strconv.Atoi(strings.TrimSpace(string(content)))
	if err != nil || pid <= 0 {
		return 0, false
	}
	return pid, processAlive(pid)
}

func processAlive(pid int) bool {
	if pid <= 0 {
		return false
	}
	cmd := exec.Command("kill", "-0", strconv.Itoa(pid))
	return cmd.Run() == nil
}

func sessionID(t *testing.T, pid int) int {
	t.Helper()
	output, err := exec.Command("ps", "-o", "sid=", "-p", strconv.Itoa(pid)).Output()
	if err != nil {
		t.Fatalf("read sid of %d failed: %v", pid, err)
	}
	sid, err := strconv.Atoi(strings.TrimSpace(string(output)))
	if err != nil {
		t.Fatalf("parse sid %q failed: %v", string(output), err)
	}
	return sid
}

func (h *agentGoHarness) waitPid(timeout time.Duration) int {
	h.test.Helper()
	deadline := time.Now().Add(timeout)
	for time.Now().Before(deadline) {
		if pid, alive := h.pid(); alive {
			return pid
		}
		time.Sleep(100 * time.Millisecond)
	}
	h.test.Fatalf("agent pid did not appear in %s", timeout)
	return 0
}

func TestAgentGoStartDetachesSession(t *testing.T) {
	if _, err := exec.LookPath("setsid"); err != nil {
		t.Skip("setsid not available")
	}
	h := newAgentGoHarness(t)
	output, err := h.run("start")
	if err != nil {
		t.Fatalf("start failed: %v, output=%s", err, output)
	}
	pid := h.waitPid(10 * time.Second)
	if sid := sessionID(t, pid); sid != pid {
		t.Fatalf("agent should lead its own session after start, got sid=%d pid=%d (output=%s)", sid, pid, output)
	}
}

func TestAgentGoStatusAndStop(t *testing.T) {
	h := newAgentGoHarness(t)
	if output, err := h.run("start"); err != nil {
		t.Fatalf("start failed: %v, output=%s", err, output)
	}
	pid := h.waitPid(10 * time.Second)
	if output, err := h.run("status"); err != nil {
		t.Fatalf("status should succeed while running: %v, output=%s", err, output)
	}
	if output, err := h.run("stop"); err != nil {
		t.Fatalf("stop failed: %v, output=%s", err, output)
	}
	if processAlive(pid) {
		t.Fatalf("agent %d still alive after stop", pid)
	}
	if _, alive := h.pid(); alive {
		t.Fatal("pid file should be removed after stop")
	}
	if _, err := h.run("status"); err == nil {
		t.Fatal("status should fail after stop")
	}
}

func TestAgentGoSupervisorRestartsKilledAgent(t *testing.T) {
	h := newAgentGoHarness(t)
	output, err := h.run("start", "-k")
	if err != nil {
		t.Fatalf("start -k failed: %v, output=%s", err, output)
	}
	first := h.waitPid(10 * time.Second)
	// 模拟「升级后新进程被外部信号杀掉」：守护必须把它拉起来
	if err := exec.Command("kill", "-TERM", strconv.Itoa(first)).Run(); err != nil {
		t.Fatalf("kill agent failed: %v", err)
	}
	deadline := time.Now().Add(20 * time.Second)
	restarted := 0
	for time.Now().Before(deadline) {
		if pid, alive := h.pid(); alive && pid != first {
			restarted = pid
			break
		}
		time.Sleep(200 * time.Millisecond)
	}
	if restarted == 0 {
		t.Fatalf("supervisor did not restart agent after SIGTERM (first pid=%d)", first)
	}
	if output, err := h.run("stop"); err != nil {
		t.Fatalf("stop failed: %v, output=%s", err, output)
	}
	time.Sleep(4 * time.Second)
	if _, alive := h.pid(); alive {
		t.Fatal("agent should not be restarted after stop")
	}
}

// TestAgentGoSupervisorFailsWhenAgentCannotStart 覆盖「守护还活着但插件端起不来」：
// start -k 必须返回非 0，不能只因为守护进程存在就报启动成功（升级流程会据此误判保活生效）。
func TestAgentGoSupervisorFailsWhenAgentCannotStart(t *testing.T) {
	h := newAgentGoHarness(t)
	if err := os.WriteFile(filepath.Join(h.base, "bin", "agent"), []byte("#!/usr/bin/env bash\nexit 3\n"), 0o755); err != nil {
		t.Fatalf("write failing stub failed: %v", err)
	}
	started := time.Now()
	output, err := h.run("start", "-k")
	if err == nil {
		t.Fatalf("start -k should fail when agent never becomes ready, output=%s", output)
	}
	if elapsed := time.Since(started); elapsed > 60*time.Second {
		t.Fatalf("start -k took too long to fail: %s", elapsed)
	}
	if pid, alive := h.pid(); alive {
		t.Fatalf("unexpected agent pid %d alive", pid)
	}
}

// TestAgentGoUpgradeKeepsSupervisor 覆盖「升级后静默降级成裸进程」：
// 以 -k 启动的实例执行 upgrade 后仍必须处于守护模式（杀掉进程仍会被拉起）。
func TestAgentGoUpgradeKeepsSupervisor(t *testing.T) {
	h := newAgentGoHarness(t)
	if output, err := h.run("start", "-k"); err != nil {
		t.Fatalf("start -k failed: %v, output=%s", err, output)
	}
	first := h.waitPid(10 * time.Second)
	if output, err := h.run("upgrade"); err != nil {
		t.Fatalf("upgrade failed: %v, output=%s", err, output)
	}
	afterUpgrade := h.waitPid(20 * time.Second)
	if afterUpgrade == first {
		t.Fatalf("upgrade should restart agent, pid unchanged: %d", first)
	}
	if err := exec.Command("kill", "-TERM", strconv.Itoa(afterUpgrade)).Run(); err != nil {
		t.Fatalf("kill agent failed: %v", err)
	}
	deadline := time.Now().Add(20 * time.Second)
	for time.Now().Before(deadline) {
		if pid, alive := h.pid(); alive && pid != afterUpgrade {
			return
		}
		time.Sleep(200 * time.Millisecond)
	}
	t.Fatal("supervisor mode lost after upgrade: agent was not restarted")
}
