/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.sshtunnel;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.model.data.SshModel;
import org.dromara.jpom.model.data.SshTunnelModel;
import org.dromara.jpom.model.sshtunnel.SshTunnelStatus;
import org.dromara.jpom.model.sshtunnel.SshTunnelType;
import org.dromara.jpom.service.connect.ConnectFailureGuard;
import org.dromara.jpom.service.h2db.BaseWorkspaceService;
import org.dromara.jpom.service.node.ssh.SshService;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import jakarta.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * SSH 隧道（端口转发）业务层
 * <p>
 * 职责：工作空间校验、参数校验、冲突校验、状态持久化；真正的连接与转发交给 {@link SshTunnelManager}。
 * 所有权校验一律走 {@link BaseWorkspaceService} 家族方法（按 id + 当前工作空间），
 * 禁止用全局 {@code getByKey(id)} 直接操作别的工作空间的数据。
 *
 * @author bwcx_jzy
 * @since 2026/11/30
 */
@Service
public class SshTunnelService extends BaseWorkspaceService<SshTunnelModel> {

    private final SshTunnelManager tunnelManager;
    private final SshService sshService;
    private final ConnectFailureGuard connectFailureGuard;

    public SshTunnelService(SshTunnelManager tunnelManager, SshService sshService, ConnectFailureGuard connectFailureGuard) {
        this.tunnelManager = tunnelManager;
        this.sshService = sshService;
        this.connectFailureGuard = connectFailureGuard;
    }

    @Override
    protected void fillInsert(SshTunnelModel tunnelModel) {
        super.fillInsert(tunnelModel);
        if (StrUtil.isEmpty(tunnelModel.getLastStatus())) {
            tunnelModel.setLastStatus(SshTunnelStatus.STOPPED.name());
        }
    }

    @Override
    protected void fillSelectResult(SshTunnelModel data) {
        if (data == null) {
            return;
        }
        this.fillRuntimeStatus(data);
    }

    /**
     * 用运行期真值覆盖展示状态
     * <p>
     * 只改内存对象、不写库：读取接口不应产生写操作。库里残留的 RUNNING 若运行期无实例，
     * 说明服务端重启或连接已断开，展示为异常并给出原因，由自动启动任务/用户决定是否重新拉起。
     *
     * @param data 隧道
     */
    private void fillRuntimeStatus(SshTunnelModel data) {
        SshTunnelRuntime runtime = tunnelManager.runtime(data.getId());
        if (runtime != null) {
            data.setLastStatus(SshTunnelStatus.RUNNING.name());
            data.setLastStatusMsg(StrUtil.EMPTY);
            return;
        }
        if (data.statusEnum() == SshTunnelStatus.RUNNING) {
            data.setLastStatus(SshTunnelStatus.ERROR.name());
            data.setLastStatusMsg(I18nMessageUtil.get("i18n.ssh_tunnel_connection_lost.70ed"));
        }
    }

    /**
     * 取单条（校验工作空间）
     *
     * @param id      隧道 id
     * @param request 请求
     * @return 隧道
     */
    public SshTunnelModel getItem(String id, HttpServletRequest request) {
        SshTunnelModel model = this.getByKey(id, request);
        Assert.notNull(model, I18nMessageUtil.get("i18n.ssh_tunnel_not_exist.f859"));
        this.fillSshName(CollUtil.newArrayList(model));
        return model;
    }

    /**
     * 回填 SSH 记录名称（列表展示用）
     *
     * @param list 隧道列表
     */
    public void fillSshName(List<SshTunnelModel> list) {
        if (CollUtil.isEmpty(list)) {
            return;
        }
        List<String> sshIds = list.stream()
            .map(SshTunnelModel::getSshId)
            .filter(StrUtil::isNotEmpty)
            .distinct()
            .collect(Collectors.toList());
        if (CollUtil.isEmpty(sshIds)) {
            return;
        }
        List<SshModel> sshList = sshService.listById(sshIds, false);
        Map<String, String> nameMap = new HashMap<>(sshList.size());
        Optional.ofNullable(sshList).orElse(CollUtil.newArrayList())
            .forEach(sshModel -> nameMap.put(sshModel.getId(), sshModel.getName()));
        list.forEach(item -> item.setSshName(nameMap.get(item.getSshId())));
    }

    /**
     * 保存隧道（新增 / 编辑）
     *
     * @param model   隧道
     * @param request 请求
     */
    public void saveItem(SshTunnelModel model, HttpServletRequest request) {
        SshTunnelChecks.assertValid(model);
        this.getCheckUserWorkspace(request);
        // SSH 归属校验：只能绑定当前工作空间下的 SSH 记录；machineSshId 一律由服务端解析，忽略前端传值
        SshModel sshModel = sshService.getByKey(model.getSshId(), request);
        Assert.notNull(sshModel, I18nMessageUtil.get("i18n.ssh_tunnel_ssh_required.e7f1"));
        Assert.hasText(sshModel.getMachineSshId(), I18nMessageUtil.get("i18n.ssh_tunnel_ssh_required.e7f1"));
        model.setMachineSshId(sshModel.getMachineSshId());
        model.setAutoStart(Boolean.TRUE.equals(model.getAutoStart()));
        this.assertNotConflict(model);
        if (StrUtil.isEmpty(model.getId())) {
            model.setLastStatus(SshTunnelStatus.STOPPED.name());
            model.setLastStatusMsg(StrUtil.EMPTY);
            this.insert(model);
            return;
        }
        SshTunnelModel old = this.getByKey(model.getId(), request);
        Assert.notNull(old, I18nMessageUtil.get("i18n.ssh_tunnel_not_exist.f859"));
        // 运行中禁止改配置：端点变化后旧转发仍在跑，容易和界面对不上
        Assert.state(!tunnelManager.isRunning(old.getId()), I18nMessageUtil.get("i18n.ssh_tunnel_running.c8ba"));
        this.updateById(model, request);
    }

    /**
     * 冲突校验（同一台 Jpom 服务器的端口 / 同一 SSH 记录的远端端口）
     *
     * @param model 隧道
     */
    private void assertNotConflict(SshTunnelModel model) {
        SshTunnelType type = model.typeEnum();
        SshTunnelModel query = new SshTunnelModel();
        query.setType(type.name());
        query.setListenPort(model.getListenPort());
        if (type == SshTunnelType.REMOTE) {
            query.setSshId(model.getSshId());
        } else {
            query.setListenAddress(model.getListenAddress());
        }
        List<SshTunnelModel> exists = this.listByBean(query, false);
        Optional<SshTunnelModel> conflict = Optional.ofNullable(exists).orElse(CollUtil.newArrayList())
            .stream()
            .filter(item -> !StrUtil.equals(item.getId(), model.getId()))
            .findFirst();
        if (!conflict.isPresent()) {
            return;
        }
        String name = conflict.get().getName();
        if (type == SshTunnelType.REMOTE) {
            throw new IllegalStateException(StrUtil.format(I18nMessageUtil.get("i18n.ssh_tunnel_remote_port_exists.f03d"), name));
        }
        throw new IllegalStateException(StrUtil.format(I18nMessageUtil.get("i18n.ssh_tunnel_listen_exists.4749"), name));
    }

    /**
     * 删除隧道（先停止，避免留下占着端口的孤儿转发）
     *
     * @param id      隧道 id
     * @param request 请求
     */
    public void deleteItem(String id, HttpServletRequest request) {
        SshTunnelModel model = this.getItem(id, request);
        tunnelManager.stop(model.getId());
        this.delByKey(id, request);
    }

    /**
     * 启动 / 停止 / 重启
     *
     * @param id      隧道 id
     * @param opt     操作
     * @param request 请求
     * @return 操作后的隧道
     */
    public SshTunnelModel operate(String id, String opt, HttpServletRequest request) {
        SshTunnelModel model = this.getItem(id, request);
        // 人工启停视为已修复：清空自动拉起的失败计数，避免继续被退避/停止挡住
        connectFailureGuard.reset(SshTunnelAutoStartTask.GUARD_KEY_PREFIX + id);
        String option = StrUtil.trimToEmpty(opt).toLowerCase();
        switch (option) {
            case "start":
                this.start(model, request);
                break;
            case "stop":
                this.stop(model, request);
                break;
            case "restart":
                this.stop(model, request);
                this.start(model, request);
                break;
            default:
                throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.ssh_project_operate_unsupported.3d18"), opt));
        }
        return this.getItem(id, request);
    }

    /**
     * 启动并落状态（失败时把原因写进 lastStatusMsg 再抛给上层）
     *
     * @param model   隧道
     * @param request 请求
     */
    private void start(SshTunnelModel model, HttpServletRequest request) {
        SshTunnelChecks.assertValid(model);
        try {
            tunnelManager.start(model);
        } catch (RuntimeException e) {
            this.updateStatus(model.getId(), SshTunnelStatus.ERROR, e.getMessage(), request, false);
            throw e;
        }
        this.updateStatus(model.getId(), SshTunnelStatus.RUNNING, StrUtil.EMPTY, request, true);
    }

    private void stop(SshTunnelModel model, HttpServletRequest request) {
        tunnelManager.stop(model.getId());
        this.updateStatus(model.getId(), SshTunnelStatus.STOPPED, StrUtil.EMPTY, request, false);
    }

    /**
     * 更新运行状态（只写状态字段）
     *
     * @param id      隧道 id
     * @param status  状态
     * @param message 消息
     * @param request 请求（后台任务传 null）
     * @param start   true 记启动时间，false 记停止时间
     */
    public void updateStatus(String id, SshTunnelStatus status, String message, HttpServletRequest request, boolean start) {
        SshTunnelModel patch = new SshTunnelModel(id);
        patch.setLastStatus(status.name());
        patch.setLastStatusMsg(StrUtil.sub(StrUtil.nullToEmpty(message), 0, 490));
        if (start) {
            patch.setLastStartTime(System.currentTimeMillis());
        } else {
            patch.setLastStopTime(System.currentTimeMillis());
        }
        if (request == null) {
            this.updateById(patch);
        } else {
            this.updateById(patch, request);
        }
    }

    /**
     * 配置了自动启动的隧道（服务端启动后拉起）
     *
     * @return 列表
     */
    public List<SshTunnelModel> listAutoStart() {
        SshTunnelModel query = new SshTunnelModel();
        query.setAutoStart(true);
        return this.listByBean(query, false);
    }

    /**
     * 全量隧道（后台任务用，不区分工作空间）
     *
     * @return 列表
     */
    public List<SshTunnelModel> listAll() {
        return this.list(false);
    }

    /**
     * 某个 SSH 记录下是否已配置隧道（SSH 资产删除守卫用）
     *
     * @param sshId SSH 记录 id
     * @return 隧道条数
     */
    public int countBySshId(String sshId) {
        if (StrUtil.isEmpty(sshId)) {
            return 0;
        }
        SshTunnelModel query = new SshTunnelModel();
        query.setSshId(sshId);
        return (int) this.count(query);
    }
}
