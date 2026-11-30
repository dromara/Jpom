/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.model.data;

import cn.hutool.core.annotation.PropIgnore;
import cn.hutool.core.util.StrUtil;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.dromara.jpom.db.TableName;
import org.dromara.jpom.model.BaseGroupModel;
import org.dromara.jpom.model.sshtunnel.SshTunnelStatus;
import org.dromara.jpom.model.sshtunnel.SshTunnelType;

/**
 * SSH 隧道（端口转发）
 * <p>
 * 归属于「工作空间」，通过工作空间里已有的 SSH 记录（{@link SshModel}）建立转发：
 * 保存时由服务端把 sshId 解析成机器 SSH 资产 id 写入 machineSshId，
 * 前端传的 machineSshId 一律忽略（避免跨空间绑定他人资产）。
 *
 * @author bwcx_jzy
 * @since 2026/11/30
 */
@TableName(value = "SSH_TUNNEL_INFO",
    nameKey = "i18n.ssh_tunnel_info.35b7")
@Data
@EqualsAndHashCode(callSuper = true)
public class SshTunnelModel extends BaseGroupModel {

    /**
     * 隧道名称
     */
    private String name;
    /**
     * 关联的工作空间 SSH 记录 id
     */
    private String sshId;
    /**
     * 机器 SSH 资产 id（保存时服务端按 sshId 解析覆盖）
     */
    private String machineSshId;
    /**
     * 转发类型 LOCAL / REMOTE / DYNAMIC
     *
     * @see SshTunnelType
     */
    private String type;
    /**
     * 监听地址（LOCAL / DYNAMIC 为本机绑定地址，REMOTE 由目标机 sshd 决定）
     */
    private String listenAddress;
    /**
     * 监听端口（LOCAL / DYNAMIC 为本机端口，REMOTE 为目标机端口）
     */
    private Integer listenPort;
    /**
     * 目标地址（LOCAL 为目标机侧地址，REMOTE 为本机侧地址，DYNAMIC 不使用）
     */
    private String targetHost;
    /**
     * 目标端口
     */
    private Integer targetPort;
    /**
     * 服务端启动后是否自动拉起
     */
    private Boolean autoStart;
    /**
     * 备注
     */
    private String remark;
    /**
     * 排序
     */
    private Float sortValue;
    /**
     * 最近一次状态 RUNNING / STOPPED / ERROR
     *
     * @see SshTunnelStatus
     */
    private String lastStatus;
    /**
     * 最近一次状态消息
     */
    private String lastStatusMsg;
    /**
     * 最近一次启动时间
     */
    private Long lastStartTime;
    /**
     * 最近一次停止时间
     */
    private Long lastStopTime;

    /**
     * SSH 记录名称（关联查询后回填，不落库）
     */
    @PropIgnore
    private String sshName;

    public SshTunnelModel() {
    }

    public SshTunnelModel(String id) {
        this.setId(id);
    }

    /**
     * 类型枚举（无法识别返回 null）
     *
     * @return 类型
     */
    public SshTunnelType typeEnum() {
        return SshTunnelType.parse(this.type);
    }

    /**
     * 状态枚举
     *
     * @return 状态
     */
    public SshTunnelStatus statusEnum() {
        return SshTunnelStatus.parse(this.lastStatus);
    }

    /**
     * 是否配置为自动启动
     *
     * @return true 自动启动
     */
    public boolean autoStartEnabled() {
        return Boolean.TRUE.equals(this.autoStart);
    }

    /**
     * 监听端点展示文本，例如 127.0.0.1:8080
     *
     * @return 文本
     */
    public String listenDesc() {
        return StrUtil.format("{}:{}", StrUtil.emptyToDefault(this.listenAddress, "127.0.0.1"), StrUtil.toStringOrNull(this.listenPort));
    }

    /**
     * 目标端点展示文本，例如 db.internal:5432
     *
     * @return 文本
     */
    public String targetDesc() {
        if (this.typeEnum() == SshTunnelType.DYNAMIC) {
            return "SOCKS5";
        }
        return StrUtil.format("{}:{}", StrUtil.toStringOrNull(this.targetHost), StrUtil.toStringOrNull(this.targetPort));
    }
}
