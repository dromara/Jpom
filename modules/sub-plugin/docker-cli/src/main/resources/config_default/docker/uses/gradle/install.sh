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

if [ $GRADLE_VERSION ]; then
	echo "GRADLE_VERSION ${GRADLE_VERSION}"
else
	echo "not found GRADLE_VERSION"
	exit 1
fi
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

# unzip 为必需依赖，非交互安装
if ! command -v unzip >/dev/null 2>&1; then
	apt-get update && apt-get install -y --no-install-recommends unzip
fi
download_ok=0
while IFS= read -r url; do
	[ -z "$url" ] && continue
	if try_download "$url" gradle-bin.zip && unzip -tq gradle-bin.zip >/dev/null 2>&1; then
		download_ok=1
		break
	fi
done <<EOF
https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip
https://downloads.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip
https://mirrors.cloud.tencent.com/gradle/gradle-${GRADLE_VERSION}-bin.zip
EOF
if [ "$download_ok" != 1 ]; then
	echo "gradle ${GRADLE_VERSION} download failed from all mirrors"
	exit 1
fi
unzip -q -d /opt/gradle/ -o gradle-bin.zip || {
	echo "extract gradle failure"
	exit 1
}
mv -f /opt/gradle/gradle-${GRADLE_VERSION}/* /opt/gradle || {
	echo "move gradle files failure"
	exit 1
}
rm -rf /opt/gradle/gradle-${GRADLE_VERSION}
