/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.whitelist;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 授权集中管理的常量定义。
 * <p>
 * 用字符串常量而不是枚举落库：列表查询与过滤器直接按字段值比较，避免枚举 code 与展示文案在
 * 前端/后端各维护一份。
 * </p>
 *
 * @author jpom
 * @since 2.11.17
 */
public final class WhitelistConst {

    private WhitelistConst() {
    }

    /**
     * 作用域：整个工作空间（该空间所有机器）
     */
    public static final String SCOPE_SPACE = "SPACE";
    /**
     * 作用域：机器分组
     */
    public static final String SCOPE_GROUP = "GROUP";
    /**
     * 作用域：单台机器
     */
    public static final String SCOPE_MACHINE = "MACHINE";
    /**
     * 作用域：单个连接通道（SSH/FTP 记录，scopeId 为对应资产 id）
     */
    public static final String SCOPE_ASSET = "ASSET";

    /**
     * 用途：项目存放路径授权（下发到插件端）
     */
    public static final String USAGE_PROJECT_PATH = "PROJECT_PATH";
    /**
     * 用途：项目日志路径授权（下发到插件端）
     */
    public static final String USAGE_PROJECT_LOG = "PROJECT_LOG";
    /**
     * 用途：可编辑文件后缀（下发到插件端）
     */
    public static final String USAGE_FILE_EDIT_SUFFIX = "FILE_EDIT_SUFFIX";
    /**
     * 用途：分发授权路径（服务端校验）
     */
    public static final String USAGE_OUTGIVING = "OUTGIVING";
    /**
     * 用途：静态目录（服务端校验）
     */
    public static final String USAGE_STATIC_DIR = "STATIC_DIR";
    /**
     * 用途：远程下载安全 HOST（服务端校验）
     */
    public static final String USAGE_REMOTE_DOWNLOAD = "REMOTE_DOWNLOAD";
    /**
     * 用途：发布目标路径（服务端校验）
     */
    public static final String USAGE_RELEASE_PATH = "RELEASE_PATH";
    /**
     * 用途：SSH 通道可浏览/操作的目录
     */
    public static final String USAGE_SSH_FILE_DIR = "SSH_FILE_DIR";
    /**
     * 用途：SSH 通道可编辑文件后缀
     */
    public static final String USAGE_SSH_EDIT_SUFFIX = "SSH_EDIT_SUFFIX";
    /**
     * 用途：SSH 通道禁止执行的命令片段
     */
    public static final String USAGE_SSH_CMD_DENY = "SSH_CMD_DENY";
    /**
     * 用途：FTP 通道可浏览/操作的目录
     */
    public static final String USAGE_FTP_FILE_DIR = "FTP_FILE_DIR";
    /**
     * 用途：FTP 通道可编辑文件后缀
     */
    public static final String USAGE_FTP_EDIT_SUFFIX = "FTP_EDIT_SUFFIX";

    /**
     * 条目类型：目录
     */
    public static final String ITEM_PATH = "PATH";
    /**
     * 条目类型：下载 HOST
     */
    public static final String ITEM_HOST = "HOST";
    /**
     * 条目类型：文件后缀（可带编码）
     */
    public static final String ITEM_SUFFIX = "SUFFIX";
    /**
     * 条目类型：命令片段（禁止执行）
     */
    public static final String ITEM_COMMAND = "COMMAND";

    /**
     * 合并方式：并集（默认）
     */
    public static final String MODE_ADD = "ADD";
    /**
     * 合并方式：覆盖（仅机器级允许，覆盖低优先级的同用途条目）
     */
    public static final String MODE_OVERRIDE = "OVERRIDE";

    /**
     * 来源：人工新增/编辑
     */
    public static final String SOURCE_MANUAL = "MANUAL";
    /**
     * 来源：历史配置迁移
     */
    public static final String SOURCE_LEGACY = "LEGACY";
    /**
     * 来源：项目自身路径派生
     */
    public static final String SOURCE_PROJECT = "PROJECT_DERIVED";

    /**
     * 下发状态：待下发
     */
    public static final String STATUS_PENDING = "PENDING";
    /**
     * 下发状态：与期望一致
     */
    public static final String STATUS_OK = "OK";
    /**
     * 下发状态：下发失败
     */
    public static final String STATUS_FAIL = "FAIL";
    /**
     * 下发状态：机器离线
     */
    public static final String STATUS_OFFLINE = "OFFLINE";
    /**
     * 下发状态：插件端实际值与期望不一致
     */
    public static final String STATUS_DRIFT = "DRIFT";
    /**
     * 下发状态：跨工作空间目录冲突，等待人工处理
     */
    public static final String STATUS_CONFLICT = "CONFLICT";

    /**
     * 全部用途（顺序即展示顺序）；新增用途必须同步这里，避免「解析全部用途」漏项
     */
    public static final List<String> ALL_USAGES = Collections.unmodifiableList(Arrays.asList(
        USAGE_PROJECT_PATH, USAGE_PROJECT_LOG, USAGE_FILE_EDIT_SUFFIX, USAGE_OUTGIVING, USAGE_STATIC_DIR,
        USAGE_REMOTE_DOWNLOAD, USAGE_RELEASE_PATH, USAGE_SSH_FILE_DIR, USAGE_SSH_EDIT_SUFFIX, USAGE_SSH_CMD_DENY,
        USAGE_FTP_FILE_DIR, USAGE_FTP_EDIT_SUFFIX));

    /**
     * 机器维度可见的用途：只有「下发插件端」的 3 类（项目路径 / 项目日志 / 可编辑后缀）。
     * <p>
     * 服务端校验型用途（分发/静态目录/远程下载 HOST/发布目标路径）按工作空间校验，与具体机器无关；
     * SSH/FTP 通道用途按通道资产校验。它们都不能出现在「这台机器的生效条目」里。
     * </p>
     */
    public static final List<String> MACHINE_DIMENSION_USAGES = machineDimensionUsages();

    private static List<String> machineDimensionUsages() {
        List<String> usages = new ArrayList<>();
        for (String usage : ALL_USAGES) {
            if (machineUsage(usage)) {
                usages.add(usage);
            }
        }
        return Collections.unmodifiableList(usages);
    }

    /**
     * 判断用途是否需要下发到插件端
     *
     * @param usage 用途
     * @return true 需要下发
     */
    public static boolean machineUsage(String usage) {
        return USAGE_PROJECT_PATH.equals(usage) || USAGE_PROJECT_LOG.equals(usage) || USAGE_FILE_EDIT_SUFFIX.equals(usage);
    }

    /**
     * 判断用途是否为连接通道型（SSH/FTP，按 ASSET 作用域生效，不下发插件端）
     *
     * @param usage 用途
     * @return true 通道授权
     */
    public static boolean channelUsage(String usage) {
        return USAGE_SSH_FILE_DIR.equals(usage) || USAGE_SSH_EDIT_SUFFIX.equals(usage) || USAGE_SSH_CMD_DENY.equals(usage)
            || USAGE_FTP_FILE_DIR.equals(usage) || USAGE_FTP_EDIT_SUFFIX.equals(usage);
    }

    /**
     * 判断用途是否为服务端校验型
     *
     * @param usage 用途
     * @return true 服务端校验
     */
    public static boolean serverUsage(String usage) {
        return !machineUsage(usage) && !channelUsage(usage);
    }
}
