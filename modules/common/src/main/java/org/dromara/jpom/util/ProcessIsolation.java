/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.util;

import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.SecureUtil;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * 当前进程的托管事实（systemd 单元、主机标识）
 *
 * <p>同机部署多个插件端时，谁拉起谁决定了 cgroup 归属：被别的插件端（或它的节点脚本）拉起的进程会落进
 * 对方的 systemd 单元，该单元重启/升级时 systemd 按 {@code KillMode=control-group} 把整组进程 SIGTERM，
 * 于是「升级 A 把 B 打掉」。判断这件事需要两个事实：本进程在哪个单元里、是不是同一台主机。
 * 这两个事实只能由进程自己读，所以插件端在 {@code /info} 的 manifest 里上报，服务端据此做同机比对。</p>
 *
 * <p>只读、无副作用：解析是纯函数（{@link #parseServiceUnit(String)}），文件读取与缓存分离，
 * 便于在不依赖真实宿主的单测里验证三种 cgroup 形态（v1 多层级、v2 统一层级、非 systemd 的会话作用域）。</p>
 *
 * @author jpom
 * @since 2.11.15.7
 */
public final class ProcessIsolation {

    /**
     * 内核暴露的当前进程 cgroup 归属
     */
    public static final String CGROUP_FILE = "/proc/self/cgroup";

    /**
     * 主机标识候选文件（Linux 发行版两种存放位置）
     */
    private static final String[] MACHINE_ID_FILES = {"/etc/machine-id", "/var/lib/dbus/machine-id"};

    /**
     * systemd 单元后缀：只有 {@code .service} 视为「由单元托管」，{@code .scope} 是临时作用域
     */
    private static final String SERVICE_SUFFIX = ".service";

    private static volatile String cachedServiceUnit;

    private static volatile String cachedHostId;

    private ProcessIsolation() {
    }

    /**
     * 解析 cgroup 文件内容，取出所在 systemd 单元名
     *
     * <p>cgroup v1 按控制器多行（{@code 5:cpu:/system.slice/x.service}），v2 只有一行（{@code 0::/system.slice/x.service}）；
     * 两种形态都取路径最后一段。路径不以 {@code .service} 结尾（裸进程在 {@code session-*.scope}、容器内为 {@code /}）
     * 返回空串——表示「没有由 systemd 单元托管」。</p>
     *
     * @param cgroupContent {@code /proc/self/cgroup} 的内容，可为空
     * @return 单元名（如 {@code jpom-agent.service}），未托管返回空串
     */
    public static String parseServiceUnit(String cgroupContent) {
        if (StrUtil.isBlank(cgroupContent)) {
            return StrUtil.EMPTY;
        }
        for (String line : StrUtil.splitTrim(cgroupContent, '\n')) {
            // 格式：<hierarchy-id>:<controllers>:<path>，path 本身可能带冒号，所以只切最后一列
            int splitIndex = line.lastIndexOf(':');
            if (splitIndex < 0) {
                continue;
            }
            String path = StrUtil.trim(line.substring(splitIndex + 1));
            if (!StrUtil.endWith(path, SERVICE_SUFFIX)) {
                continue;
            }
            int slashIndex = path.lastIndexOf('/');
            String unit = slashIndex < 0 ? path : path.substring(slashIndex + 1);
            if (StrUtil.isNotBlank(unit)) {
                return unit;
            }
        }
        return StrUtil.EMPTY;
    }

    /**
     * 主机标识摘要：{@code machine-id} 前 12 位 sha1
     *
     * <p>只上报摘要，不上报原值——原 machine-id 可被用于关联其它服务，摘要足够做「同一台主机」的比对。</p>
     *
     * @param machineId machine-id 原文，可为空
     * @return 摘要，无法判定返回空串
     */
    public static String hostIdOf(String machineId) {
        String trim = StrUtil.trim(machineId);
        if (StrUtil.isBlank(trim)) {
            return StrUtil.EMPTY;
        }
        return StrUtil.sub(SecureUtil.sha1(trim), 0, 12);
    }

    /**
     * 当前进程所在的 systemd 单元（首次调用读取后缓存）
     *
     * @return 单元名，未托管或非 Linux 返回空串
     */
    public static String serviceUnit() {
        String value = cachedServiceUnit;
        if (value == null) {
            value = parseServiceUnit(readCgroup());
            cachedServiceUnit = value;
        }
        return value;
    }

    /**
     * 当前主机标识摘要（首次调用读取后缓存）
     *
     * @return 摘要，读不到 machine-id 返回空串
     */
    public static String hostId() {
        String value = cachedHostId;
        if (value == null) {
            value = hostIdOf(readMachineId());
            cachedHostId = value;
        }
        return value;
    }

    /**
     * 清空缓存（单测与「运行期间迁移单元」的场景使用）
     */
    public static void resetCache() {
        cachedServiceUnit = null;
        cachedHostId = null;
    }

    private static String readCgroup() {
        return readSmallFile(CGROUP_FILE);
    }

    private static String readMachineId() {
        for (String path : MACHINE_ID_FILES) {
            String content = readSmallFile(path);
            if (StrUtil.isNotBlank(content)) {
                return content;
            }
        }
        return StrUtil.EMPTY;
    }

    /**
     * 读取一个「小文件」的文本（cgroup / machine-id）
     *
     * <p>必须走 {@code java.nio.Files} 而不是按文件长度读取的封装：{@code /proc/} 下的伪文件
     * {@code st_size} 恒为 0，凡是先取长度再读的写法都会拿到空串，表现就是「有主机标识、却没有单元名」。
     * 读不到（容器无权限、非 Linux、文件不存在）统一返回空串，不抛异常、不阻塞启动。</p>
     *
     * @param path 绝对路径
     * @return 文件内容（可能为空串）
     */
    static String readSmallFile(String path) {
        try {
            byte[] bytes = Files.readAllBytes(Paths.get(path));
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return StrUtil.EMPTY;
        }
    }
}
