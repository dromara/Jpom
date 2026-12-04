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

if [ $GO_VERSION ]; then
	echo "GO_VERSION ${GO_VERSION}"
else
	echo "not found GO_VERSION"
	exit 1
fi

cd /tmp

ARCH_O=`uname -m`
case "${ARCH_O}" in
	aarch64|arm64)
		ARCH='arm64';
	;;
	amd64|x86_64)
	 	ARCH='amd64';
	;;
	*)
	 	echo "Unsupported arch: ${ARCH_O}";
	 	exit 1;
	;;
esac;

# 逐个候选地址尝试下载（多镜像源回退），成功返回 0 并打印实际使用的地址
try_download() {
	# $1 候选地址 $2 保存文件名
	echo "download: $1"
	if wget -q -T 120 --tries=1 "$1" -O "$2"; then
		echo "downloaded: $1"
		return 0
	fi
	echo "download failed, try next mirror"
	return 1
}

download_ok=0
while IFS= read -r url; do
	[ -z "$url" ] && continue
	if try_download "$url" go.tar.gz && tar -tzf go.tar.gz >/dev/null 2>&1; then
		download_ok=1
		break
	fi
done <<EOF
https://studygolang.com/dl/golang/go${GO_VERSION}.linux-${ARCH}.tar.gz
https://go.dev/dl/go${GO_VERSION}.linux-${ARCH}.tar.gz
https://mirrors.aliyun.com/golang/go${GO_VERSION}.linux-${ARCH}.tar.gz
EOF
if [ "$download_ok" != 1 ]; then
	echo "go ${GO_VERSION} (${ARCH}) download failed from all mirrors"
	exit 1
fi
tar -zxf go.tar.gz --strip-components 1 -C /opt/go/ || {
	echo "extract go failure"
	exit 1
}
