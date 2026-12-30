#!/usr/bin/env python3
#
# Copyright (c) 2019 Of Him Code Technology Studio
# Jpom is licensed under Mulan PSL v2.
# You can use this software according to the terms and conditions of the Mulan PSL v2.
# You may obtain a copy of Mulan PSL v2 at:
# 			http://license.coscl.org.cn/MulanPSL2
# THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
# See the Mulan PSL v2 for more details.
#

# 给 Go 插件端可执行文件追加发布元信息 trailer（Trailer v1）。
#
# 目的：安装包（tar.gz）同时作为在线升级包，元信息与二进制不可分离，
# 少了可被单独改写的旁挂清单文件；ELF/PE/Mach-O 加载器会忽略文件尾部数据，追加后仍可正常执行。
#
# 布局（读取方按此顺序校验，任一步失败即视为「无 trailer」）：
#   [body]         原始可执行文件字节
#   [json]         UTF-8：{"version","buildTime","minVersion","platform"}
#   [8 字节]       uint64 大端 = len(json)
#   [32 字节]      sha256(body)
#   [16 字节]      magic = JPOMAGENTMETA001（ASCII，正好 16 字节）
#
# 用法：
#   python3 script/append-trailer.py --binary dist/.../bin/agent --version 2.11.16.3 --platform linux/amd64
#   python3 script/append-trailer.py --binary bin/agent --check    # 只读校验，不写文件
#
# 环境变量：MIN_VERSION（默认 1.0.0）、BUILD_TIME（默认取当前 UTC 时间）。
# 幂等：文件尾部已有合法 trailer 时先剥掉再重新追加，重复执行不会叠加。
import argparse
import hashlib
import json
import os
import struct
import sys
import tempfile
import time

MAGIC = b"JPOMAGENTMETA001"
MAGIC_LEN = len(MAGIC)
SHA256_LEN = 32
LEN_SIZE = 8
TRAILER_SIZE = MAGIC_LEN + SHA256_LEN + LEN_SIZE


def fail(message):
    sys.stderr.write("错误：%s\n" % message)
    sys.exit(1)


def read_trailer(fh, size):
    """解析已有 trailer：有则返回 (body_len, meta, body_sha)，无则返回 (size, None)。"""
    if size < TRAILER_SIZE:
        return size, None
    fh.seek(size - MAGIC_LEN)
    if fh.read(MAGIC_LEN) != MAGIC:
        return size, None
    fh.seek(size - TRAILER_SIZE)
    raw_len = fh.read(LEN_SIZE)
    body_sha = fh.read(SHA256_LEN)
    json_len = struct.unpack(">Q", raw_len)[0]
    body_len = size - TRAILER_SIZE - json_len
    if json_len <= 0 or body_len <= 0:
        fail("文件尾部已有 magic 但 json 长度不合法（%d），拒绝改写：%s" % (json_len, fh.name))
    fh.seek(body_len)
    try:
        meta = json.loads(fh.read(json_len).decode("utf-8"))
    except (UnicodeDecodeError, ValueError) as exc:
        fail("文件尾部 trailer 的 json 解析失败（%s），拒绝改写：%s" % (exc, fh.name))
    return body_len, meta, body_sha


def sha256_range(fh, length, chunk=1 << 20):
    fh.seek(0)
    digest = hashlib.sha256()
    remaining = length
    while remaining > 0:
        block = fh.read(min(chunk, remaining))
        if not block:
            break
        digest.update(block)
        remaining -= len(block)
    if remaining != 0:
        fail("读取二进制时长度不足，文件可能已损坏：%s" % fh.name)
    return digest.digest()


def build_meta(args):
    version = args.version or os.environ.get("VERSION", "")
    platform = args.platform or os.environ.get("PLATFORM", "")
    min_version = args.min_version or os.environ.get("MIN_VERSION") or "1.0.0"
    build_time = args.build_time or os.environ.get("BUILD_TIME") or time.strftime(
        "%Y-%m-%dT%H:%M:%SZ", time.gmtime()
    )
    if not version:
        fail("必须提供 --version（或环境变量 VERSION）")
    if not platform or "/" not in platform or platform.startswith("/") or platform.endswith("/"):
        fail("--platform 必须形如 <os>/<arch>，实际: %r" % platform)
    return {
        "version": version,
        "buildTime": build_time,
        "minVersion": min_version,
        "platform": platform,
    }


def check(path):
    with open(path, "rb") as fh:
        size = os.fstat(fh.fileno()).st_size
        parsed = read_trailer(fh, size)
        if parsed[1] is None:
            fail("%s 尾部没有 trailer" % path)
        body_len, meta, body_sha = parsed
        if sha256_range(fh, body_len) != body_sha:
            fail("%s 的 body sha256 与 trailer 声明不一致" % path)
    print("OK  %s body=%d trailer=%s" % (path, body_len, json.dumps(meta, ensure_ascii=False, sort_keys=True)))


def append(path, meta):
    mode = os.stat(path).st_mode
    json_bytes = json.dumps(meta, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    if len(json_bytes) > (1 << 16):
        fail("trailer 元信息过长（%d 字节）" % len(json_bytes))

    with open(path, "rb") as src:
        size = os.fstat(src.fileno()).st_size
        parsed = read_trailer(src, size)
        # 已有 trailer：剥掉旧的一段再写，避免重复执行时层层叠加；同时校验旧 body 未被改动。
        if parsed[1] is not None:
            body_len, old_meta, old_sha = parsed
            if sha256_range(src, body_len) != old_sha:
                fail("%s 已有 trailer 但 body sha256 与声明不一致，拒绝改写" % path)
        else:
            body_len = size

        src.seek(0)
        suffix = ".trailer.tmp"
        fd, tmp = tempfile.mkstemp(prefix=".trailer-", suffix=suffix, dir=os.path.dirname(os.path.abspath(path)))
        os.close(fd)
        try:
            digest = hashlib.sha256()
            written = 0
            with open(tmp, "wb") as dst:
                remaining = body_len
                while remaining > 0:
                    block = src.read(min(1 << 20, remaining))
                    if not block:
                        fail("读取二进制时长度不足，文件可能已损坏：%s" % path)
                    digest.update(block)
                    dst.write(block)
                    written += len(block)
                    remaining -= len(block)
                if written != body_len:
                    fail("写入 body 长度不一致：%d != %d" % (written, body_len))
                dst.write(json_bytes)
                dst.write(struct.pack(">Q", len(json_bytes)))
                dst.write(digest.digest())
                dst.write(MAGIC)
            os.chmod(tmp, mode & 0o7777)
            os.replace(tmp, path)
        except BaseException:
            if os.path.exists(tmp):
                os.remove(tmp)
            raise
    print(
        "OK  %s body=%d json=%d trailer=%s"
        % (path, body_len, len(json_bytes), json.dumps(meta, ensure_ascii=False, sort_keys=True))
    )


def main():
    parser = argparse.ArgumentParser(description="给 Go 插件端可执行文件追加/校验发布元信息 trailer")
    parser.add_argument("--binary", required=True, help="目标可执行文件（如 bin/agent、bin/agent.exe）")
    parser.add_argument("--version", default="", help="发布版本号，默认取环境变量 VERSION")
    parser.add_argument("--platform", default="", help="平台，形如 linux/amd64，默认取环境变量 PLATFORM")
    parser.add_argument("--min-version", default="", help="最低兼容版本，默认取环境变量 MIN_VERSION，缺省 1.0.0")
    parser.add_argument("--build-time", default="", help="构建时间（UTC，ISO8601），默认取环境变量 BUILD_TIME 或当前时间")
    parser.add_argument("--check", action="store_true", help="只校验已有 trailer，不修改文件")
    args = parser.parse_args()

    if not os.path.isfile(args.binary):
        fail("找不到文件：%s" % args.binary)
    if args.check:
        check(args.binary)
        return

    append(args.binary, build_meta(args))


if __name__ == "__main__":
    main()
