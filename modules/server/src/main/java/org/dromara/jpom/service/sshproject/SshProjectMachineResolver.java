/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.sshproject;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.assets.model.MachineSshModel;
import org.dromara.jpom.func.assets.server.MachineSshServer;
import org.dromara.jpom.func.whitelist.WhitelistChannelMigration;
import org.dromara.jpom.func.whitelist.WhitelistConst;
import org.dromara.jpom.func.whitelist.service.WhitelistChannelService;
import org.dromara.jpom.model.data.SshModel;
import org.dromara.jpom.model.data.SshProjectModel;
import org.dromara.jpom.service.node.ssh.SshService;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * SSH 项目 → SSH 记录/资产解析与授权校验
 * <p>
 * 归属与授权判定统一收口在这里：保存与运行期（文件管理、执行、日志、版本）都经此解析，
 * 避免只在保存处校验、运行期仍可命中其他工作空间的 SSH 资产。
 *
 * @author bwcx_jzy
 * @since 2026/11/20
 */
@Component
public class SshProjectMachineResolver {

    private final SshService sshService;
    private final MachineSshServer machineSshServer;
    private final WhitelistChannelService whitelistChannelService;

    public SshProjectMachineResolver(SshService sshService, MachineSshServer machineSshServer,
                                     WhitelistChannelService whitelistChannelService) {
        this.sshService = sshService;
        this.machineSshServer = machineSshServer;
        this.whitelistChannelService = whitelistChannelService;
    }

    /**
     * 解析项目绑定的工作空间 SSH 记录
     *
     * @param project 项目
     * @return SSH 记录
     */
    public SshModel resolveWorkspaceSsh(SshProjectModel project) {
        return this.resolveWorkspaceSsh(project.getWorkspaceId(), project.getSshId(), project.getMachineSshId());
    }

    /**
     * 按工作空间解析 SSH 记录
     * <p>
     * 有 {@code sshId} 时记录必须存在且属于该工作空间，否则直接拒绝（不回退到 {@code machineSshId}，避免伪造）；
     * 无 {@code sshId} 时按 {@code machineSshId} 反查已分配给该工作空间的 SSH 记录（兼容只传资产 id 的旧调用与历史数据）。
     *
     * @param workspaceId  工作空间
     * @param sshId        工作空间 SSH 记录 id
     * @param machineSshId 机器 SSH 资产 id
     * @return SSH 记录
     */
    public SshModel resolveWorkspaceSsh(String workspaceId, String sshId, String machineSshId) {
        Assert.hasText(workspaceId, I18nMessageUtil.get("i18n.ssh_does_not_exist.88d7"));
        if (StrUtil.isNotEmpty(sshId)) {
            SshModel sshModel = sshService.getByKey(sshId);
            Assert.state(sshModel != null && StrUtil.equals(sshModel.getWorkspaceId(), workspaceId),
                I18nMessageUtil.get("i18n.ssh_does_not_exist.88d7"));
            return sshModel;
        }
        SshModel sshModel = StrUtil.isEmpty(machineSshId) ? null : sshService.getByMachine(workspaceId, machineSshId);
        Assert.notNull(sshModel, I18nMessageUtil.get("i18n.ssh_does_not_exist.88d7"));
        return sshModel;
    }

    /**
     * 解析项目绑定的 SSH 资产（同时校验项目目录授权）
     *
     * @param project 项目
     * @return 资产
     */
    public MachineSshModel resolve(SshProjectModel project) {
        SshModel sshModel = this.resolveWorkspaceSsh(project);
        Assert.hasText(sshModel.getMachineSshId(), I18nMessageUtil.get("i18n.asset_ssh_not_exist.cd43"));
        MachineSshModel machine = sshService.getMachineSshModel(sshModel);
        this.assertPathAuthorized(project.getWorkspaceId(), sshModel, project.getPath());
        return machine;
    }

    /**
     * 项目路径必须在绑定 SSH 记录的授权目录内（授权条目优先，迁移未完成回退历史字段）
     *
     * @param workspaceId 工作空间
     * @param sshModel    工作空间 SSH 记录
     * @param path        项目路径
     */
    public void assertPathAuthorized(String workspaceId, SshModel sshModel, String path) {
        List<String> authorizedDirs = whitelistChannelService.sshDirs(workspaceId, sshModel.getMachineSshId(), sshModel::fileDirs);
        Assert.state(isPathAuthorized(path, authorizedDirs), I18nMessageUtil.get("i18n.ssh_unauthorized_directory.df78"));
    }

    /**
     * 路径是否位于任一授权目录内（等于或子目录）
     *
     * @param path           路径（相对路径按根目录绝对化，与文件管理展示口径一致）
     * @param authorizedDirs 授权目录
     * @return true 位于授权目录内
     */
    public static boolean isPathAuthorized(String path, List<String> authorizedDirs) {
        if (StrUtil.isBlank(path) || CollUtil.isEmpty(authorizedDirs)) {
            return false;
        }
        String rawPath = StrUtil.trim(path);
        if (!StrUtil.startWith(rawPath, StrUtil.SLASH)) {
            rawPath = StrUtil.SLASH + rawPath;
        }
        String normalizePath = WhitelistChannelMigration.normalize(WhitelistConst.ITEM_PATH, rawPath);
        if (StrUtil.isEmpty(normalizePath)) {
            // 根目录不是合法授权路径
            return false;
        }
        Path target = Paths.get(normalizePath).normalize();
        for (String dir : authorizedDirs) {
            String normalizeDir = WhitelistChannelMigration.normalize(WhitelistConst.ITEM_PATH, dir);
            if (StrUtil.isEmpty(normalizeDir)) {
                continue;
            }
            if (target.startsWith(Paths.get(normalizeDir).normalize())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 生命周期用户脚本禁止命令校验（授权条目优先，迁移未完成回退历史字段），与 SSH 终端/构建发布同规则
     *
     * @param project 项目
     * @param script  解析出的用户脚本
     */
    public void assertScriptAllowed(SshProjectModel project, String script) {
        SshModel sshModel = this.resolveWorkspaceSsh(project);
        List<String> deniedCommands = whitelistChannelService.sshDenyCommands(sshModel.getWorkspaceId(), sshModel.getMachineSshId(),
            () -> WhitelistChannelMigration.splitCommands(sshModel.getNotAllowedCommand()));
        if (CollUtil.isEmpty(deniedCommands) || StrUtil.isEmpty(script)) {
            return;
        }
        for (String line : StrUtil.split(script, StrUtil.LF)) {
            boolean allowed = SshModel.checkInputItem(deniedCommands, line);
            Assert.isTrue(allowed, I18nMessageUtil.get("i18n.ssh_project_script_forbidden_command.9c4e"));
        }
    }
}
