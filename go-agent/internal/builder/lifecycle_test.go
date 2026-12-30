//
// Copyright (c) 2019 Of Him Code Technology Studio
// Jpom is licensed under Mulan PSL v2.
// You can use this software according to the terms and conditions of the Mulan PSL v2.
// You may obtain a copy of Mulan PSL v2 at:
// 			http://license.coscl.org.cn/MulanPSL2
// THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
// See the Mulan PSL v2 for more details.
//

package builder

import (
	"os"
	"path/filepath"
	"testing"
	"time"
)

// newLifecycleManager 构造一个只用于生命周期测试的 Manager（不拉起恢复/清理协程）。
func newLifecycleManager(t *testing.T, keepJobs int, keepCompleted time.Duration) *Manager {
	t.Helper()
	dir := t.TempDir()
	manager := &Manager{
		dataDir:       filepath.Join(dir, "build"),
		jobsDir:       filepath.Join(dir, "build", "jobs"),
		charset:       "UTF-8",
		lang:          "zh_CN",
		keepJobs:      keepJobs,
		keepCompleted: keepCompleted,
		sweepInterval: time.Hour,
		jobs:          map[string]*Job{},
		records:       map[string]jobRecord{},
	}
	if err := os.MkdirAll(manager.jobsDir, 0o755); err != nil {
		t.Fatalf("mkdir jobs: %v", err)
	}
	return manager
}

// addFinishedJob 创建一个已完成 job（带真实日志文件与句柄）。
func addFinishedJob(t *testing.T, manager *Manager, jobID string, finishedAt time.Time) *Job {
	t.Helper()
	path := filepath.Join(manager.dataDir, jobID, "log", "#1.log")
	jobLog, err := NewJobLog(path, manager.charset)
	if err != nil {
		t.Fatalf("new job log: %v", err)
	}
	jobLog.Log(StageExecuteCommand, "line-1")
	job := &Job{manager: manager, log: jobLog, state: StateSuccess, finished: true, finishedAt: finishedAt}
	manager.jobs[jobID] = job
	manager.records[jobID] = jobRecord{JobID: jobID, State: StateSuccess}
	return job
}

// TestSweepCompletedEvictsOverLimit 覆盖 keep-jobs：只保留最新的 N 个，且必须关掉日志句柄。
func TestSweepCompletedEvictsOverLimit(t *testing.T) {
	manager := newLifecycleManager(t, 1, time.Hour)
	old := addFinishedJob(t, manager, "job-old", time.Now().Add(-time.Minute))
	middle := addFinishedJob(t, manager, "job-middle", time.Now().Add(-30*time.Second))
	newest := addFinishedJob(t, manager, "job-new", time.Now())

	manager.sweepCompleted()

	if _, ok := manager.jobs["job-new"]; !ok {
		t.Fatalf("newest job must be kept")
	}
	for _, job := range []*Job{old, middle} {
		if job.log.file != nil {
			t.Fatalf("evicted job log file handle must be closed")
		}
		if job.log.events != nil {
			t.Fatalf("evicted job event ring must be released")
		}
	}
	if len(manager.jobs) != 1 {
		t.Fatalf("jobs=%d want 1", len(manager.jobs))
	}
	_ = newest
}

// TestSweepCompletedRespectsTTL 覆盖 keep-completed-seconds。
func TestSweepCompletedRespectsTTL(t *testing.T) {
	manager := newLifecycleManager(t, 8, time.Second)
	expired := addFinishedJob(t, manager, "job-expired", time.Now().Add(-time.Minute))
	addFinishedJob(t, manager, "job-fresh", time.Now())

	manager.sweepCompleted()

	if _, ok := manager.jobs["job-expired"]; ok {
		t.Fatalf("expired job must be evicted by TTL")
	}
	if _, ok := manager.jobs["job-fresh"]; !ok {
		t.Fatalf("fresh job must be kept")
	}
	if expired.log.file != nil {
		t.Fatalf("expired job log handle must be closed")
	}
}

// TestSweepCompletedKeepsActiveSubscribers 保证「有人在看日志就不淘汰」，避免前端突然 lost。
func TestSweepCompletedKeepsActiveSubscribers(t *testing.T) {
	manager := newLifecycleManager(t, 1, time.Second)
	watched := addFinishedJob(t, manager, "job-watched", time.Now().Add(-time.Minute))
	_, _, cancel := watched.log.Subscribe(0)
	defer cancel()
	addFinishedJob(t, manager, "job-other", time.Now())

	manager.sweepCompleted()

	if _, ok := manager.jobs["job-watched"]; !ok {
		t.Fatalf("job with active subscriber must not be evicted")
	}
	cancel()
	manager.sweepCompleted()
	if _, ok := manager.jobs["job-watched"]; ok {
		t.Fatalf("job must be evicted after subscriber cancelled")
	}
}

// TestStatusFallsBackToRecordAfterEviction 保证淘汰后仍能查状态（AC-5）。
func TestStatusFallsBackToRecordAfterEviction(t *testing.T) {
	manager := newLifecycleManager(t, 0, time.Nanosecond)
	addFinishedJob(t, manager, "job-record", time.Now().Add(-time.Hour))
	manager.sweepCompleted()
	status, err := manager.Status("job-record")
	if err != nil {
		t.Fatalf("status after eviction: %v", err)
	}
	if status.JobID != "job-record" || status.State != StateSuccess {
		t.Fatalf("unexpected status: %+v", status)
	}
}

// TestSubscribeFallsBackToRecordAfterEviction 覆盖 AC-5：job 淘汰后订阅仍要能回放日志并给终态，
// 否则 ws.streamJobLog 会回 lost，Server 把已完成的构建判失败。
func TestSubscribeFallsBackToRecordAfterEviction(t *testing.T) {
	manager := newLifecycleManager(t, 0, time.Nanosecond)
	job := addFinishedJob(t, manager, "job-sub", time.Now().Add(-time.Hour))
	job.log.Log(StageExecuteCommand, "line-2")
	record := manager.records["job-sub"]
	record.LogFile = job.log.Path()
	record.State = StateSuccess
	manager.records["job-sub"] = record

	manager.sweepCompleted()
	if _, ok := manager.jobs["job-sub"]; ok {
		t.Fatalf("job must be evicted before subscribe fallback test")
	}
	events, channel, cancel, err := manager.Subscribe("job-sub", 0)
	if err != nil {
		t.Fatalf("subscribe after eviction: %v", err)
	}
	defer cancel()
	if _, ok := <-channel; ok {
		t.Fatalf("replay channel must be closed (terminal)")
	}
	if len(events) < 2 {
		t.Fatalf("events=%d want at least 2 (log lines + exit)", len(events))
	}
	last := events[len(events)-1]
	if last.Type != TypeExit || last.State != StateSuccess {
		t.Fatalf("last event must be exit/success, got %+v", last)
	}
	logLines := 0
	for _, event := range events {
		if event.Type == TypeLog {
			logLines++
		}
	}
	if logLines == 0 {
		t.Fatalf("no log events replayed")
	}
}

// TestSubscribeExitSeqSurvivesServerLastSeq 覆盖 B7：服务端带更大的 lastSeq 重连时，
// 回放的 exit 事件 seq 必须 > fromSeq，否则会被服务端 `seq <= lastSeq` 去重丢掉。
func TestSubscribeExitSeqSurvivesServerLastSeq(t *testing.T) {
	manager := newLifecycleManager(t, 0, time.Nanosecond)
	job := addFinishedJob(t, manager, "job-seq", time.Now().Add(-time.Hour))
	record := manager.records["job-seq"]
	record.LogFile = job.log.Path()
	record.State = StateSuccess
	record.LastSeq = 30000
	manager.records["job-seq"] = record
	manager.sweepCompleted()

	for _, fromSeq := range []int{0, 100, 25000, 30000, 30001} {
		events, _, cancel, err := manager.Subscribe("job-seq", fromSeq)
		if err != nil {
			t.Fatalf("fromSeq=%d subscribe: %v", fromSeq, err)
		}
		cancel()
		last := events[len(events)-1]
		if last.Type != TypeExit {
			t.Fatalf("fromSeq=%d last event must be exit", fromSeq)
		}
		if fromSeq > 0 && last.Seq <= fromSeq {
			t.Fatalf("fromSeq=%d exit seq=%d must be greater than fromSeq", fromSeq, last.Seq)
		}
	}
}
