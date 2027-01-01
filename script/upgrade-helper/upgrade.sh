#!/usr/bin/env bash
#
# Copyright (c) 2019 Of Him Code Technology Studio
# Jpom is licensed under Mulan PSL v2.
# You can use this software according to the terms and conditions of the Mulan PSL v2.
# You may obtain a copy of Mulan PSL v2 at:
# 			http://license.coscl.org.cn/MulanPSL2
# THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND,
# EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT,
# MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
# See the Mulan PSL v2 for more details.
#
#
# description: Jpom 手动升级辅助脚本
#
# 背景：2.12.1.1 起运行环境要求 JDK 25，启动脚本（bin/Server.sh、bin/Agent.sh）也随版本变化
# （JDK 25 校验、移除 JDK 9+ 已删除的 JVM 参数、--add-opens 固定），因此该版本不能在线升级
# （在线升级只换 jar，不换启动脚本、不升级 JDK）。手工升级要做的步骤多、容易漏，本脚本把这些
# 步骤流程化：检查 JDK 25 与旧配置键 -> 备份 data/conf/bin -> 停服务 -> 用本包 bin/ 与 lib/ 覆盖
# -> 修正 conf/application.yml 里 Boot 4 不再识别的旧键 -> 启动 -> 健康检查。
#
# 用法：
#   bash bin/upgrade.sh --install-dir <旧安装目录>              # 只检查，不修改任何文件
#   bash bin/upgrade.sh --install-dir <旧安装目录> --apply      # 执行升级
#
# 选项：
#   --install-dir DIR    旧安装目录（含 bin/ conf/ lib/ data/），必填
#   --apply              执行升级（默认只检查）
#   --java PATH          JDK 25 的 java 可执行文件；缺省取 $JAVA、$JAVA_HOME/bin/java、PATH 中的 java
#   --service-unit NAME  systemd 单元名；缺省按安装目录自动匹配 ExecStart 指向该目录的单元
#   --no-start           只做备份、替换与配置迁移，不停止/不启动服务（自行重启）
#   --yes                非交互执行 --apply（跳过确认）
#   -h, --help           显示本说明
#
# 退出码：0 = 检查通过或升级成功；1 = 检查未通过或升级失败；2 = 参数/环境错误。
#
# 说明：
#   - 必须在**新版发布包**目录里执行本脚本（使用本包的 bin/ 与 lib/ 覆盖旧安装）；
#   - 旧安装目录的 conf/ 与 data/ 原样保留，只在备份后修改 conf/application.yml 的少量旧键；
#   - H2 旧库格式（2.1.x -> 2.5.252）由服务端首次启动自动迁移并自动备份，本脚本不代替它；
#   - Windows 请按版本差异页手工步骤操作（本脚本为 bash 实现）。
#

if [ -z "${BASH_VERSION:-}" ]; then
  exec bash "$0" "$@"
fi

SCRIPT_NAME=$(basename "$0")
pkgDir=$(cd "$(dirname "$0")/.." && pwd)

fails=0
action="check"
installDir=""
apply=0
yes=0
noStart=0
javaOpt=""
serviceUnitOpt=""
javaBin=""
javaVer=""
javaMajor=0
oldJar=""
oldVer=""
newJar=""
newVer=""
kind=""
startScript=""
defaultPort=""
healthPath=""
serviceUnit=""
cfg_profiles=0
cfg_throw_exc=0
cfg_old_header=0
cfg_new_header=0
cfg_legacy_encoding=0

say()  { printf '%s\n' "$*"; }
ok()   { printf '  [OK]   %s\n' "$*"; }
warn() { printf '  [WARN] %s\n' "$*"; }
fail() { printf '  [FAIL] %s\n' "$*"; fails=$((fails + 1)); }
info() { printf '  [INFO] %s\n' "$*"; }

command_exists() { command -v "$1" >/dev/null 2>&1; }

usage() {
  sed -n '14,42p' "$0" | sed 's/^# \{0,1\}//'
}

while [ $# -gt 0 ]; do
  case "$1" in
    --install-dir)
      installDir="${2:-}"
      shift 2
      ;;
    --java)
      javaOpt="${2:-}"
      shift 2
      ;;
    --service-unit)
      serviceUnitOpt="${2:-}"
      shift 2
      ;;
    --apply)
      apply=1
      shift
      ;;
    --yes)
      yes=1
      shift
      ;;
    --no-start)
      noStart=1
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      say "未知参数：$1"
      usage
      exit 2
      ;;
  esac
done

if [ -z "$installDir" ]; then
  say "缺少 --install-dir"
  usage
  exit 2
fi

if [ ! -d "$installDir" ]; then
  say "错误：安装目录不存在：$installDir"
  exit 2
fi
installDir=$(cd "$installDir" && pwd -P)

# ---------------------------------------------------------------- 识别本包类型
detect_kind() {
  if ls "$pkgDir"/lib/server-*.jar >/dev/null 2>&1; then
    kind=server
    startScript=Server.sh
    defaultPort=2122
    healthPath=/check-system
  elif ls "$pkgDir"/lib/agent-*.jar >/dev/null 2>&1; then
    kind=agent
    startScript=Agent.sh
    defaultPort=2123
    healthPath=/
  else
    say "错误：$pkgDir/lib 下找不到 server-*.jar 或 agent-*.jar，请在发布包内运行本脚本"
    exit 2
  fi
  newJar=$(ls "$pkgDir"/lib/"$kind"-*.jar | head -n 1 | xargs -n 1 basename)
  newVer=$newJar
  newVer=${newVer#"$kind"-}
  newVer=${newVer%.jar}
}

# ---------------------------------------------------------------- 旧安装版本
resolve_old() {
  oldJar=""
  if [ -f "$installDir/lib/run.bin" ]; then
    oldJar=$(tr -d '\r\n' < "$installDir/lib/run.bin")
  fi
  if [ -z "$oldJar" ] || [ ! -f "$installDir/lib/$oldJar" ]; then
    local newest
    newest=$(ls -t "$installDir"/lib/"$kind"-*.jar 2>/dev/null | head -n 1 || true)
    if [ -n "$newest" ]; then
      oldJar=$(basename "$newest")
    fi
  fi
  oldVer=""
  case "$oldJar" in
    "$kind"-*.jar)
      oldVer=$oldJar
      oldVer=${oldVer#"$kind"-}
      oldVer=${oldVer%.jar}
      ;;
  esac
}

version_ge() {
  # $1 >= $2 ?
  [ "$(printf '%s\n%s\n' "$2" "$1" | sort -V | tail -n 1)" = "$1" ]
}

# ---------------------------------------------------------------- JDK 25 校验
resolve_java() {
  javaBin=""
  if [ -n "$javaOpt" ]; then
    javaBin=$javaOpt
  elif [ -n "$JAVA" ]; then
    javaBin=$JAVA
  elif [ -n "$JAVA_HOME" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    javaBin=$JAVA_HOME/bin/java
  else
    javaBin=$(command -v java 2>/dev/null || true)
  fi
  if [ -z "$javaBin" ] || [ ! -x "$javaBin" ]; then
    fail "找不到可用的 java：请用 --java 指定 JDK 25 的 java 可执行文件，或设置 JAVA_HOME/PATH 指向 JDK 25"
    javaMajor=0
    return
  fi
  javaVer=$("$javaBin" -version 2>&1 | awk -F'"' '/version/ {print $2; exit}')
  if [ -z "$javaVer" ]; then
    javaVer=$("$javaBin" -version 2>&1 | awk '/version/ {print $3; exit}')
  fi
  javaMajor=$(printf '%s' "$javaVer" | awk -F. '{ if ($1 == "1") print $2; else print $1 }')
  case "$javaMajor" in
    ''|*[!0-9]*)
      fail "解析 java 版本失败（$javaBin）：$javaVer"
      javaMajor=0
      ;;
    *)
      if [ "$javaMajor" -lt 25 ]; then
        fail "当前 java（$javaBin）版本 $javaVer 低于 25：请先安装 JDK 25 并用 --java 指向它（或让 JAVA_HOME/PATH 指向 JDK 25）"
      else
        ok "JDK：$javaBin（$javaVer）"
      fi
      ;;
  esac
}

# ---------------------------------------------------------------- 配置键检查与迁移
load_conf_flags() {
  cfg_profiles=0
  cfg_throw_exc=0
  cfg_old_header=0
  cfg_new_header=0
  cfg_legacy_encoding=0
  local k v
  while read -r k v; do
    case "$k" in
      profiles) cfg_profiles=$v ;;
      throw_exc) cfg_throw_exc=$v ;;
      old_header) cfg_old_header=$v ;;
      new_header) cfg_new_header=$v ;;
      legacy_encoding) cfg_legacy_encoding=$v ;;
    esac
  done < <(awk '
  BEGIN { sec = "" }
  /^[^ #][^:]*:/ { sec = $0; sub(/:.*/, "", sec); next }
  {
    line = $0
    if (sec == "spring" && line ~ /^  profiles:[ ]*(#.*)?$/) profiles = 1
    if (sec == "spring" && line ~ /^[ ]+throw-exception-if-no-handler-found:[ ]*/) throw_exc = 1
    if (sec == "server" && line ~ /^  max-http-header-size:[ ]*/) old_header = 1
    if (sec == "server" && line ~ /^  max-http-request-header-size:[ ]*/) new_header = 1
    if (line ~ /^[ ]+forceRequest:[ ]*/ || line ~ /^[ ]+forceResponse:[ ]*/) legacy_encoding = 1
  }
  END {
    print "profiles", profiles + 0
    print "throw_exc", throw_exc + 0
    print "old_header", old_header + 0
    print "new_header", new_header + 0
    print "legacy_encoding", legacy_encoding + 0
  }
  ' "$installDir/conf/application.yml")
}

migrate_conf() {
  local doP=$1
  local doT=$2
  local doH=$3
  local f="$installDir/conf/application.yml"
  local tmp="$f.upgrade-tmp.$$"
  awk -v doP="$doP" -v doT="$doT" -v doH="$doH" '
  BEGIN { sec = ""; skip = 0; skipIndent = 0 }
  {
    raw = $0
    line = $0
    if (line ~ /^[^ #][^:]*:/) { sec = line; sub(/:.*/, "", sec) }
    if (skip) {
      match(line, /^[ ]*/)
      if (RLENGTH > skipIndent) next
      skip = 0
    }
    if (doP == 1 && sec == "spring" && line ~ /^  profiles:[ ]*(#.*)?$/) { skip = 1; skipIndent = 2; next }
    if (doT == 1 && sec == "spring" && line ~ /^[ ]+throw-exception-if-no-handler-found:[ ]*/) next
    if (doH == 1 && sec == "server" && line ~ /^  max-http-header-size:[ ]*/) {
      sub(/max-http-header-size/, "max-http-request-header-size", line)
      print line
      next
    }
    print raw
  }' "$f" > "$tmp" || return 1
  mv "$tmp" "$f"
}

# ---------------------------------------------------------------- systemd 托管识别
detect_service_unit() {
  serviceUnit=""
  if [ -n "$serviceUnitOpt" ]; then
    serviceUnit=$serviceUnitOpt
    return
  fi
  local f found=""
  for f in /etc/systemd/system/*.service /usr/lib/systemd/system/*.service /lib/systemd/system/*.service; do
    [ -f "$f" ] || continue
    if grep -E '^ExecStart=' "$f" 2>/dev/null | grep -qF "$installDir/"; then
      found="$found $(basename "$f" .service)"
    fi
  done
  found=$(printf '%s' "$found" | tr ' ' '\n' | sed '/^$/d' | sort -u | tr '\n' ' ')
  local count
  count=$(printf '%s' "$found" | wc -w | tr -d ' ')
  if [ "$count" = "1" ]; then
    serviceUnit=$(printf '%s' "$found" | tr -d ' ')
  elif [ "$count" -gt 1 ]; then
    warn "检测到多个 systemd 单元指向该安装目录：$found；请用 --service-unit 指定其一"
    serviceUnit=""
  fi
}

check_unit_java() {
  [ -n "$serviceUnit" ] || return 0
  local d unitFile="" jh v jm
  for d in /etc/systemd/system /usr/lib/systemd/system /lib/systemd/system; do
    if [ -f "$d/$serviceUnit.service" ]; then
      unitFile="$d/$serviceUnit.service"
      break
    fi
  done
  [ -n "$unitFile" ] || return 0
  jh=$(grep -E '^Environment="JAVA_HOME=' "$unitFile" 2>/dev/null | head -n 1 | sed -E 's/.*JAVA_HOME=([^"]*).*/\1/')
  if [ -z "$jh" ]; then
    return 0
  fi
  if [ ! -x "$jh/bin/java" ]; then
    fail "systemd 单元 $serviceUnit 的 JAVA_HOME=$jh 下找不到 java：请改为 JDK 25 路径后 systemctl daemon-reload"
    return 0
  fi
  v=$("$jh/bin/java" -version 2>&1 | awk -F'"' '/version/ {print $2; exit}')
  jm=$(printf '%s' "$v" | awk -F. '{ if ($1 == "1") print $2; else print $1 }')
  case "$jm" in
    ''|*[!0-9]*)
      warn "无法解析 systemd 单元 $serviceUnit 的 JAVA_HOME=$jh 版本：$v"
      ;;
    *)
      if [ "$jm" -lt 25 ]; then
        fail "systemd 单元 $serviceUnit 的 JAVA_HOME=$jh（$v）低于 25：请改为 JDK 25 路径并执行 systemctl daemon-reload（或重装单元）"
      else
        ok "systemd 单元 $serviceUnit 的 JAVA_HOME 为 JDK $jm（$jh）"
      fi
      ;;
  esac
}

server_running() {
  pgrep -f "$installDir/lib/" >/dev/null 2>&1
}

run_privileged() {
  if [ "$(id -u)" = "0" ]; then
    "$@"
    return $?
  fi
  if command_exists sudo && sudo -n true 2>/dev/null; then
    sudo -n "$@"
    return $?
  fi
  return 127
}

conf_port() {
  local p
  p=$(awk '
  BEGIN { sec = "" }
  /^[^ #][^:]*:/ { sec = $0; sub(/:.*/, "", sec); next }
  sec == "server" && /^[ ]+port:[ ]*[0-9]+/ { gsub(/[^0-9]/, "", $0); print $0; exit }
  ' "$installDir/conf/application.yml" 2>/dev/null)
  if [ -z "$p" ]; then
    p=$defaultPort
  fi
  printf '%s' "$p"
}

# ---------------------------------------------------------------- 检查
check_all() {
  say "== 升级前检查 =="
  say "安装目录：$installDir"
  say "新版本包：$pkgDir（$kind $newVer）"

  if [ ! -f "$installDir/conf/application.yml" ]; then
    fail "缺少 $installDir/conf/application.yml：请确认 --install-dir 指向旧安装目录"
  fi
  if [ ! -d "$installDir/lib" ]; then
    fail "缺少 $installDir/lib 目录"
  fi
  if [ ! -x "$installDir/bin/$startScript" ] && [ ! -f "$installDir/bin/$startScript" ]; then
    fail "缺少 $installDir/bin/$startScript：请确认安装类型（server/agent）与目录匹配"
  fi
  if [ ! -w "$installDir" ] || [ ! -w "$installDir/conf" ] || [ ! -w "$installDir/lib" ]; then
    fail "对安装目录没有写权限：请用安装用户或 root 执行"
  fi

  resolve_old
  if [ -z "$oldVer" ]; then
    fail "无法识别旧版本（$installDir/lib 下没有 $kind-*.jar，也没有可用的 run.bin）"
  elif [ "$oldVer" = "$newVer" ]; then
    ok "旧版本：$oldVer（已是目标版本，无需升级）"
  elif version_ge "$oldVer" "$newVer"; then
    fail "旧版本 $oldVer 不低于本包版本 $newVer：请确认使用的是更新的发布包"
  else
    ok "旧版本：$oldVer → 新版本：$newVer"
  fi

  resolve_java

  if [ -f "$installDir/conf/application.yml" ]; then
    load_conf_flags
    if [ "$cfg_profiles" = "1" ]; then
      info "conf/application.yml 含 spring.profiles：新版启动会报 InvalidConfigDataPropertyException，--apply 时自动删除该块"
    fi
    if [ "$cfg_throw_exc" = "1" ]; then
      info "conf/application.yml 含 spring.mvc.throw-exception-if-no-handler-found：Boot 4 已不识别，--apply 时删除该行"
    fi
    if [ "$cfg_old_header" = "1" ] && [ "$cfg_new_header" != "1" ]; then
      info "conf/application.yml 含 server.max-http-header-size：Boot 4 不再绑定旧名，--apply 时改名为 server.max-http-request-header-size"
    elif [ "$cfg_old_header" = "1" ] && [ "$cfg_new_header" = "1" ]; then
      warn "conf/application.yml 同时存在 server.max-http-header-size 与 server.max-http-request-header-size：旧键已不生效，请确认新键取值"
    fi
    if [ "$cfg_legacy_encoding" = "1" ]; then
      info "conf/application.yml 使用旧编码键 server.servlet.encoding.*：新版仍兼容读取，无需修改（新默认模板为 spring.servlet.encoding.*）"
    fi
    if grep -qE '^[ ]*mode:[ ]*H2' "$installDir/conf/application.yml" 2>/dev/null && [ -f "$installDir/data/db/Server.mv.db" ]; then
      info "检测到 H2 数据文件 data/db/Server.mv.db：新版首次启动会自动迁移旧文件格式（先备份到 data/db/backup-legacy-<时间>/），无需手工处理"
    fi
  fi

  detect_service_unit
  if [ -n "$serviceUnit" ]; then
    info "systemd 托管：单元 $serviceUnit（--apply 时用 systemctl stop/start）"
  else
    info "未检测到托管该安装目录的 systemd 单元：--apply 时用 bin/$startScript stop/start"
  fi
  check_unit_java

  if server_running; then
    info "检测到服务正在运行（$installDir/lib/）：--apply 会先停止服务"
  else
    info "服务当前未运行"
  fi
}

# ---------------------------------------------------------------- 执行升级
stop_service() {
  if [ -n "$serviceUnit" ] && command_exists systemctl && systemctl is-active --quiet "$serviceUnit" 2>/dev/null; then
    info "停止 systemd 单元 $serviceUnit"
    if ! run_privileged systemctl stop "$serviceUnit"; then
      fail "无法停止 systemd 单元 $serviceUnit：请以 root 执行，或先手工 systemctl stop $serviceUnit"
      return 1
    fi
  else
    info "执行 $installDir/bin/$startScript stop"
    bash "$installDir/bin/$startScript" stop || true
  fi
  local i=0
  while [ $i -lt 60 ]; do
    if ! server_running; then
      return 0
    fi
    sleep 1
    i=$((i + 1))
  done
  fail "服务进程仍在运行（$installDir/lib/）：已中止，未替换文件；请手工停止后重试"
  return 1
}

start_service() {
  if [ -n "$serviceUnit" ] && command_exists systemctl; then
    info "启动 systemd 单元 $serviceUnit"
    if ! run_privileged systemctl start "$serviceUnit"; then
      fail "无法启动 systemd 单元 $serviceUnit：请手工 systemctl start $serviceUnit"
      return 1
    fi
    return 0
  fi
  info "执行 $installDir/bin/$startScript start -s"
  if ! JAVA="$javaBin" bash "$installDir/bin/$startScript" start -s; then
    fail "启动命令执行失败：查看 $installDir/logs/ 下日志"
    return 1
  fi
  return 0
}

wait_healthy() {
  local port=$1
  local i=0
  local code
  while [ $i -lt 90 ]; do
    if command_exists curl; then
      code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 3 "http://127.0.0.1:$port$healthPath" 2>/dev/null || true)
    else
      if (exec 3<>"/dev/tcp/127.0.0.1/$port") 2>/dev/null; then
        code=200
      else
        code=000
      fi
    fi
    if [ -n "$code" ] && [ "$code" != "000" ]; then
      ok "健康检查通过：http://127.0.0.1:$port$healthPath 返回 $code"
      return 0
    fi
    sleep 1
    i=$((i + 1))
  done
  fail "启动后 90 秒内健康检查未通过（http://127.0.0.1:$port$healthPath）：请查看 $installDir/logs/ 下日志，必要时按备份回滚"
  return 1
}

apply_upgrade() {
  local ts bkDir
  ts=$(date +%Y%m%d%H%M%S)
  bkDir="$installDir/backup/manual-upgrade-$oldVer-to-$newVer-$ts"
  if ! mkdir -p "$bkDir"; then
    fail "无法创建备份目录 $bkDir"
    return 1
  fi
  if ! cp -a "$installDir/conf" "$bkDir/conf"; then
    fail "备份 conf 失败"
    return 1
  fi
  if ! cp -a "$installDir/bin" "$bkDir/bin"; then
    fail "备份 bin 失败"
    return 1
  fi
  if [ -d "$installDir/data" ]; then
    info "备份 data/ 到 $bkDir/data.tar.gz ..."
    if ! tar -czf "$bkDir/data.tar.gz" -C "$installDir" data; then
      fail "备份 data 失败：已中止（未修改任何文件）"
      return 1
    fi
  else
    warn "未发现 $installDir/data 目录，跳过 data 备份"
  fi
  cat > "$bkDir/info.txt" <<EOF
旧版本: $oldVer
新版本: $newVer
升级时间: $ts
JDK: $javaBin ($javaVer)
安装目录: $installDir
恢复方法: 停服务后，用本目录的 conf/、bin/ 覆盖回安装目录；如备份了 data.tar.gz 则解压回 data/；
         lib/ 中保留旧 jar 时把 lib/run.bin 写回旧 jar 文件名；再用旧版本 JDK 启动。
EOF
  ok "已完成备份：$bkDir"

  if [ "$noStart" != "1" ]; then
    if ! stop_service; then
      return 1
    fi
    ok "旧服务已停止"
  else
    warn "--no-start：跳过停止服务（替换文件前请自行停服务）"
  fi

  if [ "$pkgDir" != "$installDir" ]; then
    if ! cp -a "$pkgDir/bin/." "$installDir/bin/"; then
      fail "复制新 bin 脚本失败"
      return 1
    fi
  fi
  chmod +x "$installDir"/bin/*.sh 2>/dev/null || true
  if ! cp -f "$pkgDir/lib/$newJar" "$installDir/lib/$newJar"; then
    fail "复制新 jar 失败"
    return 1
  fi
  printf '%s' "$newJar" > "$installDir/lib/run.bin"
  ok "已替换 bin 脚本与 lib/$newJar（旧 jar 保留在 lib/，lib/run.bin 指向新 jar）"

  local doP=0 doT=0 doH=0
  if [ "$cfg_profiles" = "1" ]; then doP=1; fi
  if [ "$cfg_throw_exc" = "1" ]; then doT=1; fi
  if [ "$cfg_old_header" = "1" ] && [ "$cfg_new_header" != "1" ]; then doH=1; fi
  if [ "$doP" = "1" ] || [ "$doT" = "1" ] || [ "$doH" = "1" ]; then
    if migrate_conf "$doP" "$doT" "$doH"; then
      ok "已迁移 conf/application.yml（profiles=$doP throw-exception=$doT max-http-header-size=$doH）"
    else
      fail "修改 conf/application.yml 失败（原配置已备份在 $bkDir/conf）"
      return 1
    fi
  else
    info "conf/application.yml 无需迁移"
  fi

  if [ "$noStart" = "1" ]; then
    say "已跳过启动（--no-start）。请确认 JDK 25 环境后手工启动：JAVA=$javaBin $installDir/bin/$startScript start -s"
    return 0
  fi

  if ! start_service; then
    return 1
  fi
  local port
  port=$(conf_port)
  if ! wait_healthy "$port"; then
    return 1
  fi

  say ""
  say "升级完成：$oldVer → $newVer"
  say "备份目录：$bkDir"
  say "回滚：停服务 → 用 $bkDir/conf 与 $bkDir/data.tar.gz（如有）还原 → 把 $installDir/lib/run.bin 写回旧 jar 名（旧 jar 仍在 lib/）→ 用旧 JDK 启动。"
  return 0
}

# ---------------------------------------------------------------- 主流程
detect_kind
resolve_old
say "Jpom 手动升级辅助：$kind $oldVer → $newVer（$pkgDir）"
check_all

if [ "$fails" -gt 0 ]; then
  say ""
  say "检查未通过：$fails 项 FAIL，未做任何修改。按上面的提示处理后再执行。"
  exit 1
fi

if [ "$apply" != "1" ]; then
  say ""
  say "检查通过。执行升级：bash \"$0\" --install-dir \"$installDir\" --apply"
  exit 0
fi

# 已是目标版本：直接返回
resolve_old
if [ "$oldVer" = "$newVer" ]; then
  say "已是目标版本 $newVer，无需升级"
  exit 0
fi

if [ "$yes" != "1" ]; then
  if [ -t 0 ]; then
    printf '确认升级 %s（备份→停服务→替换→迁移配置→启动）？[y/N] ' "$installDir"
    read -r ans
    case "$ans" in
      y|Y|yes|YES) ;;
      *)
        say "已取消"
        exit 1
        ;;
    esac
  else
    say "非交互执行 --apply 需要加 --yes"
    exit 1
  fi
fi

if apply_upgrade; then
  exit 0
fi
exit 1
