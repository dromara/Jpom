#!/usr/bin/env bash
#
# Jpom 插件端 systemd 单元安装器（Java / Go 两个实现共用同一份，用法与单元形态完全一致）
#
# 为什么需要（2026-12-03 复盘）：
#   插件端如果用「另一个插件端的节点脚本」拉起（demo 的 demo-go-agent-install 就是这样做的），
#   拉起的进程会继承创建者的 systemd cgroup；插件端升级执行 systemctl restart 时，
#   systemd 按 KillMode 向整个 cgroup 发信号，另一个插件端会被连带终止。
#   统一做法：每个插件端实例由**自己的 systemd 单元**托管，引擎只决定 ExecStart 指向哪个启停脚本。
#
# 用法：
#   bin/install-service.sh [--base DIR] [--engine auto|java|go] [--instance N]
#                          [--user USER] [--dry-run] [--force]
#
#   --base      插件端根目录（含 bin/、lib/ 或 bin/agent），默认脚本所在目录的上一级
#   --engine    默认 auto：存在 bin/agent 判为 go，存在 bin/Agent.sh 判为 java
#   --instance  实例序号，默认 1：1 → jpom-agent.service；N≥2 → jpom-agent-N.service（与引擎无关）
#   --user      运行用户，默认当前登录用户
#   --dry-run   只打印生成的单元内容，不写文件、不需要 root
#   --force     单元已存在时覆盖
#
set -euo pipefail

BASE=""
ENGINE="auto"
INSTANCE=1
RUN_USER="${SUDO_USER:-${USER:-}}"
DRY_RUN=0
FORCE=0

while [ $# -gt 0 ]; do
  case "$1" in
    --base) BASE="${2:?}"; shift 2 ;;
    --engine) ENGINE="${2:?}"; shift 2 ;;
    --instance) INSTANCE="${2:?}"; shift 2 ;;
    --user) RUN_USER="${2:?}"; shift 2 ;;
    --dry-run) DRY_RUN=1; shift ;;
    --force) FORCE=1; shift ;;
    -h|--help) sed -n '2,30p' "$0"; exit 0 ;;
    *) echo "未知参数：$1" >&2; exit 2 ;;
  esac
done

script_dir=$(cd "$(dirname "$0")" && pwd)
[ -n "$BASE" ] || BASE=$(cd "$script_dir/.." && pwd)
[ -d "$BASE" ] || { echo "错误：--base 目录不存在：$BASE" >&2; exit 2; }

if [ "$ENGINE" = "auto" ]; then
  if [ -x "$BASE/bin/AgentGo.sh" ] && [ -x "$BASE/bin/agent" ]; then
    ENGINE=go
  elif [ -x "$BASE/bin/Agent.sh" ]; then
    ENGINE=java
  else
    echo "错误：无法判断插件端引擎（缺少 bin/AgentGo.sh+bin/agent 或 bin/Agent.sh），请用 --engine 指定" >&2
    exit 2
  fi
fi

case "$ENGINE" in
  java) INIT_SCRIPT="$BASE/bin/Agent.sh" ;;
  go)   INIT_SCRIPT="$BASE/bin/AgentGo.sh" ;;
  *) echo "错误：--engine 只能是 auto|java|go" >&2; exit 2 ;;
esac
EXEC_START="$INIT_SCRIPT start -s"
EXEC_STOP="$INIT_SCRIPT stop"

case "$INSTANCE" in
  ''|*[!0-9]*) echo "错误：--instance 必须是正整数" >&2; exit 2 ;;
esac
if [ "$INSTANCE" = "1" ]; then
  UNIT="jpom-agent.service"
else
  UNIT="jpom-agent-$INSTANCE.service"
fi
UNIT_PATH="/etc/systemd/system/$UNIT"

# 两个引擎渲染出的单元除 ExecStart 与 Description 里的引擎名外必须逐字一致
render_unit() {
  cat <<EOF
[Unit]
Description=Jpom agent (${ENGINE}, instance ${INSTANCE})
After=network.target
After=network-online.target
Wants=network-online.target

[Service]
# 启停脚本自己会 daemonize 并写 bin/agent.pid（Java/Go 两端同一契约），因此用 forking + PIDFile
Type=forking
PIDFile=${BASE}/bin/agent.pid
User=${RUN_USER}
Group=${RUN_USER}
Environment="JPOM_SERVICE=${UNIT}"
# 不让 systemd 按 cgroup 连带结束同单元的其它进程：
# 插件端自管的项目/脚本进程由插件端自己的停止逻辑处理，避免「重启 A 把 B 带走」。
KillMode=process
SendSIGKILL=yes
Restart=always
RestartSec=5
ExecStart=${EXEC_START}
ExecStop=${EXEC_STOP}
TimeoutStartSec=120
TimeoutStopSec=120
EOF
}

if [ "$DRY_RUN" = "1" ]; then
  echo "== $UNIT =="
  render_unit
  exit 0
fi

if [ "$(id -u)" != "0" ]; then
  echo "错误：写入 $UNIT_PATH 需要 root，请用 sudo 执行，或先 --dry-run 查看内容" >&2
  exit 2
fi
if [ -f "$UNIT_PATH" ] && [ "$FORCE" != "1" ]; then
  echo "错误：$UNIT_PATH 已存在；确认要覆盖请加 --force" >&2
  exit 3
fi

render_unit > "$UNIT_PATH"
chmod 644 "$UNIT_PATH"
systemctl daemon-reload
systemctl enable "$UNIT" >/dev/null 2>&1 || true
echo "已安装单元：$UNIT（engine=$ENGINE, base=$BASE, user=$RUN_USER）"
echo "启动：systemctl start $UNIT    查看状态：systemctl status $UNIT"
