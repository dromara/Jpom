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
#                          [--user USER] [--group GROUP] [--java-home DIR]
#                          [--memory-high SIZE] [--memory-max SIZE]
#                          [--dry-run] [--force]
#
#   --base      插件端根目录（含 bin/、lib/ 或 bin/agent），默认脚本所在目录的上一级
#               传入相对路径会自动绝对化（systemd 只接受绝对路径）
#   --engine    默认 auto：存在 bin/agent 判为 go，存在 bin/Agent.sh 判为 java
#   --instance  实例序号，默认 1：1 → jpom-agent.service；N≥2 → jpom-agent-N.service
#               仅 Go 引擎支持同机多实例；Java 引擎用 --instance N≥2 会直接报错（见下）
#   --user      运行用户，默认当前登录用户
#   --group     运行用户主组，默认 id -gn <--user>
#   --java-home JDK 根目录（仅 java 引擎），默认取 $JAVA_HOME；未设置时依次尝试
#               /usr/bin/java 与 PATH 中的 java 反推 JDK 根，都拿不到则报错并要求传 --java-home
#   --dry-run   只打印生成的单元内容，不写文件、不需要 root
#   --memory-high/--memory-max
#               cgroup 软/硬内存上限（systemd 写法，如 1G、1536M）。
#               缺省：go 引擎 1G / 1536M（Go 没有 JVM 的 -Xmx，异常大分配会吃满整机，
#               硬限保证被 OOM 杀掉的是插件端自己而不是整机）；java 引擎不设置
#               （-Xmx 已封顶，再加 cgroup 硬限会误杀）。传 0 表示不设置。
#   --force     单元已存在时覆盖
#
# 限制（Java 多实例）：
#   Java 插件端 Agent.sh 用固定进程标记 JPOM_AGENT_APPLICATION 识别进程，同机第二个 Java 实例
#   会误判「已在运行」、stop 会双杀，因此本安装器拒绝 --engine java --instance N≥2。
#   需要同机多实例时请用 Go 引擎，或改用独立用户/独立机器。
#
set -euo pipefail

BASE=""
ENGINE="auto"
MEMORY_HIGH=""
MEMORY_MAX=""
INSTANCE=1
RUN_USER="${SUDO_USER:-${USER:-}}"
RUN_GROUP=""
JAVA_HOME_ARG=""
DRY_RUN=0
FORCE=0

die() {
  echo "错误：$*" >&2
  exit 2
}

# require_single_line <参数名> <值>：单元文件是逐行解析的，换行/控制字符会被当成新指令注入
require_single_line() {
  case "$2" in
    *[[:cntrl:]]*) die "$1 不能包含换行或控制字符（收到：$(printf '%q' "$2")）" ;;
  esac
}

while [ $# -gt 0 ]; do
  case "$1" in
    --base) BASE="${2:?--base 需要一个目录参数}"; shift 2 ;;
    --engine) ENGINE="${2:?--engine 需要一个取值}"; shift 2 ;;
    --instance) INSTANCE="${2:?--instance 需要一个序号}"; shift 2 ;;
    --user) RUN_USER="${2:?--user 需要一个用户名}"; shift 2 ;;
    --group) RUN_GROUP="${2:?--group 需要一个组名}"; shift 2 ;;
    --java-home) JAVA_HOME_ARG="${2:?--java-home 需要一个目录}"; shift 2 ;;
    --memory-high) MEMORY_HIGH="${2:?--memory-high 需要一个值（如 1G）}"; shift 2 ;;
    --memory-max) MEMORY_MAX="${2:?--memory-max 需要一个值（如 1536M）}"; shift 2 ;;
    --dry-run) DRY_RUN=1; shift ;;
    --force) FORCE=1; shift ;;
    -h|--help) sed -n '2,32p' "$0"; exit 0 ;;
    *) echo "未知参数：$1" >&2; exit 2 ;;
  esac
done

# 换行/控制字符在解析阶段就拒绝：--base 会进入 ExecStart/PIDFile，--user/--group 会进入 User/Group
[ -z "$BASE" ] || require_single_line --base "$BASE"
[ -z "$RUN_USER" ] || require_single_line --user "$RUN_USER"
[ -z "$RUN_GROUP" ] || require_single_line --group "$RUN_GROUP"
[ -z "$JAVA_HOME_ARG" ] || require_single_line --java-home "$JAVA_HOME_ARG"
[ -z "$MEMORY_HIGH" ] || require_single_line --memory-high "$MEMORY_HIGH"
[ -z "$MEMORY_MAX" ] || require_single_line --memory-max "$MEMORY_MAX"

script_dir=$(cd "$(dirname "$0")" && pwd)
[ -n "$BASE" ] || BASE=$(cd "$script_dir/.." && pwd)
[ -d "$BASE" ] || { echo "错误：--base 目录不存在：$BASE" >&2; exit 2; }
# systemd 的 ExecStart/PIDFile 只接受绝对路径，且不做 shell 展开：这里先绝对化并解开符号链接
BASE=$(cd "$BASE" && pwd -P)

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

# --instance：只接受 1、2、3…（拒绝 0、007、+2、2abc 之类的写法，避免单元名悄悄变成 jpom-agent-0.service）
[[ "$INSTANCE" =~ ^[1-9][0-9]*$ ]] || die "--instance 必须是正整数（1、2、3…），当前：$INSTANCE"
if [ "$INSTANCE" = "1" ]; then
  UNIT="jpom-agent.service"
else
  UNIT="jpom-agent-$INSTANCE.service"
fi

# Java 多实例会因固定进程标记互相误判（Agent.sh 的 PID_TAG=JPOM_AGENT_APPLICATION 无法区分实例）
if [ "$ENGINE" = "java" ] && [ "$INSTANCE" != "1" ]; then
  die "Java 插件端当前不支持同机多实例托管（--engine java --instance $INSTANCE）。
      原因：Agent.sh 用固定进程标记 JPOM_AGENT_APPLICATION 识别进程，同机第二个 Java 实例会误判「已在运行」、stop 会双杀。
      请使用独立用户/独立机器，或改用 --engine go 的独立实例；后续版本再做 Java 多实例支持。"
fi
# 内存上限缺省值：只有 Go 引擎默认加（没有 JVM 堆上限）；Java 引擎由 -Xmx 兜底，
# 额外加 cgroup 硬限会在构建/大文件场景下误杀，需显式传参才设置。
if [ "$ENGINE" = "go" ]; then
  [ -n "$MEMORY_HIGH" ] || MEMORY_HIGH="1G"
  [ -n "$MEMORY_MAX" ] || MEMORY_MAX="1536M"
fi
[ "$MEMORY_HIGH" = "0" ] && MEMORY_HIGH=""
[ "$MEMORY_MAX" = "0" ] && MEMORY_MAX=""

UNIT_PATH="/etc/systemd/system/$UNIT"

[ -n "$RUN_USER" ] || die "无法确定运行用户，请用 --user 指定"
if [ -z "$RUN_GROUP" ]; then
  RUN_GROUP=$(id -gn "$RUN_USER" 2>/dev/null || true)
fi
[ -n "$RUN_GROUP" ] || die "无法确定 --user $RUN_USER 的主组，请用 --group 指定"

# JAVA_HOME 解析（仅 java 引擎）：systemd 的最小环境里没有 JAVA_HOME/PATH，
# 单元里不注入时 Agent.sh 会直接报 Cannot find a Java JDK（Service.sh 以前是手工注入的）。
# java_home_of <可执行文件>：从 <JDK>/bin/java 反推 JDK 根（解开符号链接后取上两级）
java_home_of() {
  local binary="$1" real root
  [ -n "$binary" ] || return 1
  [ -x "$binary" ] || return 1
  real=$(readlink -f "$binary" 2>/dev/null || true)
  [ -n "$real" ] || return 1
  root=$(dirname "$(dirname "$real")")
  [ -x "$root/bin/java" ] || return 1
  printf '%s' "$root"
}

JAVA_HOME_DIR=""
if [ "$ENGINE" = "java" ]; then
  JAVA_HOME_DIR="${JAVA_HOME_ARG:-${JAVA_HOME:-}}"
  if [ -z "$JAVA_HOME_DIR" ]; then
    for java_candidate in /usr/bin/java "$(command -v java 2>/dev/null || true)"; do
      JAVA_HOME_DIR=$(java_home_of "$java_candidate") && break
      JAVA_HOME_DIR=""
    done
  fi
  [ -n "$JAVA_HOME_DIR" ] || die "找不到 Java：未设置 \$JAVA_HOME，也无法从 /usr/bin/java 或 PATH 中的 java 反推 JDK 根；请用 --java-home DIR 指定"
  [ -x "$JAVA_HOME_DIR/bin/java" ] || die "--java-home 无效（缺少 bin/java）：$JAVA_HOME_DIR"
  JAVA_HOME_DIR=$(cd "$JAVA_HOME_DIR" && pwd -P)
fi

# unit_quote：systemd 的 ExecStart/ExecStop 按自身引号规则切词，
# 路径含空格必须整体加双引号；% 在单元文件里是 specifier 前缀，转义为 %%
unit_quote() {
  local value="${1//%/%%}"
  printf '"%s"' "$value"
}

# unit_path：单值路径指令（PIDFile）不能加引号——systemd 会把引号当成路径的一部分，
# 生成 PIDFile="/x/agent.pid" 时启动会报 Can not open PID file /run/"/x/agent.pid"。
# 这里只转义 %，其余原样输出。
unit_path() {
  printf '%s' "${1//%/%%}"
}

# 两个引擎渲染出的单元除 ExecStart/Description 与 Java 的 Environment 外必须逐字一致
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
PIDFile=$(unit_path "$BASE/bin/agent.pid")
User=${RUN_USER}
Group=${RUN_GROUP}
Environment="JPOM_SERVICE=${UNIT}"
EOF
  # 内存上限：Go 引擎默认 MemoryHigh=1G / MemoryMax=1536M。
  # 硬限保证异常大分配时被 OOM 杀掉的是插件端自己（systemd 会按 Restart=always 拉起），
  # 而不是让整机 swap 抖动到连不上去。软限让内核提前回收而不是等到触顶。
  [ -z "$MEMORY_HIGH" ] || printf 'MemoryHigh=%s\n' "$MEMORY_HIGH"
  [ -z "$MEMORY_MAX" ] || printf 'MemoryMax=%s\n' "$MEMORY_MAX"
  # Java 引擎必须显式注入 JDK：systemd 的默认 PATH 不足以让 Agent.sh 找到 java
  # （Go 引擎不注入：静态二进制不依赖 JDK 与 PATH）
  if [ "$ENGINE" = "java" ]; then
    cat <<EOF
Environment="JAVA_HOME=${JAVA_HOME_DIR}"
Environment="PATH=${JAVA_HOME_DIR}/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
EOF
  fi
  cat <<EOF
# 不让 systemd 按 cgroup 连带结束同单元的其它进程：
# 插件端自管的项目/脚本进程由插件端自己的停止逻辑处理，避免「重启 A 把 B 带走」。
KillMode=process
SendSIGKILL=yes
Restart=always
RestartSec=5
ExecStart=$(unit_quote "$INIT_SCRIPT") start -s
ExecStop=$(unit_quote "$INIT_SCRIPT") stop
TimeoutStartSec=120
TimeoutStopSec=120

[Install]
WantedBy=multi-user.target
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
# enable 失败必须让安装失败退出：以前用 || true 吞掉，主机重启后才发现插件端根本没自启
if ! systemctl enable "$UNIT"; then
  echo "错误：systemctl enable $UNIT 失败 —— 单元已写入 $UNIT_PATH，但主机重启后插件端不会自启" >&2
  echo "      排查：systemctl status $UNIT / journalctl -xe；修复后手动执行 systemctl enable $UNIT" >&2
  exit 4
fi
echo "已安装单元：$UNIT（engine=$ENGINE, base=$BASE, user=$RUN_USER:$RUN_GROUP）"
echo "启动：systemctl start $UNIT    查看状态：systemctl status $UNIT"
