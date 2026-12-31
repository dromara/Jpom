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

import cn.hutool.extra.spring.SpringUtil;
import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.db.DbExtConfig;
import org.dromara.jpom.func.assets.model.MachineSshModel;
import org.dromara.jpom.func.assets.server.MachineSshServer;
import org.dromara.jpom.func.whitelist.service.WhitelistChannelService;
import org.dromara.jpom.model.data.SshModel;
import org.dromara.jpom.model.data.SshProjectModel;
import org.dromara.jpom.service.connect.ConnectFailureGuard;
import org.dromara.jpom.service.dblog.BuildInfoService;
import org.dromara.jpom.service.node.ssh.SshService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.context.support.GenericApplicationContext;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;

/**
 * SSH 项目保存的归属与目录授权校验
 * <p>
 * 锁住四件事：① 客户端传的 machineSshId 一律被服务端按工作空间 SSH 记录覆盖；
 * ② 他人工作空间的 sshId / machineSshId 不能被绑定；③ 只传 machineSshId 时要求资产已分配给当前工作空间；
 * ④ 项目路径必须位于绑定 SSH 记录的授权目录内。
 */
class SshProjectServiceSaveTest {

    private SshProjectService service;
    private HttpServletRequest request;
    private SshService sshService;
    private MachineSshServer machineSshServer;
    private WhitelistChannelService whitelistChannelService;

    @BeforeEach
    void setUp() {
        TestI18nSupport.init();
        GenericApplicationContext context = (GenericApplicationContext) SpringUtil.getApplicationContext();
        if (!context.getBeanFactory().containsSingleton("dbExtConfig")) {
            DbExtConfig dbExtConfig = Mockito.mock(DbExtConfig.class);
            Mockito.when(dbExtConfig.getMode()).thenReturn(DbExtConfig.Mode.H2);
            context.getBeanFactory().registerSingleton("dbExtConfig", dbExtConfig);
        }
        this.sshService = Mockito.mock(SshService.class);
        this.machineSshServer = Mockito.mock(MachineSshServer.class);
        this.whitelistChannelService = Mockito.mock(WhitelistChannelService.class);
        SshProjectMachineResolver resolver = new SshProjectMachineResolver(this.sshService, this.machineSshServer, this.whitelistChannelService);
        this.request = Mockito.mock(HttpServletRequest.class);
        this.service = Mockito.spy(new SshProjectService(
            Mockito.mock(SshProjectExecutor.class),
            Mockito.mock(SshProjectExecLogService.class),
            Mockito.mock(BuildInfoService.class),
            this.machineSshServer,
            this.sshService,
            Mockito.mock(ConnectFailureGuard.class),
            resolver));
        Mockito.doReturn("WS-A").when(this.service).getCheckUserWorkspace(this.request);
        Mockito.doReturn(1).when(this.service).insert(Mockito.any(SshProjectModel.class));
    }

    private SshProjectModel newModel(String sshId, String machineSshId, String path) {
        SshProjectModel model = new SshProjectModel();
        model.setName("demo");
        model.setSshId(sshId);
        model.setMachineSshId(machineSshId);
        model.setPath(path);
        model.setDslContent("run:\n  start:\n    script: echo 1\n");
        return model;
    }

    private SshModel workspaceSsh(String id, String workspaceId, String machineSshId) {
        SshModel model = new SshModel(id);
        model.setWorkspaceId(workspaceId);
        model.setMachineSshId(machineSshId);
        return model;
    }

    private void givenWorkspaceSsh(String sshId, String machineId) {
        Mockito.when(this.sshService.getByKey(sshId)).thenReturn(this.workspaceSsh(sshId, "WS-A", machineId));
        MachineSshModel machine = new MachineSshModel();
        machine.setId(machineId);
        Mockito.when(this.machineSshServer.getByKey(machineId)).thenReturn(machine);
        Mockito.when(this.whitelistChannelService.sshDirs(Mockito.eq("WS-A"), Mockito.eq(machineId), Mockito.any()))
            .thenReturn(Collections.singletonList("/opt"));
    }

    @Test
    void forgedMachineSshIdIsReplacedByWorkspaceSsh() {
        this.givenWorkspaceSsh("ssh-1", "machine-1");
        SshProjectModel model = this.newModel("ssh-1", "victim-machine", "/opt/app");
        this.service.saveItem(model, this.request);
        Mockito.verify(this.service).insert(model);
        Assertions.assertEquals("machine-1", model.getMachineSshId());
        Assertions.assertEquals("ssh-1", model.getSshId());
    }

    @Test
    void sshRecordInOtherWorkspaceIsRejected() {
        Mockito.when(this.sshService.getByKey("ssh-x")).thenReturn(this.workspaceSsh("ssh-x", "WS-B", "machine-x"));
        SshProjectModel model = this.newModel("ssh-x", null, "/opt/app");
        Assertions.assertThrows(IllegalStateException.class, () -> this.service.saveItem(model, this.request));
        Mockito.verify(this.service, Mockito.never()).insert(Mockito.any(SshProjectModel.class));
    }

    @Test
    void machineSshIdOfOtherWorkspaceIsRejected() {
        Mockito.when(this.sshService.getByMachine("WS-A", "victim-machine")).thenReturn(null);
        SshProjectModel model = this.newModel(null, "victim-machine", "/opt/app");
        Assertions.assertThrows(IllegalArgumentException.class, () -> this.service.saveItem(model, this.request));
        Mockito.verify(this.service, Mockito.never()).insert(Mockito.any(SshProjectModel.class));
    }

    @Test
    void machineSshIdAssignedToWorkspaceIsAccepted() {
        Mockito.when(this.sshService.getByMachine("WS-A", "machine-1")).thenReturn(this.workspaceSsh("ssh-1", "WS-A", "machine-1"));
        MachineSshModel machine = new MachineSshModel();
        machine.setId("machine-1");
        Mockito.when(this.machineSshServer.getByKey("machine-1")).thenReturn(machine);
        Mockito.when(this.whitelistChannelService.sshDirs(Mockito.eq("WS-A"), Mockito.eq("machine-1"), Mockito.any()))
            .thenReturn(Collections.singletonList("/opt"));
        SshProjectModel model = this.newModel(null, "machine-1", "/opt/app");
        this.service.saveItem(model, this.request);
        Mockito.verify(this.service).insert(model);
        Assertions.assertEquals("ssh-1", model.getSshId());
        Assertions.assertEquals("machine-1", model.getMachineSshId());
    }

    @Test
    void pathOutsideAuthorizedDirIsRejected() {
        this.givenWorkspaceSsh("ssh-1", "machine-1");
        SshProjectModel model = this.newModel("ssh-1", null, "/");
        Assertions.assertThrows(IllegalStateException.class, () -> this.service.saveItem(model, this.request));
        Mockito.verify(this.service, Mockito.never()).insert(Mockito.any(SshProjectModel.class));
    }

    @Test
    void workspaceIdIsForcedToRequestWorkspace() {
        this.givenWorkspaceSsh("ssh-1", "machine-1");
        SshProjectModel model = this.newModel("ssh-1", null, "/opt/app");
        model.setWorkspaceId("WS-B");
        this.service.saveItem(model, this.request);
        Mockito.verify(this.service).insert(model);
        Assertions.assertEquals("WS-A", model.getWorkspaceId());
    }

    @Test
    void pathInsideAuthorizedDirIsAccepted() {
        this.givenWorkspaceSsh("ssh-1", "machine-1");
        SshProjectModel model = this.newModel("ssh-1", null, "/opt/app");
        this.service.saveItem(model, this.request);
        Mockito.verify(this.service).insert(model);
    }
}
