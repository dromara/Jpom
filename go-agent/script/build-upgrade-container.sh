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

# ============================================================================
# DEPRECATED-REMOVAL-3.0：Go 插件端在线升级不再需要 jar 运输容器。
#   2.x：本脚本继续产出，仅用于把「还只认 jar/zip 的旧 Go 节点」升到支持 tar.gz 的版本，
#        以及让旧版服务端（只认 jar 形态）仍能下发 Go 升级包 —— 属过渡期双发。
#   3.0：停发容器，删除本脚本、CI 中的容器步骤、服务端容器分支与清单 goUpgradeUrls。
#   用户改用：① 在线升级直接选「Go 插件端包（按平台）」
#              agent-go-<version>-release-<os>-<arch>.tar.gz（安装包兼升级包，元信息在二进制尾部）；
#           ② 跨引擎（Java <-> Go）用发布页提供的 switch-agent.sh 一条命令迁移；
#           ③ 低版本服务端/离线场景见用户文档「在线升级」页的离线步骤。
#   用户可见说明见用户文档 040.在线升级 与 CHANGELOG 的「⚠️ 升级说明」。
# ============================================================================
#
# 构建 Go 插件端在线升级容器包（jar 仅作为运输容器，让旧版 Server 的
# checkJpomJar 校验通过；Go 插件端识别 go-agent/agent.json 后自升级）。
# 注意：新格式（安装包 tar.gz）不经过本脚本，元信息写在二进制 trailer 里，不用 agent.json。
#
# 用法（单平台，兼容旧调用）：
#   VERSION=2.11.13.2 PLATFORM=linux/amd64 BINARY=build/agent-linux-amd64 bash script/build-upgrade-container.sh
# 用法（多平台，默认 5 平台，二进制取 build/agent-<os>-<arch>[.exe]）：
#   VERSION=2.11.13.2 bash script/build-upgrade-container.sh
#
# 产物：dist/agent-go-<version>-upgrade-<os>-<arch>.jar + .sha1（旧格式，DEPRECATED-REMOVAL-3.0）
#       不再生成 linux/amd64 兼容别名 agent-go-<version>-upgrade.jar（平台容器已覆盖全部平台）
# 目标平台可执行文件必须能通过 Agent 端 machine 校验（ELF/PE/Mach-O）。
set -euo pipefail
cd "$(dirname "$0")/.."

VERSION="${VERSION:-}"
if [[ -z "$VERSION" && $# -gt 0 ]]; then
  VERSION="$1"
fi
if [[ -z "$VERSION" ]]; then
  echo "错误：必须显式设置 VERSION（不再回退 script/tag.release.txt），例如 VERSION=2.11.13.2 bash script/build-upgrade-container.sh" >&2
  exit 1
fi
MIN_VERSION="${MIN_VERSION:-1.0.0}"
TIME_STAMP="${TIME_STAMP:-$(date -u +%Y-%m-%dT%H:%M:%SZ)}"
OUT_DIR="${OUT_DIR:-dist}"
PLATFORMS="${PLATFORMS:-linux/amd64 linux/arm64 darwin/amd64 darwin/arm64 windows/amd64}"
mkdir -p "$OUT_DIR"

# JDK8 的 javac 不支持 --release 8，自动探测并回退到 -source/-target。
JAVAC="${JAVAC:-}"
JAR="${JAR:-}"
if [[ -z "$JAVAC" ]]; then
  if [[ -n "${JAVA_HOME:-}" && -x "$JAVA_HOME/bin/javac" ]]; then
    JAVAC="$JAVA_HOME/bin/javac"
  else
    JAVAC="javac"
  fi
fi
if [[ -z "$JAR" ]]; then
  if [[ -n "${JAVA_HOME:-}" && -x "$JAVA_HOME/bin/jar" ]]; then
    JAR="$JAVA_HOME/bin/jar"
  else
    JAR="jar"
  fi
fi
command -v "$JAVAC" >/dev/null 2>&1 || { echo "错误：找不到 javac（请设置 JAVA_HOME 或 JAVAC）" >&2; exit 1; }
command -v "$JAR" >/dev/null 2>&1 || { echo "错误：找不到 jar（请设置 JAVA_HOME 或 JAR）" >&2; exit 1; }
JAVAC_PLATFORM_ARGS=()
if "$JAVAC" --help 2>&1 | grep -q -- "--release"; then
  JAVAC_PLATFORM_ARGS=(--release 8)
else
  JAVAC_PLATFORM_ARGS=(-source 1.8 -target 1.8)
fi

containers=()

# build_container PLATFORM BINARY OUT
build_container() {
  local platform="$1"
  local binary="$2"
  local out="$3"
  local os="${platform%/*}"
  local arch="${platform#*/}"
  if [[ -z "$os" || -z "$arch" || "$os" == "$platform" ]]; then
    echo "错误：平台格式应为 <os>/<arch>，实际: $platform" >&2
    return 2
  fi
  if [[ ! -f "$binary" ]]; then
    echo "找不到二进制: $binary（先执行 package.sh 或交叉编译 build/agent-$os-$arch）" >&2
    return 2
  fi
  local bin_name="go-agent-$os-$arch"
  if [[ "$os" == "windows" ]]; then
    bin_name="$bin_name.exe"
  fi
  local work
  work=$(mktemp -d)
  trap "rm -rf $work" RETURN
  mkdir -p "$work/root/go-agent/bin" "$work/root/BOOT-INF/classes/org/dromara/jpom" "$work/classes/org/dromara/jpom"

  # 1) 空壳 Main-Class（旧 Server checkJpomJar 需要能 loadClass）
  cat > "$work/classes/org/dromara/jpom/JpomAgentApplication.java" <<JAVA
package org.dromara.jpom;

/** 占位类：仅供旧版 Server 的 checkJpomJar 校验 Main-Class 可加载。 */
public class JpomAgentApplication {
}
JAVA
  "$JAVAC" "${JAVAC_PLATFORM_ARGS[@]}" -d "$work/classes" "$work/classes/org/dromara/jpom/JpomAgentApplication.java"
  cp "$work/classes/org/dromara/jpom/JpomAgentApplication.class" "$work/root/BOOT-INF/classes/org/dromara/jpom/"
  # 旧 Server 用 JarClassLoader 从 jar 根加载 Main-Class，占位类还需放在根路径。
  mkdir -p "$work/root/org/dromara/jpom"
  cp "$work/classes/org/dromara/jpom/JpomAgentApplication.class" "$work/root/org/dromara/jpom/"

  # 2) 升级元信息 + 目标平台可执行文件
  local sha256
  sha256=$(sha256sum "$binary" | cut -d" " -f1)
  cp "$binary" "$work/root/go-agent/bin/$bin_name"
  chmod +x "$work/root/go-agent/bin/$bin_name"

  # 3) 启动脚本随升级包一起下发：只换二进制的在线升级会让「脚本执行环境守卫 / cgroup 自检」永远停在旧版本，
  #    用户升级完仍然用旧方式启动。脚本内容取自与发布包同一份真源，摘要写进 agent.json 供插件端校验。
  local files_json="{}"
  if [[ "$os" == "windows" ]]; then
    # 缺脚本必须让构建失败：静默跳过的结果是「升级包只有二进制」，
    # 在线升级后脚本里的守卫仍停在旧版本，发布产物校验也会拦下来。
    if [[ ! -f script/AgentGo.bat ]]; then
      echo "错误：缺少启动脚本 script/AgentGo.bat，无法为 windows 构建携带脚本的升级容器" >&2
      return 1
    fi
    cp script/AgentGo.bat "$work/root/go-agent/bin/AgentGo.bat"
    files_json="{\"bin/AgentGo.bat\":\"$(sha256sum script/AgentGo.bat | cut -d" " -f1)\"}"
  else
    if [[ ! -f script/AgentGo.sh ]]; then
      echo "错误：缺少启动脚本 script/AgentGo.sh，无法为 $platform 构建携带脚本的升级容器" >&2
      return 1
    fi
    if [[ ! -f ../script/agent-service/install-service.sh ]]; then
      echo "错误：缺少 systemd 单元安装器 ../script/agent-service/install-service.sh，无法为 $platform 构建携带脚本的升级容器" >&2
      return 1
    fi
    cp script/AgentGo.sh "$work/root/go-agent/bin/AgentGo.sh"
    chmod +x "$work/root/go-agent/bin/AgentGo.sh"
    files_json="{\"bin/AgentGo.sh\":\"$(sha256sum script/AgentGo.sh | cut -d" " -f1)\""
    cp ../script/agent-service/install-service.sh "$work/root/go-agent/bin/install-service.sh"
    chmod +x "$work/root/go-agent/bin/install-service.sh"
    files_json="$files_json,\"bin/install-service.sh\":\"$(sha256sum ../script/agent-service/install-service.sh | cut -d" " -f1)\""
    files_json="$files_json}"
  fi
  cat > "$work/root/go-agent/agent.json" <<EOF
{"version":"$VERSION","timeStamp":"$TIME_STAMP","minVersion":"$MIN_VERSION","platform":"$platform","sha256":"$sha256","files":$files_json}
EOF

  # 3) MANIFEST（旧 Server checkJpomJar 必需字段）
  cat > "$work/MANIFEST.MF" <<EOF
Manifest-Version: 1.0
Implementation-Version: $VERSION
Jpom-Timestamp: $TIME_STAMP
Main-Class: org.dromara.jpom.JpomAgentApplication
Jpom-Min-Version: $MIN_VERSION
EOF

  # 4) 打成 jar（MANIFEST 作为第一条 entry）
  local out_abs="$out"
  if [[ "$out_abs" != /* ]]; then
    out_abs="$PWD/$out_abs"
  fi
  mkdir -p "$(dirname "$out_abs")"
  (cd "$work/root" && "$JAR" cfm "$out_abs" "$work/MANIFEST.MF" .)
  rm -rf "$work"
  echo ">>> upgrade container: $out_abs"
}

build_platform() {
  local platform="$1"
  local os="${platform%/*}"
  local arch="${platform#*/}"
  local binary="${BINARY:-build/agent-$os-$arch}"
  if [[ "$os" == "windows" && "$binary" != *.exe ]]; then
    if [[ ! -f "$binary" && -f "$binary.exe" ]]; then
      binary="$binary.exe"
    fi
  fi
  local out="$OUT_DIR/agent-go-$VERSION-upgrade-$os-$arch.jar"
  if [[ -n "${OUT:-}" && "$SINGLE_PLATFORM" == "1" ]]; then
    out="$OUT"
  fi
  build_container "$platform" "$binary" "$out"
  containers+=("$out")
}

SINGLE_PLATFORM=0
if [[ -n "${BINARY:-}" || -n "${PLATFORM:-}" ]]; then
  SINGLE_PLATFORM=1
fi

if [[ "$SINGLE_PLATFORM" == "1" ]]; then
  build_platform "${PLATFORM:-linux/amd64}"
else
  for platform in ${PLATFORMS//,/ }; do
    build_platform "$platform"
  done
fi

for jar_file in "${containers[@]}"; do
  sha1sum "$jar_file" | cut -d" " -f1 > "$jar_file.sha1"
done

echo "--- Go 升级容器产物 (VERSION=$VERSION) ---"
for jar_file in "${containers[@]}"; do
  echo "$(cat "$jar_file.sha1")  $(basename "$jar_file")"
done
