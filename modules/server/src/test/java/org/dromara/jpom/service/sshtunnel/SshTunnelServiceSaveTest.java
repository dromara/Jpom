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

import cn.hutool.extra.spring.SpringUtil;
import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.db.DbExtConfig;
import org.dromara.jpom.model.data.SshModel;
import org.dromara.jpom.model.data.SshTunnelModel;
import org.dromara.jpom.service.connect.ConnectFailureGuard;
import org.dromara.jpom.service.node.ssh.SshService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.context.support.GenericApplicationContext;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;

/**
 * 隧道保存的归属与冲突校验
 * <p>
 * 锁住三件事：① 前端传的 machineSshId 一律被服务端按 sshId 覆盖（防越权绑定他人资产）；
 * ② 别的工作空间的 SSH 记录不能被绑定；③ 端口冲突在保存时就被拒绝。
 *
 * @author bwcx_jzy
 * @since 2026/11/30
 */
class SshTunnelServiceSaveTest {

    private SshTunnelManager tunnelManager;
    private SshService sshService;
    private SshTunnelService service;
    private HttpServletRequest request;

    @BeforeEach
    void setUp() {
        TestI18nSupport.init();
        // BaseDbCommonService 构造期会取 DbExtConfig  Bean：这里补一个 mock，避免为了纯逻辑测试起 Spring 上下文
        GenericApplicationContext context = (GenericApplicationContext) SpringUtil.getApplicationContext();
        if (!context.getBeanFactory().containsSingleton("dbExtConfig")) {
            DbExtConfig dbExtConfig = Mockito.mock(DbExtConfig.class);
            Mockito.when(dbExtConfig.getMode()).thenReturn(DbExtConfig.Mode.H2);
            context.getBeanFactory().registerSingleton("dbExtConfig", dbExtConfig);
        }
        this.tunnelManager = Mockito.mock(SshTunnelManager.class);
        this.sshService = Mockito.mock(SshService.class);
        this.request = Mockito.mock(HttpServletRequest.class);
        this.service = Mockito.spy(new SshTunnelService(this.tunnelManager, this.sshService, Mockito.mock(ConnectFailureGuard.class)));
        Mockito.doReturn("WS-A").when(this.service).getCheckUserWorkspace(this.request);
        Mockito.doReturn(1).when(this.service).insert(Mockito.any(SshTunnelModel.class));
        Mockito.doReturn(Collections.emptyList()).when(this.service).listByBean(Mockito.any(SshTunnelModel.class), Mockito.eq(false));
    }

    private SshTunnelModel newModel() {
        SshTunnelModel model = new SshTunnelModel();
        model.setName("db");
        model.setSshId("ssh-1");
        model.setType("LOCAL");
        model.setListenPort(15432);
        model.setTargetHost("db.internal");
        model.setTargetPort(5432);
        return model;
    }

    @Test
    void machineSshIdIsResolvedByServer() {
        SshModel sshModel = new SshModel("ssh-1");
        sshModel.setMachineSshId("machine-1");
        Mockito.doReturn(sshModel).when(this.sshService).getByKey(Mockito.eq("ssh-1"), Mockito.any(HttpServletRequest.class));

        SshTunnelModel model = this.newModel();
        model.setMachineSshId("MACHINE-FROM-CLIENT");
        this.service.saveItem(model, this.request);

        ArgumentCaptor<SshTunnelModel> captor = ArgumentCaptor.forClass(SshTunnelModel.class);
        Mockito.verify(this.service).insert(captor.capture());
        Assertions.assertEquals("machine-1", captor.getValue().getMachineSshId());
        Assertions.assertEquals("127.0.0.1", captor.getValue().getListenAddress());
    }

    @Test
    void sshRecordOutsideWorkspaceIsRejected() {
        Mockito.doReturn(null).when(this.sshService).getByKey(Mockito.eq("ssh-2"), Mockito.any(HttpServletRequest.class));
        SshTunnelModel model = this.newModel();
        model.setSshId("ssh-2");
        Assertions.assertThrows(IllegalArgumentException.class, () -> this.service.saveItem(model, this.request));
        Mockito.verify(this.service, Mockito.never()).insert(Mockito.any(SshTunnelModel.class));
    }

    @Test
    void wildcardListenAddressIsRejectedOnSave() {
        SshTunnelModel model = this.newModel();
        model.setType("DYNAMIC");
        model.setListenAddress("0.0.0.0");
        Assertions.assertThrows(IllegalArgumentException.class, () -> this.service.saveItem(model, this.request));
        Mockito.verify(this.service, Mockito.never()).insert(Mockito.any(SshTunnelModel.class));
    }

    @Test
    void listenPortConflictIsRejected() {
        SshModel sshModel = new SshModel("ssh-1");
        sshModel.setMachineSshId("machine-1");
        Mockito.doReturn(sshModel).when(this.sshService).getByKey(Mockito.eq("ssh-1"), Mockito.any(HttpServletRequest.class));
        SshTunnelModel exists = new SshTunnelModel("t-other");
        exists.setName("existing-tunnel");
        Mockito.doReturn(Collections.singletonList(exists))
            .when(this.service).listByBean(Mockito.any(SshTunnelModel.class), Mockito.eq(false));

        SshTunnelModel model = this.newModel();
        Assertions.assertThrows(IllegalStateException.class, () -> this.service.saveItem(model, this.request));
        // 冲突必须在保存阶段拦下，不能等到启动时才由端口绑定失败暴露
        Mockito.verify(this.service, Mockito.never()).insert(Mockito.any(SshTunnelModel.class));
    }

    @Test
    void sameTunnelIsNotItsOwnConflict() {
        SshModel sshModel = new SshModel("ssh-1");
        sshModel.setMachineSshId("machine-1");
        Mockito.doReturn(sshModel).when(this.sshService).getByKey(Mockito.eq("ssh-1"), Mockito.any(HttpServletRequest.class));
        SshTunnelModel self = new SshTunnelModel("t-1");
        self.setName("db");
        Mockito.doReturn(Collections.singletonList(self))
            .when(this.service).listByBean(Mockito.any(SshTunnelModel.class), Mockito.eq(false));
        SshTunnelModel old = new SshTunnelModel("t-1");
        Mockito.doReturn(old).when(this.service).getByKey(Mockito.eq("t-1"), Mockito.any(HttpServletRequest.class));
        Mockito.doReturn(false).when(this.tunnelManager).isRunning("t-1");
        Mockito.doReturn(1).when(this.service).updateById(Mockito.any(SshTunnelModel.class), Mockito.any(HttpServletRequest.class));

        SshTunnelModel model = this.newModel();
        model.setId("t-1");
        this.service.saveItem(model, this.request);
        Mockito.verify(this.service).updateById(Mockito.any(SshTunnelModel.class), Mockito.any(HttpServletRequest.class));
    }

    @Test
    void runningTunnelCannotBeEdited() {
        SshModel sshModel = new SshModel("ssh-1");
        sshModel.setMachineSshId("machine-1");
        Mockito.doReturn(sshModel).when(this.sshService).getByKey(Mockito.eq("ssh-1"), Mockito.any(HttpServletRequest.class));
        Mockito.doReturn(new SshTunnelModel("t-1"))
            .when(this.service).getByKey(Mockito.eq("t-1"), Mockito.any(HttpServletRequest.class));
        Mockito.doReturn(true).when(this.tunnelManager).isRunning("t-1");

        SshTunnelModel model = this.newModel();
        model.setId("t-1");
        Assertions.assertThrows(IllegalStateException.class, () -> this.service.saveItem(model, this.request));
    }
}
