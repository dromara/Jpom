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
	"sort"
	"time"
)

// 已完成的 job 生命周期收口。
//
// 历史问题：jobs 只增不删、JobLog 的文件句柄也不关闭，于是每跑一个构建就常驻
// 1 个 fd + 一份事件环（容量 25000 条 × 单行 8 KiB），构建次数一多就把 fd 和内存
// 吃满（dev 上 8 天 4 个构建仍开着 4 个已结束 job 的日志 fd）。这里按「最近 N 个 +
// TTL」淘汰，并尊重活跃订阅者（有人在看日志就不淘汰，否则前端会突然 lost）。

// startSweeper 启动后台淘汰循环（间隔 sweepInterval，默认 30s）。
func (m *Manager) startSweeper() {
	interval := m.sweepInterval
	if interval <= 0 {
		interval = 30 * time.Second
	}
	go func() {
		ticker := time.NewTicker(interval)
		defer ticker.Stop()
		for range ticker.C {
			m.sweepCompleted()
		}
	}()
}

// sweepCompleted 淘汰超出保留窗口的已完成 job。
//
// 保留规则：按终态时间从新到旧，前 keepJobs 个保留；其余中超过 keepCompleted 的淘汰，
// 超出 keepJobs 的也淘汰。有活跃日志订阅者的 job 本轮跳过（订阅结束后的下一轮再处理）。
func (m *Manager) sweepCompleted() {
	type candidate struct {
		id       string
		finished time.Time
	}
	m.mu.Lock()
	candidates := make([]candidate, 0, len(m.jobs))
	for id, job := range m.jobs {
		if !job.terminal() || job.subscribers() > 0 {
			continue
		}
		candidates = append(candidates, candidate{id: id, finished: job.finishedAtTime()})
	}
	m.mu.Unlock()
	if len(candidates) == 0 {
		return
	}
	sort.Slice(candidates, func(i, j int) bool {
		return candidates[i].finished.After(candidates[j].finished)
	})
	now := time.Now()
	for index, item := range candidates {
		expired := m.keepCompleted > 0 && now.Sub(item.finished) > m.keepCompleted
		if index < m.keepJobs && !expired {
			continue
		}
		m.evict(item.id)
	}
}

// evict 是 job 释放的唯一收口点：关日志（fd + 事件环）、从内存表移除。
//
// 状态查询/产物下载在 job 不在内存时会回查 records 与磁盘（见 Status/ZipPath），
// 因此淘汰不影响「查历史构建」的语义。
func (m *Manager) evict(jobID string) {
	m.mu.Lock()
	job, ok := m.jobs[jobID]
	if ok {
		delete(m.jobs, jobID)
	}
	m.mu.Unlock()
	if !ok {
		return
	}
	if job.log != nil {
		_ = job.log.Close()
	}
}
