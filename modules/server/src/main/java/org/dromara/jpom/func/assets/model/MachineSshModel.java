/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.assets.model;

import cn.hutool.core.util.CharsetUtil;
import cn.hutool.core.util.EnumUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSONArray;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import org.dromara.jpom.db.TableName;
import org.dromara.jpom.model.BaseGroupNameModel;
import org.dromara.jpom.model.data.SshModel;
import org.dromara.jpom.plugins.ISshInfo;

import java.nio.charset.Charset;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * @author bwcx_jzy
 * @see SshModel
 * @since 2023/2/25
 */
@EqualsAndHashCode(callSuper = true)
@TableName(value = "MACHINE_SSH_INFO",
    nameKey = "i18n.machine_ssh_info.8dbb")
@Data
@NoArgsConstructor
public class MachineSshModel extends BaseGroupNameModel implements ISshInfo {

    /**
     * 主机地址
     */
    private String host;
    /**
     * 端口
     */
    private Integer port;
    /**
     * 登录账号
     */
    private String user;
    /**
     * 账号密码，证书密码
     */
    private String password;
    /**
     * 编码格式
     */
    private String charset;
    /**
     * ssh 私钥
     */
    private String privateKey;

    private String connectType;
    /**
     * 节点超时时间
     */
    private Integer timeout;

    /**
     * ssh连接状态
     * <p>
     * 状态{0 无法连接，1 正常，2 禁用监控（资产所在分组在禁用监控名单中），3 监控已暂停}
     * <p>
     * 3 表示连续认证失败后自动监控已被退避收敛暂停/停止：此时只是不再建立连接，
     * 上一次监控到的 OS、java 版本、插件端进程、docker 等信息仍保留，提示里带失败次数、
     * 剩余等待秒数与最后错误摘要；人工「立即重试」或修改密码/密钥后回到 0/1。
     */
    private Integer status;
    /**
     * 状态消息
     */
    private String statusMsg;

    private String allowEditSuffix;

    /**
     * 是否录制终端会话
     * <p>
     * 资产上切换后，下一次建立终端连接即按新值生效（无需重启服务）；已打开的会话不受影响。
     * 为空按关闭处理。
     */
    private Boolean terminalRecord;

    /**
     * 是否向终端注入 shell integration 脚本（用于采集精确命令与退出码）
     * <p>
     * 注入会在终端里回显一行脚本，默认关闭；关闭时命令索引退化为按键推断（准确度较低但终端干净）。
     */
    private Boolean terminalRecordShellIntegration;

    /**
     * 系统名称
     */
    private String osName;

    public void setOsName(String osName) {
        this.osName = StrUtil.maxLength(osName, 45);
    }

    /**
     * 机器主机名
     */
    private String hostName;

    public void setHostName(String hostName) {
        this.hostName = StrUtil.maxLength(hostName, 240);
    }

    /**
     * 系统版本
     */
    private String osVersion;
    /**
     * 总内存
     */
    private Long osMoneyTotal;
    /**
     * 硬盘总大小
     */
    private Long osFileStoreTotal;
    /**
     * CPU 型号
     */
    private String osCpuIdentifierName;
    /**
     * CPU数
     */
    private Integer osCpuCores;
    /**
     * 占用cpu
     */
    private Double osOccupyCpu;
    /**
     * 占用内存 （总共）
     */
    private Double osOccupyMemory;
    /**
     * 占用磁盘
     */
    private Double osMaxOccupyDisk;
    /**
     * 占用磁盘 分区名
     */
    private String osMaxOccupyDiskName;
    /**
     * 负载
     */
    private String osLoadAverage;
    /**
     * 系统运行时间（自启动以来的时间）。
     * 自启动以来的毫秒数。
     */
    private Long osSystemUptime;
    /**
     * jpom 查询进程号
     */
    private Integer jpomAgentPid;
    /**
     * java 版本
     */
    private String javaVersion;
    /**
     * 监控探测到的插件端引擎（java/go，多个用逗号分隔，为空表示未探测到插件端）
     */
    private String jpomEngine;
    /**
     * 服务器中的 docker 信息
     */
    private String dockerInfo;

    public MachineSshModel(String id) {
        setId(id);
    }

    public void allowEditSuffix(List<String> allowEditSuffix) {
        if (allowEditSuffix == null) {
            this.allowEditSuffix = null;
        } else {
            this.allowEditSuffix = JSONArray.toJSONString(allowEditSuffix);
        }
    }

    @Override
    public String id() {
        return getId();
    }

    @Override
    public String host() {
        return getHost();
    }

    @Override
    public String user() {
        return getUser();
    }

    @Override
    public String password() {
        return getPassword();
    }

    @Override
    public String privateKey() {
        return getPrivateKey();
    }

    @Override
    public int port() {
        return ObjectUtil.defaultIfNull(getPort(), 0);
    }

    @Override
    public ISshInfo.ConnectType connectType() {
        return EnumUtil.fromString(MachineSshModel.ConnectType.class, this.connectType, MachineSshModel.ConnectType.PASS);
    }

    /**
     * 超时时间
     *
     * @return 最小值 1 秒钟
     */
    @Override
    public int timeout() {
        if (this.timeout == null) {
            return (int) TimeUnit.SECONDS.toMillis(5);
        }
        return (int) TimeUnit.SECONDS.toMillis(Math.max(1, this.timeout));
    }

    @Override
    public Charset charset() {
        return CharsetUtil.parse(this.getCharset(), CharsetUtil.CHARSET_UTF_8);
    }
}
