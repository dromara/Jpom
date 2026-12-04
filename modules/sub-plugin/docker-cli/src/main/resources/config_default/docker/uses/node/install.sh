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

if [ $NODE_VERSION ]; then
  echo "NODE_VERSION ${NODE_VERSION}"
else
  echo "not found NODE_VERSION"
  exit 1
fi
ARCH=`uname -m`
case "${ARCH}" in
	aarch64|arm64)
	 	BINARY_ARCH='arm64';
 	;;
   	amd64|x86_64)
	 	BINARY_ARCH='x64';
 	;;
    ppc64el)
    	BINARY_ARCH='ppc64le'
	;;
    s390x)
    	BINARY_ARCH='s390x'
    ;;
    armhf)
    	BINARY_ARCH='armv7l'
    ;;
    i386)
   	 	BINARY_ARCH='x86'
    ;;
   	*)
	 	echo "Unsupported arch: ${ARCH}";
	 	exit 1;
 	;;
esac;
cd /tmp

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
	if try_download "$url" node.tar.gz && tar -tzf node.tar.gz >/dev/null 2>&1; then
		download_ok=1
		break
	fi
done <<EOF
https://registry.npmmirror.com/-/binary/node/v${NODE_VERSION}/node-v${NODE_VERSION}-linux-${BINARY_ARCH}.tar.gz
https://nodejs.org/dist/v${NODE_VERSION}/node-v${NODE_VERSION}-linux-${BINARY_ARCH}.tar.gz
https://repo.huaweicloud.com/nodejs/v${NODE_VERSION}/node-v${NODE_VERSION}-linux-${BINARY_ARCH}.tar.gz
EOF
if [ "$download_ok" != 1 ]; then
	echo "node ${NODE_VERSION} (${BINARY_ARCH}) download failed from all mirrors"
	exit 1
fi
tar -zxf node.tar.gz --strip-components 1 -C /opt/node/ || {
	echo "extract node failure"
	exit 1
}
