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

if [ $JAVA_VERSION ]; then
	echo "JAVA_VERSION ${JAVA_VERSION}"
else
	echo "not found JAVA_VERSION"
	exit 1
fi

# 受支持的版本必须与 uses/java/sources.json 的 supportedVersions 一致
# （下载清单与 Adoptium 只发布这些大版本，其它版本在清单里取不到地址，早失败早报错）
SUPPORTED_VERSIONS="8 11 17 18 21 25"
version_supported=0
for supported_version in ${SUPPORTED_VERSIONS}; do
	if [ "${supported_version}" = "${JAVA_VERSION}" ]; then
		version_supported=1
		break
	fi
done
if [ "${version_supported}" != 1 ]; then
	echo "unsupported java version: ${JAVA_VERSION}, supported: ${SUPPORTED_VERSIONS}"
	exit 1
fi

cd /tmp
download_url=""
ARCH_O=`uname -m`
# 下载清单：https://gitee.com/dromara/Jpom/raw/download_link/jdk（官方 CI 每日刷新）
# 镜像兜底：https://mirrors.tuna.tsinghua.edu.cn/Adoptium/
case "${ARCH_O}" in
	aarch64|arm64)
		ARCH='aarch64';
	;;
	armhf|armv7l)
		ARCH='arm';
	;;
	ppc64el|ppc64le)
		ARCH='ppc64le';
	;;
	s390x)
		ARCH='s390x';
	;;
	amd64|x86_64)
	 	ARCH='x64';
	;;
	*)
	 	echo "Unsupported arch: ${ARCH_O}";
	 	exit 1;
	;;
esac;

# 1. 多源读取下载清单
#    download_link 清单只从 Gitee 读取：该分支由官方 CI 每日刷新，是权威来源；
#    不再回退 GitHub raw —— 同名分支在 GitHub 侧长期滞后，会用旧版本把构建带进 404
#    Gitee raw 可能返回 HTML 跳转页，必须严格校验
manifest_ok=0
while IFS= read -r manifest; do
	[ -z "$manifest" ] && continue
	echo "fetch java download manifest: ${manifest}"
	one_url=`curl -fsSL --retry 2 --max-time 30 "${manifest}" 2>/dev/null | tr -d '\r\n'`
	if echo "${one_url}" | grep -Eq '^https?://[^ <"]+$'; then
		download_url="${one_url}"
		manifest_ok=1
		echo "java download url: ${download_url}"
		break
	fi
	echo "manifest unavailable or invalid, try next"
done <<EOF
https://gitee.com/dromara/Jpom/raw/download_link/jdk/${JAVA_VERSION}/${ARCH}
EOF

# 2. 逐个候选地址下载并校验压缩包完整性
#    清单里的版本可能已经从镜像站下架（表现为 404），所以要允许失败后换源：
#    清单地址 → Adoptium 官方 API 返回的地址
download_ok=0
try_download() {
	echo "download: $1"
	if wget -q -T 180 --tries=2 "$1" -O jdk.tar.gz && tar -tzf jdk.tar.gz >/dev/null 2>&1; then
		echo "downloaded: $1"
		return 0
	fi
	echo "download failed, try next source"
	return 1
}

if [ -n "${download_url}" ] && try_download "${download_url}"; then
	download_ok=1
fi

if [ "${download_ok}" != 1 ]; then
	api_url="https://api.adoptium.net/v3/assets/latest/${JAVA_VERSION}/hotspot?os=linux&architecture=${ARCH}&image_type=jdk&vendor=eclipse"
	echo "fallback to Adoptium API: ${api_url}"
	api_links=`curl -fsSL --retry 2 --max-time 30 "${api_url}" 2>/dev/null | grep -oE 'https://[^"]+\.tar\.gz' | sort -u`
	for api_link in ${api_links}; do
		if try_download "${api_link}"; then
			download_ok=1
			break
		fi
	done
fi

if [ "${download_ok}" != 1 ]; then
	echo "download java ${JAVA_VERSION} ${ARCH} failure, checked: manifest url + Adoptium API"
	exit 1
fi
tar -zxf jdk.tar.gz --strip-components 1 -C /opt/java/ || {
	echo "extract jdk failure"
	exit 1
}
