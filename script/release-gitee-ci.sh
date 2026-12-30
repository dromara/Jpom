#!/bin/bash
#
# Copyright (c) 2019 Of Him Code Technology Studio
# Jpom is licensed under Mulan PSL v2.
# You can use this software according to the terms and conditions of the Mulan PSL v2.
# You may obtain a copy of Mulan PSL v2 at:
# 			 http://license.coscl.org.cn/MulanPSL2
# THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
# See the Mulan PSL v2 for more details.
#

#-----------------------------------------------------------
# CI 专用：创建/更新 Gitee Release 并上传附件（tar.gz + sha1）
#
# 用法（在 jpom-parent 仓库根目录执行）：
#   GITEE_TOKEN=*** bash script/release-gitee-ci.sh --version 2.11.17 \
#     [--repo dromara/Jpom] [--public-base https://...] [--dry-run]
#
# 说明：
#   - 幂等：Release 已存在则复用；附件已存在同名则不重复上传；
#   - 附件从下载中心（--public-base）下载后上传到 Gitee Release（与 release-post.sh 一致）；
#   - 发行说明取 CHANGELOG.md 的 `## <version>-release` 段 + 下载表格；
#   - 只用于 release 渠道（beta 不打 tag、不建 Release）。
#-----------------------------------------------------------

set -euo pipefail

version=""
repo="${GITEE_REPO:-dromara/Jpom}"
public_base="${JPOM_DOWNLOAD_BASE:-https://pub-a46506c7e8ff43fabc4c1ce8e5faffcb.r2.dev}"
changelog="CHANGELOG.md"
dry_run=0

while [ $# -gt 0 ]; do
	case "$1" in
	--version)
		version="${2:?缺少 --version 的值}"
		shift 2
		;;
	--repo)
		repo="${2:?缺少 --repo 的值}"
		shift 2
		;;
	--public-base)
		public_base="${2:?缺少 --public-base 的值}"
		shift 2
		;;
	--changelog)
		changelog="${2:?缺少 --changelog 的值}"
		shift 2
		;;
	--dry-run)
		dry_run=1
		shift
		;;
	*)
		echo "未知参数：$1" >&2
		exit 2
		;;
	esac
done

[ -n "$version" ] || { echo "ERROR: --version 必填" >&2; exit 2; }
[ -n "${GITEE_TOKEN:-}" ] || { echo "ERROR: 缺少 GITEE_TOKEN" >&2; exit 2; }
public_base="${public_base%/}"
tag="v${version}"
[ -s "$changelog" ] || { echo "ERROR: 找不到 CHANGELOG：$changelog" >&2; exit 1; }

tmp_dir=$(mktemp -d)
trap 'rm -rf "${tmp_dir}"' EXIT
body_file="${tmp_dir}/release-body.md"

python3 - "$changelog" "$body_file" "$version" "$public_base" <<'PY'
import re
import sys
changelog, out, version, base = sys.argv[1:5]
text = open(changelog, encoding='utf-8').read()
m = re.search(r'^## %s-release \([0-9-]+\)\n(.*?)(?=^## |\Z)' % re.escape(version), text, re.M | re.S)
if not m:
    sys.exit('CHANGELOG 中找不到 %s-release 段落' % version)
body = m.group(0).strip().rstrip('\n').replace('\n------', '')
rows = [('server tar.gz', 'server-%s-release.tar.gz' % version), ('agent tar.gz', 'agent-%s-release.tar.gz' % version)]
table = '\n'.join('| %s | %s/release/%s/%s |' % (label, base, version, name) for label, name in rows)
body += """

---

### 📦 下载（下载中心 {base}）

| 包 | 链接 |
| --- | --- |
{table}

> tar.gz 为默认发布格式。
> 安装包与 sha1 校验文件见发行版附件；Docker 镜像：`jpomdocker/jpom:{v}`、`jpomdocker/jpom-agent:{v}`。
""".replace('{base}', base).replace('{table}', table).replace('{v}', version)
open(out, 'w', encoding='utf-8').write(body)
print('发行说明已生成：%s（%d 字）' % (out, len(body)))
PY

gitee_api() {
	local method="$1" path="$2"
	shift 2
	local sep='?'
	[[ "${path}" == *\?* ]] && sep='&'
	curl -sS -m 60 -X "${method}" "https://gitee.com/api/v5${path}${sep}access_token=${GITEE_TOKEN}" "$@"
}

gitee_release_id() {
	gitee_api GET "/repos/${repo}/releases/tags/${tag}" 2>/dev/null | python3 -c 'import json,sys
try:
    print(json.load(sys.stdin).get("id") or "")
except Exception:
    print("")'
}

gitee_asset_names() {
	gitee_api GET "/repos/${repo}/releases/$1" 2>/dev/null | python3 -c 'import json,sys
try:
    d = json.load(sys.stdin)
    print("\n".join(a.get("name", "") for a in (d.get("assets") or [])))
except Exception:
    pass'
}

rid="$(gitee_release_id)"
if [ -n "${rid}" ]; then
	echo "Gitee Release 已存在（id=${rid}，tag=${tag}）"
else
	if [ "${dry_run}" = "1" ]; then
		echo "(dry-run) 创建 Gitee Release ${tag}"
		rid="dry-run"
	else
		resp=$(gitee_api POST "/repos/${repo}/releases" \
			--data-urlencode "tag_name=${tag}" \
			--data-urlencode "name=${version}" \
			--data-urlencode "body@${body_file}" \
			--data-urlencode "prerelease=false" \
			--data-urlencode "target_commitish=master")
		rid=$(printf '%s' "${resp}" | python3 -c 'import json,sys
try:
    print(json.load(sys.stdin).get("id") or "")
except Exception:
    print("")')
		[ -n "${rid}" ] || { echo "ERROR: 创建 Gitee Release 失败：$(printf '%s' "${resp}" | head -c 300)" >&2; exit 1; }
		echo "Gitee Release 创建成功（id=${rid}）"
	fi
fi

assets=(server-${version}-release.tar.gz server-${version}-release.tar.gz.sha1 agent-${version}-release.tar.gz agent-${version}-release.tar.gz.sha1)
existing=""
[ "${rid}" != "dry-run" ] && existing="$(gitee_asset_names "${rid}")"

for name in "${assets[@]}"; do
	if printf '%s\n' "${existing}" | grep -qxF -- "${name}"; then
		echo "附件已存在：${name}"
		continue
	fi
	if [ "${dry_run}" = "1" ]; then
		echo "(dry-run) 上传附件：${name}"
		continue
	fi
	curl -fsSL --retry 3 --retry-delay 2 -o "${tmp_dir}/${name}" "${public_base}/release/${version}/${name}" || {
		echo "ERROR: 下载附件失败：${public_base}/release/${version}/${name}" >&2
		exit 1
	}
	gitee_api POST "/repos/${repo}/releases/${rid}/attach_files" -F "file=@${tmp_dir}/${name}" >/dev/null || {
		echo "ERROR: 上传 Gitee 附件失败：${name}" >&2
		exit 1
	}
	echo "已上传附件：${name}"
done
echo "Gitee Release 完成：${tag}"
