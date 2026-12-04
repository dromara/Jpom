#
# Copyright (c) 2019 Of Him Code Technology Studio
# Jpom is licensed under Mulan PSL v2.
# You can use this software according to the terms and conditions of the Mulan PSL v2.
# You may obtain a copy of Mulan PSL v2 at:
# 			http://license.coscl.org.cn/MulanPSL2
# THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
# See the Mulan PSL v2 for more details.
#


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
      JAVA_PID=$(ps -C java -f --width 1000 | grep "$1" | grep -v grep | awk '{print $2}')
    else
      JAVA_PID=$(ps aux | grep "$1" | grep -v grep | awk '{print $2}')
    fi
  fi
  echo "$JAVA_PID"
}

# Go 插件端的可执行文件按约定安装在 <base>/bin/agent（Windows 为 bin/agent.exe），
# 进程命令行的首段就是该路径；只比首段，避免误判参数里恰好出现 bin/agent 的其它进程。
function isGoAgentCommand() {
  case "$1" in
  */bin/agent | */bin/agent.exe) return 0 ;;
  *) return 1 ;;
  esac
}

# 读取 Go 插件端进程号（可能有多个，取第一个）：有 /proc 的系统直接读 cmdline，其它系统退回 ps
function getGoAgentPid() {
  if [ -d /proc/self ]; then
    for proc_dir in /proc/[0-9]*; do
      [ -r "$proc_dir/cmdline" ] || continue
      cmd_line=$(tr '\0' ' ' <"$proc_dir/cmdline" 2>/dev/null) || continue
      if isGoAgentCommand "${cmd_line%% *}"; then
        echo "${proc_dir#/proc/}"
        return 0
      fi
    done
    return 1
  fi
  ps axww -o pid=,command= 2>/dev/null | while read -r proc_pid command_line _; do
    if isGoAgentCommand "$command_line"; then
      echo "$proc_pid"
      break
    fi
  done
}
if [ ! -f "/usr/bin/lsb_release" ]; then
  echo "os name:$(cat /etc/redhat-release)"
else
  echo "os name:$(/usr/bin/lsb_release -a | grep Description | awk -F : '{print $2}' | sed 's/^[ \t]*//g')"
fi

echo "os version:$(uname -r)"
echo "hostname:$(hostname)"
# 启动时间
echo "uptime:$(uptime -s)"
# 系统负载
uptime | sed 's/,/ /g' | awk '{for(i=NF-2;i<=NF;i++) print "load average:"$i }'
# cpu 型号
LANG=C lscpu | awk -F: '/Model name/ {print$2}' | awk '$1=$1' | awk '{print "model name:"$0}'
# cpu 数量
awk '/processor/{core++} END{print "cpu core:"core}' /proc/cpuinfo
# 内存信息
free -k | grep -iv swap | awk -F ':' '{print $NF}' | awk -F ' ' '{for(i=1;i<=NF;i++) a[i,NR]=$i}END{for(i=1;i<=NF;i++) { printf "memory "; for(j=1;j<=NR;j++) printf a[i,j] ":";print ""}}'
# cpu 利用率
export TERM=xterm
top -b -n 1 -d.2 | grep -i 'cpu' | awk '{for(i=NR;i<=1;i++)print "cpu usage:"$2 }'
# disk
# macOS 的 APFS 同一容器会挂多个卷（/、/System/Volumes/Data、Preboot、VM…），
# df 每个卷都报「容器总容量」，逐个累加会把同一块盘算成好几倍（实测 494GB 算成 2.70TB）
# -P（POSIX 输出）：macOS 原生 df -k 会插入 iused/ifree 列，$6 不是挂载点，过滤会失效
df -kP | awk 'NR>1' | awk '/^\/dev/ && $6 !~ /^\/System\/Volumes/ {print "disk info:"$1":"$2":"$3}'
# jpom 相关：同一台机器可能同时装了 Java 与 Go 两种插件端，进程号只报一个（Java 优先），
# 引擎则如实上报全部检测到的实现，界面按引擎逐项展示
java_agent_pid=$(getPid "${JPOM_AGENT_PID_TAG}" | head -n 1)
go_agent_pid=$(getGoAgentPid | head -n 1)
agent_engine=""
if [ -n "$java_agent_pid" ]; then
  agent_engine="java"
fi
if [ -n "$go_agent_pid" ]; then
  agent_engine="${agent_engine:+${agent_engine},}go"
fi
if [ -n "$java_agent_pid" ]; then
  jpom_agent_pid="$java_agent_pid"
else
  jpom_agent_pid="$go_agent_pid"
fi
echo "jpom agent pid:$jpom_agent_pid"
echo "jpom agent engine:$agent_engine"
echo "java version:$(command -v java)"

docker_path=$(command -v docker)
if [[ $docker_path != "" ]]; then
  echo "docker path:$docker_path"
  echo "docker version:$(docker -v)"
fi
