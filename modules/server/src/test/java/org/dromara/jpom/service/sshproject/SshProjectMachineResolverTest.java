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

import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.func.assets.model.MachineSshModel;
import org.dromara.jpom.func.assets.server.MachineSshServer;
import org.dromara.jpom.func.whitelist.service.WhitelistChannelService;
import org.dromara.jpom.model.data.SshModel;
import org.dromara.jpom.model.data.SshProjectModel;
import org.dromara.jpom.service.node.ssh.SshService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

/**
 * SSH 项目绑定解析：跨工作空间归属、目录授权、禁止命令校验
 * <p>
 * 锁住三件事：① SSH 记录必须属于项目所在工作空间；② 只传 machineSshId 时要求资产已分配给该工作空间；
 * ③ 项目路径必须位于授权目录内、生命周期脚本不能命中禁止命令。
 */
class SshProjectMachineResolverTest {

    private SshProjectMachineResolver resolver;
    private SshService sshService;
    private MachineSshServer machineSshServer;
    private WhitelistChannelService whitelistChannelService;

    @BeforeEach
    void setUp() {
        TestI18nSupport.init();
        this.sshService = Mockito.mock(SshService.class);
        this.machineSshServer = Mockito.mock(MachineSshServer.class);
        this.whitelistChannelService = Mockito.mock(WhitelistChannelService.class);
        this.resolver = new SshProjectMachineResolver(this.sshService, this.machineSshServer, this.whitelistChannelService);
    }

    private SshProjectModel project(String workspaceId, String sshId, String machineSshId, String path) {
        SshProjectModel model = new SshProjectModel();
        model.setWorkspaceId(workspaceId);
        model.setSshId(sshId);
        model.setMachineSshId(machineSshId);
        model.setPath(path);
        return model;
    }

    private SshModel workspaceSsh(String id, String workspaceId, String machineSshId) {
        SshModel model = new SshModel(id);
        model.setWorkspaceId(workspaceId);
        model.setMachineSshId(machineSshId);
        return model;
    }

    @Test
    void sshRecordOfOtherWorkspaceIsRejected() {
        Mockito.when(this.sshService.getByKey("ssh-other")).thenReturn(this.workspaceSsh("ssh-other", "WS-B", "machine-x"));
        SshProjectModel project = this.project("WS-A", "ssh-other", null, "/opt/app");
        assertThrows(IllegalStateException.class, () -> this.resolver.resolveWorkspaceSsh(project));
    }

    @Test
    void sshRecordNoLongerExistsIsRejected() {
        Mockito.when(this.sshService.getByKey("ssh-missing")).thenReturn(null);
        SshProjectModel project = this.project("WS-A", "ssh-missing", null, "/opt/app");
        assertThrows(IllegalStateException.class, () -> this.resolver.resolveWorkspaceSsh(project));
    }

    @Test
    void machineAssetNotAssignedToWorkspaceIsRejected() {
        Mockito.when(this.sshService.getByMachine("WS-A", "machine-x")).thenReturn(null);
        SshProjectModel project = this.project("WS-A", null, "machine-x", "/opt/app");
        assertThrows(IllegalArgumentException.class, () -> this.resolver.resolveWorkspaceSsh(project));
    }

    @Test
    void machineAssetAssignedToWorkspaceIsAccepted() {
        SshModel ssh = this.workspaceSsh("ssh-1", "WS-A", "machine-1");
        Mockito.when(this.sshService.getByMachine("WS-A", "machine-1")).thenReturn(ssh);
        SshProjectModel project = this.project("WS-A", null, "machine-1", "/opt/app");
        assertSame(ssh, this.resolver.resolveWorkspaceSsh(project));
    }

    @Test
    void resolveChecksPathContainedInAuthorizedDirs() {
        SshModel ssh = this.workspaceSsh("ssh-1", "WS-A", "machine-1");
        Mockito.when(this.sshService.getByKey("ssh-1")).thenReturn(ssh);
        MachineSshModel machine = new MachineSshModel();
        machine.setId("machine-1");
        Mockito.when(this.sshService.getMachineSshModel(ssh)).thenReturn(machine);
        Mockito.when(this.whitelistChannelService.sshDirs(eq("WS-A"), eq("machine-1"), any()))
            .thenReturn(Collections.singletonList("/opt/app"));

        assertThrows(IllegalStateException.class, () -> this.resolver.resolve(this.project("WS-A", "ssh-1", null, "/")));
        assertThrows(IllegalStateException.class, () -> this.resolver.resolve(this.project("WS-A", "ssh-1", null, "/opt/app2")));
        assertSame(machine, this.resolver.resolve(this.project("WS-A", "ssh-1", null, "/opt/app")));
        assertSame(machine, this.resolver.resolve(this.project("WS-A", "ssh-1", null, "/opt/app/sub")));
    }

    @Test
    void isPathAuthorizedMatchesOnlyContainedPaths() {
        assertTrue(SshProjectMachineResolver.isPathAuthorized("/opt/app", Arrays.asList("/opt/app")));
        assertTrue(SshProjectMachineResolver.isPathAuthorized("/opt/app/sub", Arrays.asList("/opt")));
        assertTrue(SshProjectMachineResolver.isPathAuthorized("opt/app", Arrays.asList("/opt")));
        assertFalse(SshProjectMachineResolver.isPathAuthorized("/opt/app2", Arrays.asList("/opt/app")));
        assertFalse(SshProjectMachineResolver.isPathAuthorized("/", Arrays.asList("/opt")));
        assertFalse(SshProjectMachineResolver.isPathAuthorized("/opt/../etc", Arrays.asList("/opt")));
        assertFalse(SshProjectMachineResolver.isPathAuthorized("/opt/app", Collections.emptyList()));
        assertFalse(SshProjectMachineResolver.isPathAuthorized("", Arrays.asList("/opt")));
    }

    @Test
    void scriptWithDeniedCommandIsRejected() {
        SshModel ssh = this.workspaceSsh("ssh-1", "WS-A", "machine-1");
        Mockito.when(this.sshService.getByKey("ssh-1")).thenReturn(ssh);
        Mockito.when(this.whitelistChannelService.sshDenyCommands(eq("WS-A"), eq("machine-1"), any()))
            .thenReturn(Collections.singletonList("rm"));
        SshProjectModel project = this.project("WS-A", "ssh-1", null, "/opt/app");
        assertThrows(IllegalArgumentException.class, () -> this.resolver.assertScriptAllowed(project, "echo start\nrm -rf /tmp/x\n"));
        assertDoesNotThrow(() -> this.resolver.assertScriptAllowed(project, "echo start\njava -jar app.jar\n"));
    }
}
