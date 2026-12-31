#!/bin/bash
#
# Copyright (c) 2019 Of Him Code Technology Studio
# Jpom is licensed under Mulan PSL v2.
# You can use this software according to the terms and conditions of the Mulan PSL v2.
# You may obtain a copy of Mulan PSL v2 at:
# 			http://license.coscl.org.cn/MulanPSL2
# THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
# See the Mulan PSL v2 for more details.
#


# 兼容通过 sh xxx.sh 调用（脚本依赖 bash 语法）
if [ -z "${BASH_VERSION:-}" ]; then
  exec bash "$0" "$@"
fi

# description: Auto-starts jpom agent

case "$(uname)" in
Linux)
  bin_abs_path=$(readlink -f "$(dirname "$0")")
  ;;
*)
  bin_abs_path=$(
    cd "$(dirname "$0")" || exit
    pwd
  )
  ;;
esac

command_exists() {
  command -v "$@" >/dev/null 2>&1
}

function errorExit() {
  echo "$1" 2>&2
  if [ "${mode}" == "-s" ]; then
    logStdout "$1"
  fi
  exit 1
}

function logStdout() {
  #		out stdout
  if [ ! -f "$Log" ]; then
    touch "$Log"
  fi
  echo "$1" >"$Log"
}

base=${bin_abs_path}/..

conf_path="${base}/conf"
Lib="${base}/lib/"
LogPath="${base}/logs/"
tmpdir="${base}/tmp/"
Log="${LogPath}/stdout.log"
logback_configurationFile="${conf_path}/logback.xml"
application_conf="${conf_path}/application.yml"
pidfile="$base/bin/agent.pid"

export JPOM_LOG=${LogPath}

PID_TAG="JPOM_AGENT_APPLICATION"
agent_log="${LogPath}/agent.log"

## set java path
if [ -z "$JAVA" ]; then
  JAVA=$(which java)
fi
if [ -z "$JAVA" ]; then
  if command_exists java; then
    JAVA="java"
  fi
fi
if [ -z "$JAVA" ]; then
  echo "Cannot find a Java JDK. Please set either set JAVA or put java (>=25) in your PATH." 2>&2
  exit 1
fi

# Spring Boot 4.2 / Jakarta EE 11 基线为 JDK 25：低于 25 直接拒绝启动并给出指引（仅 start 时校验；stop/status 不需要 JDK 25）
function checkJavaVersion() {
  local java_version java_major
  java_version=$($JAVA -version 2>&1 | awk -F'"' '/version/ {print $2; exit}')
  if [ -z "$java_version" ]; then
    java_version=$($JAVA -version 2>&1 | awk '/version/ {print $3; exit}')
  fi
  java_major=$(echo "$java_version" | awk -F. '{ if ($1 == "1") print $2; else print $1 }')
  case "$java_major" in
    ''|*[!0-9]*) ;;
    *)
      if [ "$java_major" -lt 25 ]; then
        errorExit "Jpom requires JDK 25 or later, but current Java is ${java_version}. Please install JDK 25+ and point JAVA_HOME/PATH to it. 需要 JDK 25 或更高版本，请安装后重启。需要 JDK 25 或更高版本，請安裝後重新啟動。"
      fi
      ;;
  esac
}

Java64Str=$($JAVA -version 2>&1 | grep -E '64-bit|64-Bit')
JAVA_OPTS="$JAVA_OPTS -Xss512k -XX:-OmitStackTraceInFastThrow -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=$LogPath"

# 说明：-XX:+UseFastAccessorMethods / -XX:+PrintAdaptiveSizePolicy / -XX:+PrintTenuringDistribution 在 JDK 9+ 已被移除，JDK 25 下直接导致启动失败，故删除

#-Xms500m -Xmx1024m
if [[ -z "${USR_JVM_SIZE}" ]]; then
  USR_JVM_SIZE="-Xms200m -Xmx600m"
fi

JAVA_OPTS="-server ${USR_JVM_SIZE} -XX:+UseG1GC -XX:MaxGCPauseMillis=250 -XX:+UseGCOverheadLimit -XX:+ExplicitGCInvokesConcurrent $JAVA_OPTS"
JAVA_OPTS="$JAVA_OPTS -Djava.awt.headless=true -Djava.net.preferIPv4Stack=true -Dfile.encoding=UTF-8"
JAVA_OPTS="$JAVA_OPTS -Dlogging.config=$logback_configurationFile -Dspring.config.location=$application_conf"
JAVA_OPTS="$JAVA_OPTS -Djava.io.tmpdir=$tmpdir"

# JDK 25 固定需要（--add-opens 自 JDK 9 起）
JAVA_OPTS="$JAVA_OPTS --add-opens=java.base/java.net=ALL-UNNAMED --add-opens=java.base/java.nio=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED --add-opens=java.base/jdk.internal.ref=ALL-UNNAMED"
if [[ -z "${RUN_ARG}" ]]; then
  MAIN_ARGS="$*"
else
  # docker run
  MAIN_ARGS="${RUN_ARG}"
fi

# mode -s -9
mode="$2"

RUN_JAR=""

function checkConfig() {
  if [ ! -d "$LogPath" ]; then
    mkdir -p "$LogPath"
  fi
  if [[ ! -f "$logback_configurationFile" ]] || [[ ! -f "$application_conf" ]]; then
    echo "Cannot find $application_conf or $logback_configurationFile"
    exit 1
  fi

  if [[ -z "${RUN_JAR}" ]]; then
    if [ -f "$Lib/run.bin" ]; then
      RUN_JAR=$(cat "$Lib/run.bin")
      if [ ! -f "$Lib/$RUN_JAR" ]; then
        echo "Cannot find $Lib/$RUN_JAR jar" 2>&2
        exit 1
      fi
      echo "specify running：${RUN_JAR}"
    else
      RUN_JAR=$(find "${Lib}" -type f -name "*.jar" -exec ls -t {} + | head -1 | sed 's#.*/##')
      # error
      if [[ -z "${RUN_JAR}" ]]; then
        echo "Jar not found"
        exit 2
      fi
      echo "automatic running：${RUN_JAR}"
    fi
  fi
  mkdir -p "$tmpdir"
}

function getPid() {
  cygwin=false
  linux=false
  case "$(uname)" in
  CYGWIN*)
    cygwin=true
    ;;
  Linux*)
    linux=true
    ;;
  esac
  if $cygwin; then
    JAVA_CMD="$JAVA_HOME\bin\java"
    JAVA_CMD=$(cygpath --path --unix "$JAVA_CMD")
    JAVA_PID=$(ps | grep "$JAVA_CMD" | awk '{print $1}')
  else
    if $linux; then
      JAVA_PID=$(ps -C java -f --width 1000 | grep "$PID_TAG" | grep -v grep | awk '{print $2}')
    else
      JAVA_PID=$(ps aux | grep "$PID_TAG" | grep -v grep | awk '{print $2}')
    fi
  fi
  echo "$JAVA_PID"
}

# See how we were called.
# 在 Jpom 脚本执行环境里启动插件端会被插件端服务单元的 cgroup 连带终止（升级/重启时 SIGTERM 整个 cgroup）：
# 脚本执行进程属于插件端进程树，setsid 只改会话、改不了 cgroup。这里直接拒绝，确有需要时显式放行。
checkScriptExecEnv() {
  if [ "${JPOM_SCRIPT_EXEC:-}" = "1" ] && [ "${JPOM_ALLOW_AGENT_IN_SCRIPT:-}" != "1" ]; then
    echo "错误：检测到当前在 Jpom 脚本执行环境中启动插件端（JPOM_SCRIPT_EXEC=1）。" >&2
    echo "      这样启动的进程会继承插件端的 systemd cgroup，插件端升级/重启时会被一并终止。" >&2
    echo "      请改用统一的 systemd 单元托管（bin/install-service.sh），或设置 JPOM_ALLOW_AGENT_IN_SCRIPT=1 明确放行。" >&2
    exit 3
  fi
}

# 启动后自检：若本进程属于某个 jpom-agent*.service 且不是它自己的单元，给出会被连带终止的警告
checkCgroupOwnership() {
  local pid="$1" cgroup unit
  cgroup=$(cat /proc/"$pid"/cgroup 2>/dev/null | head -1) || return 0
  unit=$(echo "$cgroup" | sed -n 's#.*\(jpom-agent[^/]*\.service\).*#\1#p')
  [ -z "$unit" ] && return 0
  if [ -n "${JPOM_SERVICE:-}" ] && [ "$unit" = "${JPOM_SERVICE}" ]; then
    return 0
  fi
  echo "警告：当前插件端进程属于 systemd 单元 $unit 的 cgroup（不是由独立单元托管），" >&2
  echo "      该单元重启时本进程会被一并终止；建议用 bin/install-service.sh 安装为独立单元。" >&2
}

function start() {
  checkJavaVersion
  echo $PID_TAG
  # check running
  pid=$(getPid)
  #echo "$pid"
  if [ "$pid" != "" ]; then
    # 幂等 start：健康检查脚本/单元 Restart 重复调用时必须退出 0，不能因为守卫变成失败
    echo "Running, please do not run repeatedly:$pid"
    exit 0
  fi
  # 只有确实要 fork 新进程时才校验脚本执行环境（已运行时上面已 exit 0）
  checkScriptExecEnv
  checkConfig

  if [ ! -f "$agent_log" ]; then
    touch "$agent_log"
  fi
  # start
  command="${JAVA} -Djpom.application.tag=${PID_TAG} ${JAVA_OPTS} -jar ${Lib}${RUN_JAR} ${MAIN_ARGS}"
  echo "$command" >"$Log"
  eval "nohup $command >>$Log 2>&1 &"
  echo $! >"$pidfile"

  pid=$(cat "$pidfile")
  checkCgroupOwnership "$pid"

  if [ "${mode}" == "-s" ] || [ "${mode}" == "upgrade" ]; then
    echo "silence auto exit 0,${pid}"
    exit 0
  fi
  echo "Jpom agent starting:$pid"
  pid=$(getPid)
  if [ "$pid" == "" ]; then
    echo "Please check the $Log for failure details"
    errorExit "Jpom agent Startup failed"
  fi
  tail -fn 0 --pid="$pid" "$agent_log"
}

function stop() {
  pid=$(getPid)
  killMode=""
  if [ "${mode}" == "-s" ] || [ "${mode}" == "upgrade" ]; then
    #	Compatible with online upgrade ./Agent.sh restart upgrade or ./Agent.sh restart -s
    killMode=""
  else
    killMode=${mode}
  fi
  if [ "$pid" != "" ]; then
    echo -n "jpom agent ( pid $pid) is running"
    echo
    echo -n $"Shutting down (kill $killMode $pid) jpom server: "
    if [ "$killMode" == "" ]; then
      kill "$pid"
    else
      kill "$killMode" "$pid"
    fi
    LOOPS=0
    while (true); do
      pid=$(getPid)
      if [ "$pid" == "" ]; then
        echo "Stop and end, in $LOOPS seconds"
        break
      fi
      ((LOOPS++)) || true
      sleep 1
    done
  else
    echo "jpom agent is stopped"
  fi
  eval "$(rm -f "$pidfile")"
}

function status() {
  pid=$(getPid)
  #echo "$pid"
  if [ "$pid" != "" ]; then
    echo "jpom agent running:$pid"
  else
    echo "jpom agent is stopped"
  fi
}

function usage() {
  echo "Usage: $0 {start|stop|restart|status}" 2>&2
  RETVAL="2"
}

# See how we were called.
RETVAL="0"
case "$1" in
start)
  start
  ;;
stop)
  stop
  ;;
restart)
  # 先守卫后停止：守卫失败时不能把正在运行的插件端停掉（否则 start 再被拒 = 节点硬离线）
  checkScriptExecEnv
  stop
  start
  ;;
status)
  status
  ;;
*)
  usage
  ;;
esac

exit $RETVAL
