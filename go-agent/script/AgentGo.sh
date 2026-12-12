#!/usr/bin/env bash
#
# Copyright (c) 2019 Of Him Code Technology Studio
# Jpom is licensed under Mulan PSL v2.
# You can use this software according to the terms and conditions of the Mulan PSL v2.
# You may obtain a copy of Mulan PSL v2 at:
# 			http://license.coscl.org.cn/MulanPSL2
# THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
# See the Mulan PSL v2 for more details.
#

# description: Jpom Go 插件端服务脚本（与 Java 的 Agent.sh 用法保持一致）
# 用法：AgentGo.sh {start|stop|restart|status|upgrade} [-s] [-k]
#   -s  与 Java 脚本兼容的静默模式（输出始终重定向到 logs/stdout.log）
#   -k  / --supervisor  启用脚本级守护（进程退出后自动拉起；等价于 JPOM_AGENT_SUPERVISOR=1）
#
# PID 约定（CONTRACT §4）：Go 进程监听成功后自己原子写入 <base>/bin/agent.pid，
# 正常退出时删除；本脚本 start 以该文件为准确认启动，$! 仅作回退。
#
# 会话约定：start 优先用 setsid 让进程脱离调用方（脚本执行会话、缓存 shell、CI 会话）
# 的会话与进程组。syscall.Exec 自升级不改变 SID/PGID，不脱离时升级后的新进程仍会被
# 调用方一侧的清理动作连带终止；脱离后只有本机明确按 pid 的停止动作才能结束它。
#
# 安装布局：
#   <base>/bin/agent         Go 二进制
#   <base>/bin/AgentGo.sh    本脚本
#   <base>/conf/application.yml
#   <base>/data logs tmp project-log
#
set -euo pipefail

bin_abs_path=$(cd "$(dirname "$0")" && pwd)
base=$(cd "$bin_abs_path/.." && pwd)
binary="$base/bin/agent"
pidfile="$base/bin/agent.pid"
supervisor_pidfile="$base/bin/supervisor.pid"
stop_flag="$base/bin/agent.stop"
logs="$base/logs"
stdout="$logs/stdout.log"
self="$bin_abs_path/$(basename "$0")"

mkdir -p "$logs" "$base/data" "$base/tmp" "$base/project-log"

# Go 运行时软内存上限（GOMEMLIMIT）：Go 没有 JVM 的 -Xmx，异常的大分配会直接向内核
# 要内存并把整台机器拖死（实测一次「查看日志」就能涨到文件体积的数倍）。
# 默认 1 GiB：正常读取路径已按上限/流式处理，本项只让异常路径提前 GC 而不是吃满整机。
# 显式设置 GOMEMLIMIT（含设为 off/0）时以外部值为准。
if [ -z "${GOMEMLIMIT+x}" ]; then
  export GOMEMLIMIT=1GiB
fi

mode="${1:-start}"
if [ "$#" -gt 0 ]; then shift; fi

supervise=0
for arg in "$@"; do
  case "$arg" in
    -k|--supervisor) supervise=1 ;;
    -s) : ;;  # 兼容 Java 脚本的静默模式：输出本来就在 logs/stdout.log
    *)
      echo "未知参数: $arg" >&2
      exit 2
      ;;
  esac
done
case "${JPOM_AGENT_SUPERVISOR:-}" in
  1|true|yes|on) supervise=1 ;;
esac

running_pid() {
  if [ -f "$pidfile" ]; then
    local pid
    pid=$(cat "$pidfile" 2>/dev/null || true)
    if [ -n "$pid" ] && kill -0 "$pid" 2>/dev/null; then
      echo "$pid"
      return 0
    fi
  fi
  return 1
}

running_supervisor() {
  if [ -f "$supervisor_pidfile" ]; then
    local pid
    pid=$(cat "$supervisor_pidfile" 2>/dev/null || true)
    if [ -n "$pid" ] && kill -0 "$pid" 2>/dev/null; then
      echo "$pid"
      return 0
    fi
  fi
  return 1
}

check_binary() {
  if [ ! -x "$binary" ]; then
    echo "找不到可执行文件: $binary（请确认 Go 插件端已解压到 $base）" >&2
    exit 1
  fi
}

# detach_cmd 输出脱离会话的命令前缀（没有 setsid 时为空，并给出提示）
detach_cmd() {
  if command -v setsid >/dev/null 2>&1; then
    echo "setsid"
  fi
}

session_of() {
  ps -o sid= -p "$1" 2>/dev/null | tr -d ' ' || true
}

report_detached() {
  local pid=$1
  local sid
  sid=$(session_of "$pid")
  if [ -z "$sid" ]; then
    return 0
  fi
  local sup=""
  [ -f "$supervisor_pidfile" ] && sup=$(cat "$supervisor_pidfile" 2>/dev/null || true)
  if [ "$sid" = "$pid" ]; then
    echo "已脱离调用方会话 (sid=$sid)"
  elif [ -n "$sup" ] && [ "$sid" = "$sup" ]; then
    # -k 守护模式：agent 由守护进程持有会话，这是预期结果，不是告警
    echo "会话由守护进程持有 (sid=$sid, 守护 pid=$sup)"
  else
    echo "警告: 未能脱离调用方会话 (sid=$sid, pid=$pid)：升级后被调用方一侧清理时会被连带终止，建议安装 setsid 或用 -k 守护" >&2
  fi
}

# wait_agent_pid <child|""> <loops> ：按 pid 文件确认插件端就绪，默认 5 秒（50 x 0.1s）
wait_agent_pid() {
  local child=$1
  local loops=${2:-50}
  local i=0
  local pid=""
  while [ "$i" -lt "$loops" ]; do
    if pid=$(running_pid); then
      echo "$pid"
      return 0
    fi
    if [ -n "$child" ] && ! kill -0 "$child" 2>/dev/null; then
      return 1
    fi
    i=$((i + 1))
    sleep 0.1
  done
  return 1
}

start_plain() {
  local detach child pid
  detach=$(detach_cmd)
  if [ -n "$detach" ]; then
    "$detach" nohup "$binary" -base "$base" >>"$stdout" 2>&1 </dev/null &
  else
    nohup "$binary" -base "$base" >>"$stdout" 2>&1 </dev/null &
  fi
  child=$!
  if pid=$(wait_agent_pid "$child"); then
    checkCgroupOwnership "$pid"
    echo "Jpom Go Agent 启动成功 (pid=$pid)，日志: $stdout"
    report_detached "$pid"
    return 0
  fi
  if kill -0 "$child" 2>/dev/null; then
    # 回退：兼容不写 pid 文件的旧版二进制，使用 $! 作为 PID。
    echo "$child" >"$pidfile"
    echo "Jpom Go Agent 启动成功 (pid=$child，脚本回退 PID)，日志: $stdout"
    report_detached "$child"
    return 0
  fi
  rm -f "$pidfile"
  echo "Jpom Go Agent 启动失败，请查看 $stdout" >&2
  exit 1
}

start_supervisor() {
  local detach spid pid
  detach=$(detach_cmd)
  if [ -n "$detach" ]; then
    "$detach" nohup bash "$self" __supervise >>"$stdout" 2>&1 </dev/null &
  else
    nohup bash "$self" __supervise >>"$stdout" 2>&1 </dev/null &
  fi
  spid=$!
  echo "$spid" >"$supervisor_pidfile"
  # 守护场景给足 20 秒（200 x 0.1s）：插件端起不来时必须让调用方拿到失败退出码，
  # 不能只因为「守护进程还活着」就报启动成功（升级流程会据此误判保活已生效）。
  if pid=$(wait_agent_pid "$spid" 200); then
    echo "Jpom Go Agent 启动成功 (pid=$pid，守护 pid=$spid)，日志: $stdout"
    report_detached "$spid"
    return 0
  fi
  if kill -0 "$spid" 2>/dev/null; then
    # 守护还活着但插件端始终没就绪：这是「起不来」，不是「启动成功」
    rm -f "$supervisor_pidfile"
    kill "$spid" 2>/dev/null || true
    echo "Jpom Go Agent 未在 20 秒内就绪（未生成 $pidfile），启动失败；请查看 $stdout" >&2
    exit 1
  fi
  rm -f "$supervisor_pidfile"
  echo "Jpom Go Agent 守护启动失败，请查看 $stdout" >&2
  exit 1
}

# supervise_loop 是 -k 的实现：以前台方式反复拉起二进制，退出条件只有停止标记
# 或「连续 10 次在 5 秒内退出」（配置/端口错误时避免无限重启刷日志）。
supervise_loop() {
  local fast=0 started elapsed rc
  echo "jpom go agent supervisor started pid=$$ at $(date -Is)"
  while [ ! -f "$stop_flag" ]; do
    started=$(date +%s)
    set +e
    "$binary" -base "$base" >>"$stdout" 2>&1 </dev/null
    rc=$?
    set -e
    if [ -f "$stop_flag" ]; then
      break
    fi
    elapsed=$(( $(date +%s) - started ))
    if [ "$elapsed" -lt 5 ]; then
      fast=$((fast + 1))
    else
      fast=0
    fi
    if [ "$fast" -ge 10 ]; then
      echo "jpom go agent supervisor stopped: 10 consecutive fast exits (last rc=$rc)" >>"$stdout"
      break
    fi
    echo "jpom go agent exited (rc=$rc, uptime=${elapsed}s), restarting in 2s" >>"$stdout"
    sleep 2
  done
  echo "jpom go agent supervisor exit"
}

# 与 Agent.sh 同一契约：拒绝在 Jpom 脚本执行环境里启动常驻插件端（会继承插件端服务单元的 cgroup）
checkScriptExecEnv() {
  if [ "${JPOM_SCRIPT_EXEC:-}" = "1" ] && [ "${JPOM_ALLOW_AGENT_IN_SCRIPT:-}" != "1" ]; then
    echo "错误：检测到当前在 Jpom 脚本执行环境中启动插件端（JPOM_SCRIPT_EXEC=1）。" >&2
    echo "      这样启动的进程会继承插件端的 systemd cgroup，插件端升级/重启时会被一并终止。" >&2
    echo "      请改用统一的 systemd 单元托管（bin/install-service.sh），或设置 JPOM_ALLOW_AGENT_IN_SCRIPT=1 明确放行。" >&2
    exit 3
  fi
}

# 启动后自检：本进程若属于某个 jpom-agent*.service 且不是自己的单元，提示会被连带终止
checkCgroupOwnership() {
  local pid="$1" cgroup unit
  cgroup=$(head -1 /proc/"$pid"/cgroup 2>/dev/null) || return 0
  unit=$(printf '%s' "$cgroup" | sed -n 's#.*\(jpom-agent[^/]*\.service\).*#\1#p')
  [ -z "$unit" ] && return 0
  if [ -n "${JPOM_SERVICE:-}" ] && [ "$unit" = "${JPOM_SERVICE}" ]; then
    return 0
  fi
  echo "警告：当前插件端进程属于 systemd 单元 $unit 的 cgroup（不是由独立单元托管），" >&2
  echo "      该单元重启时本进程会被一并终止；建议用 bin/install-service.sh 安装为独立单元。" >&2
}

start() {
  local pid
  # 幂等 start：已运行（含守护模式）时退出 0，健康检查脚本与 systemd Restart 都靠这个语义
  if pid=$(running_supervisor); then
    echo "Jpom Go Agent 守护已在运行 (pid=$pid)"
    return 0
  fi
  if pid=$(running_pid); then
    echo "Jpom Go Agent 已在运行 (pid=$pid)"
    return 0
  fi
  # 只有确实要 fork 新进程时才校验脚本执行环境（已运行时上面已 return 0）
  checkScriptExecEnv
  check_binary
  rm -f "$pidfile" "$supervisor_pidfile" "$stop_flag"
  if [ "$supervise" = "1" ]; then
    start_supervisor
  else
    start_plain
  fi
}

stop() {
  local pid spid stopped=0
  # 先立停止标记：守护看到标记后不再拉起，避免「停止后又被守护复活」
  : >"$stop_flag"
  if spid=$(running_supervisor); then
    kill "$spid" 2>/dev/null || true
    for _ in $(seq 1 100); do
      if ! kill -0 "$spid" 2>/dev/null; then break; fi
      sleep 0.1
    done
    kill -9 "$spid" 2>/dev/null || true
    stopped=1
  fi
  if pid=$(running_pid); then
    kill "$pid" 2>/dev/null || true
    for _ in $(seq 1 100); do
      if ! kill -0 "$pid" 2>/dev/null; then break; fi
      sleep 0.1
    done
    if kill -0 "$pid" 2>/dev/null; then
      echo "进程未在 10 秒内退出，强制结束 (pid=$pid)" >&2
      kill -9 "$pid" 2>/dev/null || true
    fi
    stopped=1
  fi
  rm -f "$pidfile" "$supervisor_pidfile" "$stop_flag"
  if [ "$stopped" = "1" ]; then
    echo "Jpom Go Agent 已停止"
  else
    echo "Jpom Go Agent 未运行"
  fi
}

status() {
  local pid spid
  if spid=$(running_supervisor); then
    echo "Jpom Go Agent 守护运行中 (pid=$spid)"
  fi
  if pid=$(running_pid); then
    echo "Jpom Go Agent 正在运行 (pid=$pid)"
    report_detached "$pid"
    exit 0
  fi
  echo "Jpom Go Agent 未运行"
  exit 1
}

# 重启/升级前记录当前是否处于 -k 守护模式：升级后再起时必须保持同一模式，
# 否则一次 upgrade 就把守护静默降级成裸进程（下次升级又会被调用方连带终止）。
current_supervisor() {
  if running_supervisor >/dev/null 2>&1; then
    echo 1
  else
    echo 0
  fi
}

restart_keep_mode() {
  local sup
  # 先守卫后停止：守卫失败时不能把正在运行的插件端停掉（否则 start 再被拒 = 节点硬离线）
  checkScriptExecEnv
  sup=$(current_supervisor)
  stop
  if [ "$sup" = "1" ]; then
    supervise=1
  fi
  start
}

case "$mode" in
  start) start ;;
  stop) stop ;;
  restart) restart_keep_mode ;;
  status) status ;;
  upgrade) restart_keep_mode ;;
  __supervise) supervise_loop ;;
  *)
    echo "用法: $0 {start|stop|restart|status|upgrade} [-s] [-k]" >&2
    exit 2
    ;;
esac
