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


#-----------------------------------------------------------
# Jpom 发布产物完整性校验（release.sh、GitHub Actions release-package/build 工作流共用）
#
# 校验项：
#   1. server/agent 的 tar.gz 及 .sha1 存在且 sha1 一致、压缩包完整
#      （--legacy-zip：过渡期额外校验 zip 及 .sha1；过渡窗口结束后发布包只产 tar.gz，不再产出 zip）
#   2. 提取 lib/<kind>-<version>.jar（优先 target/<kind>-<version>-release/lib/，否则从 tar.gz/zip
#      内提取，兼容 tar/zip 里的 ./ 前缀），检查 class 魔数/常量池非空/无 Unresolved compilation
#   3. jar 内 BOOT-INF/classes 与 modules/<kind>/target/classes 逐字节一致（防止打入旧/坏 class）
#   4. server jar 包含前端产物 BOOT-INF/classes/dist/index.html
#   5. 解压运行目录存在且含 bin/
#   6. --verify-go：go-agent/dist 下的 Go 插件端产物（5 平台安装包 + 5 平台升级容器）：
#      命名、sha1、压缩包完整性、安装包目录结构（bin/agent(.exe)+conf）、升级容器 MANIFEST/
#      agent.json（platform 必须与文件名平台一致）/容器内对应平台可执行文件 sha256/
#      容器内启动脚本（linux、darwin 必须含 go-agent/bin/AgentGo.sh 与 go-agent/bin/install-service.sh，
#      windows 必须含 go-agent/bin/AgentGo.bat）且逐个 sha256 与 agent.json.files 一致
#      Go 安装包 5 平台统一为 .tar.gz（Windows 也是 tar.gz，内含 bin/agent.exe）
#   7. --verify-go：每个 agent-go-*release-<os>-<arch>.tar.gz 内的 bin/agent(.exe) 必须带 Trailer v1
#      （布局 [body][json][8B 大端 json 长度][32B sha256(body)][16B magic JPOMAGENTMETA001]）：
#        version  == --version 传入的发布版本
#        platform == 安装包文件名里的 <os>/<arch>
#        body sha256 自洽（sha256(body) 与 trailer 声明的摘要逐字节一致）
#      任一项不满足即 FAIL：安装包兼作在线升级包，元信息只认二进制尾部，不认旁挂 agent.json。
#
# trailer 断言负样本（改一个字节后必须 FAIL，可复现）：
#   前提：go-agent/dist 已有该版本的 5 平台安装包 + 5 平台升级容器（脚本按 5 平台整体校验）；
#         dist 不全时先现造：cd go-agent && VERSION=<版本> bash script/package.sh
#         （升级容器目录为过渡期双发，见 go-agent/script/build-upgrade-container.sh）。
#   # 1) 复制一份产物到临时 parent（--parent-dir 只认 <parent>/go-agent/dist）
#   neg=$(mktemp -d); mkdir -p "$neg/go-agent"; cp -a go-agent/dist "$neg/go-agent/dist"
#   # 2) 把 linux/amd64 安装包里 bin/agent 的一个字节改掉（body sha256 随即不自洽），重打包并刷新 sha1
#   python3 - "$neg/go-agent/dist" "2.11.16.3" <<'PY'
#   import io, os, sys, tarfile
#   dist, version = sys.argv[1], sys.argv[2]
#   name = "agent-go-%s-release-linux-amd64.tar.gz" % version
#   path = os.path.join(dist, name)
#   src = tarfile.open(path, "r:gz")
#   members = [(info, src.extractfile(info).read() if info.isfile() else None) for info in src.getmembers()]
#   src.close()
#   out = tarfile.open(path + ".tmp", "w:gz", format=tarfile.GNU_FORMAT)
#   for info, data in members:
#       if data is not None and info.name.endswith("/bin/agent"):
#           data = bytes([data[0] ^ 0xFF]) + data[1:]  # 改一个字节
#           info.size = len(data)
#       out.addfile(info, io.BytesIO(data) if data is not None else None)
#   out.close()
#   os.replace(path + ".tmp", path)
#   PY
#   sha1sum "$neg/go-agent/dist/agent-go-2.11.16.3-release-linux-amd64.tar.gz" | cut -d" " -f1 \
#     > "$neg/go-agent/dist/agent-go-2.11.16.3-release-linux-amd64.tar.gz.sha1"
#   # 3) 期望 FAIL（exit 1）：body sha256 与 trailer 声明不一致
#   bash script/verify-release-artifacts.sh --parent-dir "$neg" --version 2.11.16.3 --verify-go --go-only; echo "exit=$?"
#   # 输出示例：[verify-artifacts][ERROR] agent-go-2.11.16.3-release-linux-amd64.tar.gz 的 trailer 校验失败（...）
#   # 同理可把 JSON 里的 version 改一个字符（body 不动），断言 trailer.version 与发布版本不一致同样 FAIL。
#
# 用法：
#   bash script/verify-release-artifacts.sh --parent-dir jpom-parent --version 2.11.14 [--log-dir DIR]
#   bash script/verify-release-artifacts.sh --parent-dir DIR --version V --legacy-zip   # 过渡期同时校验 zip
#   bash script/verify-release-artifacts.sh --parent-dir DIR --version V --downloaded   # 校验从 R2 下载的产物（无 target/classes）
#   bash script/verify-release-artifacts.sh --parent-dir DIR --version V --verify-go --go-only   # 只校验 Go 插件端产物

#-----------------------------------------------------------

set -euo pipefail

parent_dir="jpom-parent"
version=""
log_dir=""
skip_target_compare=0
verify_go=0
go_only=0
legacy_zip=0

while [ $# -gt 0 ]; do
	case "$1" in
	--parent-dir)
		parent_dir="${2:?}"
		shift 2
		;;
	--version)
		version="${2:?}"
		shift 2
		;;
	--log-dir)
		log_dir="${2:?}"
		shift 2
		;;
	--downloaded)
		skip_target_compare=1
		shift
		;;
	--legacy-zip)
		# 过渡窗口内发布包同时产出 zip，需一并校验旧版客户端在线升级用的 zip
		legacy_zip=1
		shift
		;;
	--verify-go)
		verify_go=1
		shift
		;;
	--go-only)
		verify_go=1
		go_only=1
		shift
		;;
	-h | --help)
		sed -n '/^# 用法：/,/^#----/p' "$0" | sed 's/^# \{0,1\}//'
		exit 0
		;;
	*)
		echo "ERROR: 不支持的参数 $1" >&2
		exit 2
		;;
	esac
done

[ -n "$version" ] || {
	echo "ERROR: 必须指定 --version" >&2
	exit 2
}
[ -d "$parent_dir" ] || {
	echo "ERROR: parent-dir 不存在：$parent_dir" >&2
	exit 2
}
parent_dir=$(cd "$parent_dir" && pwd)
log_dir="${log_dir:-$(cd "${parent_dir}/.." && pwd)/.tmp/verify-release-artifacts}"
mkdir -p "$log_dir"

log() { echo "[verify-artifacts] $*"; }
die() {
	echo "[verify-artifacts][ERROR] $*" >&2
	exit 1
}

sha1_of() {
	if command -v sha1sum >/dev/null 2>&1; then
		sha1sum "$1" | awk '{print $1}'
	else
		shasum -a 1 "$1" | awk '{print $1}'
	fi
}

# 校验 Go 插件端产物（release-package.yml 构建，go-agent/dist）
verify_go_artifacts() {
	local go_dist="${parent_dir}/go-agent/dist"
	[ -d "$go_dist" ] || die "缺少 Go 产物目录：${go_dist}（先执行 go-agent/script/package.sh 与 build-upgrade-container.sh）"

	# 平台清单：安装包与升级容器同为 5 平台（安装包 5 平台统一 tar.gz，Windows 也是 tar.gz）
	local go_platforms=("linux/amd64" "linux/arm64" "darwin/amd64" "darwin/arm64" "windows/amd64")
	local go_packages=() go_containers=() go_platform go_os go_arch
	for go_platform in "${go_platforms[@]}"; do
		go_os="${go_platform%/*}"
		go_arch="${go_platform#*/}"
		go_packages+=("agent-go-${version}-release-${go_os}-${go_arch}.tar.gz")
		go_containers+=("agent-go-${version}-upgrade-${go_os}-${go_arch}.jar")
	done
	local go_names=("${go_packages[@]}" "${go_containers[@]}")

	# 1) 存在性 / sha1 / 压缩包完整性
	local name file sha file_sha expected
	for name in "${go_names[@]}"; do
		file="${go_dist}/${name}"
		sha="${file}.sha1"
		[ -s "$file" ] || die "缺少 Go 产物：${file}"
		[ -s "$sha" ] || die "缺少 Go 产物校验文件：${sha}"
		file_sha=$(sha1_of "$file")
		expected=$(tr -d ' \r\n' <"$sha")
		[ "$file_sha" = "$expected" ] || die "${file} 的 sha1 与 .sha1 不一致"
		case "$name" in
		*.zip) unzip -t "$file" >/dev/null || die "${file} zip 完整性校验失败" ;;
		*.tar.gz) tar -tzf "$file" >/dev/null || die "${file} tar.gz 完整性校验失败" ;;
		*.jar) unzip -t "$file" >/dev/null || die "${file} jar 完整性校验失败" ;;
		esac
		log "OK  ${name}  $(stat -c '%s' "$file" 2>/dev/null || stat -f '%z' "$file") bytes  sha1=${file_sha:0:12}…"
	done

	# 2) 安装包目录结构：非 Windows 为 bin/agent，Windows 为 bin/agent.exe；都需 conf/application.yml
	local listing
	for name in "${go_packages[@]}"; do
		file="${go_dist}/${name}"
		case "$name" in
		*.zip) listing=$(unzip -Z1 "$file") ;;
		*.tar.gz) listing=$(tar -tzf "$file") ;;
		esac
		case "$name" in
		*-windows-*) grep -qE '(^|/)bin/agent\.exe$' <<<"$listing" || die "${name} 缺少 bin/agent.exe" ;;
		*) grep -qE '(^|/)bin/agent$' <<<"$listing" || die "${name} 缺少 bin/agent" ;;
		esac
		grep -qE '(^|/)conf/application\.yml$' <<<"$listing" || die "${name} 缺少 conf/application.yml"
		log "OK  ${name} 目录结构含 bin/agent(.exe) 与 conf/application.yml"
	done

	# 3) 安装包兼升级包：bin/agent(.exe) 的 trailer 必须写明发布版本与本包平台，且 body sha256 自洽
	for go_platform in "${go_platforms[@]}"; do
		go_os="${go_platform%/*}"
		go_arch="${go_platform#*/}"
		verify_go_package_trailer "${go_dist}/agent-go-${version}-release-${go_os}-${go_arch}.tar.gz" "${go_platform}"
	done

	# 4) 升级容器：逐平台校验命名/元信息/容器内对应平台可执行文件
	mkdir -p "${log_dir}/go-upgrade"
	for go_platform in "${go_platforms[@]}"; do
		go_os="${go_platform%/*}"
		go_arch="${go_platform#*/}"
		verify_go_container "${go_dist}/agent-go-${version}-upgrade-${go_os}-${go_arch}.jar" "${go_platform}"
	done

}

# 校验单个 Go 安装包的 trailer：version == 发布版本、platform == 文件名平台、body sha256 自洽。
#
# 安装包同时是在线升级包，元信息写在二进制尾部（[body][json][8B json 长度][32B sha256(body)][16B magic]）。
# 这里按读取方（插件端 ReadTrailer）的口径逐项断言，避免「包能装但元信息是旧版本/别的平台」发布出去。
verify_go_package_trailer() {
	local package=$1 expected_platform=$2
	local go_os="${expected_platform%/*}" go_arch="${expected_platform#*/}"
	local trailer_dir="${log_dir}/go-trailer"
	mkdir -p "$trailer_dir"
	local member=""
	if [ "$go_os" = "windows" ]; then
		member=$(tar -tzf "$package" | grep -E '(^|/)bin/agent\.exe$' | head -n 1 || true)
	else
		member=$(tar -tzf "$package" | grep -E '(^|/)bin/agent$' | head -n 1 || true)
	fi
	[ -n "$member" ] || die "${package##*/} 中找不到 bin/agent(.exe)，无法校验 trailer"
	local binary="${trailer_dir}/agent-${go_os}-${go_arch}"
	tar -xzf "$package" -O "$member" >"$binary" || die "无法从 ${package##*/} 提取 ${member}"
	python3 - "$binary" "$version" "$expected_platform" <<'PY' || die "${package##*/} 的 trailer 校验失败（version/platform/body sha256 必须与发布版本一致）"
import hashlib
import json
import struct
import sys

binary, version, expected_platform = sys.argv[1:4]
MAGIC = b"JPOMAGENTMETA001"
LEN_SIZE = 8
SHA256_SIZE = 32
FIXED = LEN_SIZE + SHA256_SIZE + len(MAGIC)  # 56

with open(binary, "rb") as fh:
    data = fh.read()
size = len(data)
if size < FIXED:
    raise SystemExit("安装包内可执行文件太小，不可能带 trailer：%d 字节" % size)
if data[size - len(MAGIC):] != MAGIC:
    raise SystemExit("安装包内可执行文件尾部没有 trailer magic（发布包必须由 package.sh 追加元信息）")
json_len = struct.unpack(">Q", data[size - FIXED:size - FIXED + LEN_SIZE])[0]
digest = data[size - FIXED + LEN_SIZE:size - FIXED + LEN_SIZE + SHA256_SIZE]
if json_len < 2 or json_len > 64 * 1024 or json_len > size - FIXED:
    raise SystemExit("trailer 声明的 json 长度不合法：%d" % json_len)
json_start = size - FIXED - json_len
try:
    meta = json.loads(data[json_start:size - FIXED].decode("utf-8"))
except (UnicodeDecodeError, ValueError) as exc:
    raise SystemExit("trailer 的 json 无法解析：%s" % exc)
# body sha256 自洽：trailer 声明的是「json 之前所有字节」的摘要，改了二进制这一段就对不上
actual = hashlib.sha256(data[:json_start]).digest()
if actual != digest:
    raise SystemExit("trailer 的 body sha256 与二进制实际内容不一致（文件被改写或打包后又被改动）")
trailer_version = (meta.get("version") or "").strip()
if trailer_version != version:
    raise SystemExit("trailer.version 与发布版本不一致：%r != %r" % (trailer_version, version))
trailer_platform = (meta.get("platform") or "").strip().lower()
if trailer_platform != expected_platform:
    raise SystemExit("trailer.platform 与安装包文件名平台不一致：%r != %r" % (trailer_platform, expected_platform))
if not (meta.get("minVersion") or "").strip():
    raise SystemExit("trailer.minVersion 为空")
if not (meta.get("buildTime") or "").strip():
    raise SystemExit("trailer.buildTime 为空")
print("OK  trailer version=%s platform=%s body=%d" % (trailer_version, trailer_platform, json_start))
PY
	log "OK  ${package##*/} trailer（version=${version}，platform=${expected_platform}，body sha256 自洽）"
}

# 校验单个 Go 升级容器：命名/平台/可执行文件/MANIFEST/agent.json sha256
verify_go_container() {
	local jar=$1 expected_platform=$2
	local go_os="${expected_platform%/*}" go_arch="${expected_platform#*/}"
	local expected_bin="go-agent/bin/go-agent-${go_os}-${go_arch}"
	[ "$go_os" = "windows" ] && expected_bin="${expected_bin}.exe"
	local jar_dir="${log_dir}/go-upgrade"
	local entries="${jar_dir}/entries-${go_os}-${go_arch}.txt"
	local manifest="${jar_dir}/MANIFEST-${go_os}-${go_arch}.MF"
	local agent_json="${jar_dir}/agent-${go_os}-${go_arch}.json"
	local agent_bin="${jar_dir}/agent-${go_os}-${go_arch}.bin"
	[ -s "$jar" ] || die "缺少 Go 升级容器：${jar}"
	unzip -Z1 "$jar" >"$entries" || die "无法读取 Go 升级容器：${jar}"
	grep -qx 'META-INF/MANIFEST.MF' "$entries" || die "${jar##*/} 缺少 META-INF/MANIFEST.MF"
	grep -qx 'go-agent/agent.json' "$entries" || die "${jar##*/} 缺少 go-agent/agent.json"
	grep -qx 'BOOT-INF/classes/org/dromara/jpom/JpomAgentApplication.class' "$entries" ||
		die "${jar##*/} 缺少 BOOT-INF/classes 空壳 Main-Class class（旧 Server 的 checkJpomJar 需要）"
	grep -qx 'org/dromara/jpom/JpomAgentApplication.class' "$entries" ||
		die "${jar##*/} 缺少 jar 根空壳 Main-Class class（旧 Server 的 loadClass 需要）"
	grep -qx "$expected_bin" "$entries" || die "${jar##*/} 缺少 ${expected_bin}（平台/命名不一致）"
	unzip -p "$jar" META-INF/MANIFEST.MF | tr -d '\r' >"$manifest"
	grep -qx "Implementation-Version: ${version}" "$manifest" || die "${jar##*/} MANIFEST 的 Implementation-Version 与 ${version} 不一致"
	grep -q '^Jpom-Timestamp: ' "$manifest" || die "${jar##*/} MANIFEST 缺少 Jpom-Timestamp"
	grep -q '^Jpom-Min-Version: ' "$manifest" || die "${jar##*/} MANIFEST 缺少 Jpom-Min-Version"
	grep -q '^Main-Class: ' "$manifest" || die "${jar##*/} MANIFEST 缺少 Main-Class"
	# 启动脚本必须随升级容器下发：只换二进制的在线升级会让脚本里的脚本执行守卫/cgroup 自检停在旧版本。
	# 平台期望与 build-upgrade-container.sh 的打包规则一致（windows 只带 .bat，其余带 .sh + 安装器）。
	local expected_scripts=() entry script_file
	local script_args=()
	case "$go_os" in
	windows) expected_scripts=("go-agent/bin/AgentGo.bat") ;;
	*) expected_scripts=("go-agent/bin/AgentGo.sh" "go-agent/bin/install-service.sh") ;;
	esac
	for entry in "${expected_scripts[@]}"; do
		grep -qx "$entry" "$entries" || die "${jar##*/} 缺少 ${entry}（升级包必须携带启动脚本）"
		script_file="${jar_dir}/script-${go_os}-${go_arch}-$(basename "$entry")"
		unzip -p "$jar" "$entry" >"$script_file" || die "无法从 ${jar##*/} 提取 ${entry}"
		script_args+=("${entry#go-agent/}" "$script_file")
	done
	unzip -p "$jar" go-agent/agent.json >"$agent_json"
	unzip -p "$jar" "$expected_bin" >"$agent_bin"
	python3 - "$version" "$expected_platform" "$agent_json" "$agent_bin" "${script_args[@]}" <<'PY' || die "${jar##*/} 的 agent.json/可执行文件/启动脚本校验失败"
import hashlib
import json
import re
import sys

version, expected_platform, agent_json, agent_bin = sys.argv[1:5]
with open(agent_json, encoding="utf-8") as fh:
    data = json.load(fh)
if data.get("version") != version:
    raise SystemExit("agent.json.version != release version: %r" % data.get("version"))
if not data.get("minVersion"):
    raise SystemExit("agent.json.minVersion 为空")
if not data.get("timeStamp"):
    raise SystemExit("agent.json.timeStamp 为空")
platform = (data.get("platform") or "").strip().lower()
if platform != expected_platform:
    raise SystemExit("agent.json.platform 与容器文件名平台不一致: %r != %r" % (platform, expected_platform))
expected = (data.get("sha256") or "").lower()
if not re.fullmatch(r"[0-9a-f]{64}", expected):
    raise SystemExit("agent.json.sha256 不是合法 sha256: %r" % data.get("sha256"))
with open(agent_bin, "rb") as fh:
    actual = hashlib.sha256(fh.read()).hexdigest()
if actual != expected:
    raise SystemExit("agent.json.sha256 与容器内可执行文件不一致: %r != %r" % (actual, expected))

# 逐个校验容器携带的启动脚本：既要在 files 里声明摘要，也要与容器内实际内容一致
files = data.get("files")
if not isinstance(files, dict) or not files:
    raise SystemExit("agent.json.files 为空：升级容器必须声明随包下发的启动脚本摘要")
declared = {}
for key, value in files.items():
    declared[str(key).strip()] = str(value or "").strip().lower()
checked = []
pairs = list(zip(sys.argv[5::2], sys.argv[6::2]))
if not pairs:
    raise SystemExit("没有可校验的启动脚本")
for relative, path in pairs:
    checked.append(relative)
    if relative not in declared:
        raise SystemExit("agent.json.files 缺少启动脚本摘要: %r" % relative)
    script_expected = declared[relative]
    if not re.fullmatch(r"[0-9a-f]{64}", script_expected):
        raise SystemExit("agent.json.files[%r] 不是合法 sha256: %r" % (relative, script_expected))
    with open(path, "rb") as fh:
        script_actual = hashlib.sha256(fh.read()).hexdigest()
    if script_actual != script_expected:
        raise SystemExit(
            "agent.json.files[%r] 与容器内脚本不一致: %r != %r" % (relative, script_actual, script_expected)
        )
extra = sorted(set(declared) - set(checked))
if extra:
    raise SystemExit("agent.json.files 声明了本平台容器未携带的脚本: %r" % extra)
PY
	log "OK  Go 升级容器 ${jar##*/}（platform=${expected_platform}，MANIFEST/agent.json/可执行文件与启动脚本 sha256）"
}

main() {
	log "开始校验产物：version=${version} parent_dir=${parent_dir}"
	if [ "$go_only" = "0" ]; then
		verify_java_artifacts
	fi
	if [ "$verify_go" = "1" ]; then
		verify_go_artifacts
	fi
	log "校验完成"
}

# 原有 Java 产物校验（含 target/classes 逐字节比对，--downloaded 时跳过）
verify_java_artifacts() {

	local kinds=(server agent)
	local exts=(tar.gz)
	if [ "${legacy_zip}" = "1" ]; then
		exts=(tar.gz zip)
	fi
	local kind ext file sha file_sha expected

	for kind in "${kinds[@]}"; do
		for ext in "${exts[@]}"; do
			file="${parent_dir}/modules/${kind}/target/${kind}-${version}-release.${ext}"
			sha="${file}.sha1"
			[ -s "$file" ] || die "缺少产物：${file}"
			[ -s "$sha" ] || die "缺少校验文件：${sha}"
			file_sha=$(sha1_of "$file")
			expected=$(tr -d ' \r\n' <"$sha")
			[ "$file_sha" = "$expected" ] || die "${file} 的 sha1 与 .sha1 不一致"
			case "$ext" in
			zip) unzip -t "$file" >/dev/null || die "${file} zip 完整性校验失败" ;;
			tar.gz) tar -tzf "$file" >/dev/null || die "${file} tar.gz 完整性校验失败" ;;
			esac
			log "OK  ${kind}-${version}-release.${ext}  $(stat -c '%s' "$file") bytes  sha1=${file_sha:0:12}…"
		done
	done

	mkdir -p "${log_dir}/artifacts"
	for kind in "${kinds[@]}"; do
		local jar="${log_dir}/artifacts/${kind}.jar"
		local run_dir="${parent_dir}/modules/${kind}/target/${kind}-${version}-release"
		local tgz="${parent_dir}/modules/${kind}/target/${kind}-${version}-release.tar.gz"
		local zip_pkg="${parent_dir}/modules/${kind}/target/${kind}-${version}-release.zip"
		local member=""
		# 2.12.1.1 起不能在线升级：发布包必须带手动升级脚本 bin/upgrade.sh（检查 JDK 25、备份、替换脚本与 jar、启动）
		tar -tzf "$tgz" | grep -qE '(^|/)bin/upgrade\.sh$' || die "${tgz##*/} 中缺少 bin/upgrade.sh（手动升级辅助脚本）"
		# 优先使用 Assembly 解压出的运行目录（mvn package 后存在），避免重复解压大包；
		# 否则从 tar.gz 内提取（--downloaded 下载校验场景一致）；tar/zip 内条目可能带 ./ 前缀。
		if [ -s "${run_dir}/lib/${kind}-${version}.jar" ]; then
			cp "${run_dir}/lib/${kind}-${version}.jar" "$jar"
		elif [ -s "$tgz" ]; then
			member=$(tar -tzf "$tgz" | grep -E "(^|/)lib/${kind}-${version}\.jar$" | head -n 1 || true)
			[ -n "$member" ] || die "${tgz##*/} 中缺少 lib/${kind}-${version}.jar"
			tar -xzf "$tgz" -O "$member" >"$jar" || die "无法从 ${tgz##*/} 中提取 $member"
		elif [ "${legacy_zip}" = "1" ] && [ -s "$zip_pkg" ]; then
			member=$(unzip -Z1 "$zip_pkg" | grep -E "(^|/)lib/${kind}-${version}\.jar$" | head -n 1 || true)
			[ -n "$member" ] || die "${zip_pkg##*/} 中缺少 lib/${kind}-${version}.jar"
			unzip -p "$zip_pkg" "$member" >"$jar" || die "无法从 ${zip_pkg##*/} 中提取 $member"
		else
			die "缺少 ${kind} 的 tar.gz 发布包，无法提取 lib/${kind}-${version}.jar"
		fi
		[ -s "$jar" ] || die "提取出的 ${kind} jar 为空"
		if ! python3 - "$jar" "$kind" "${parent_dir}/modules/${kind}/target/classes" "$skip_target_compare" <<'PY'
import io
import struct
import sys
import zipfile


def class_min_size(data):
	if len(data) < 10 or data[:4] != b"\xca\xfe\xba\xbe":
		return -1
	pos = 8
	try:
		count = struct.unpack(">H", data[8:10])[0]
		pos = 10
		i = 1
		while i < count:
			tag = data[pos]
			pos += 1
			if tag == 1:
				length = struct.unpack(">H", data[pos : pos + 2])[0]
				pos += 2 + length
			elif tag in (3, 4, 9, 10, 11, 12, 17, 18):
				pos += 4
			elif tag in (5, 6):
				pos += 8
				i += 1
			elif tag in (7, 8, 16, 19, 20):
				pos += 2
			elif tag == 15:
				pos += 3
			else:
				return -1
			i += 1
		return pos
	except Exception:
		return -1


def scan_jar(zf, label):
	total = 0
	bad = []
	for info in zf.infolist():
		name = info.filename
		if name.endswith(".class"):
			total += 1
			data = zf.read(info)
			min_size = class_min_size(data)
			if min_size < 0 or len(data) < min_size:
				bad.append((label + "!" + name, len(data), min_size))
			elif b"Unresolved compilation problem" in data:
				bad.append((label + "!" + name, "unresolved-compilation", 0))
		elif name.startswith("BOOT-INF/lib/") and name.endswith(".jar"):
			try:
				nested = zipfile.ZipFile(io.BytesIO(zf.read(info)))
			except Exception as exc:  # noqa: BLE001
				bad.append((label + "!" + name, str(exc), 0))
				continue
			nested_total, nested_bad = scan_jar(nested, label + "!" + name)
			total += nested_total
			bad.extend(nested_bad)
	return total, bad


path, label, target_dir = sys.argv[1], sys.argv[2], sys.argv[3]
skip_target_compare = len(sys.argv) > 4 and sys.argv[4] == "1"
import os

with zipfile.ZipFile(path) as zf:
	total, bad = scan_jar(zf, label)
	# 关键：字节比对 BOOT-INF/classes 与 target/classes，防止 jar 打包了旧/坏 class
	# （--downloaded 模式下本地没有 target/classes，跳过逐字节比对，只做 class 魔数/截断校验）
	for info in zf.infolist():
		if skip_target_compare:
			break
		if not info.filename.startswith("BOOT-INF/classes/") or not info.filename.endswith(".class"):
			continue
		rel = info.filename[len("BOOT-INF/classes/") :]
		expected = os.path.join(target_dir, rel)
		if not os.path.exists(expected):
			bad.append((label + "!" + info.filename, "missing-in-target", 0))
			continue
		with open(expected, "rb") as fh:
			if fh.read() != zf.read(info):
				bad.append((label + "!" + info.filename, "differs-from-target", 0))
	print(f"{label}: {total} classes, bad={len(bad)}")
	if bad:
		for item in bad[:10]:
			print("BAD_CLASS", item)
		sys.exit(1)
PY
		then
			die "${kind} jar 完整性校验失败（存在空/截断/Unresolved compilation 的 class）"
		fi
		log "OK  ${kind} jar 完整性校验通过（class 非空/未截断）"
	done

	unzip -l "${log_dir}/artifacts/server.jar" | grep 'BOOT-INF/classes/dist/index.html' >/dev/null ||
		die "server jar 未包含前端产物 BOOT-INF/classes/dist/index.html"
	log "OK  server jar 含前端 dist"

	for kind in "${kinds[@]}"; do
		local dir="${parent_dir}/modules/${kind}/target/${kind}-${version}-release"
		[ -d "$dir" ] || die "缺少运行目录：${dir}"
		[ -d "${dir}/bin" ] || die "运行目录缺少 bin：${dir}"
	done
	log "运行目录检查通过"
}

main "$@"
