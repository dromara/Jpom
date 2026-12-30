/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.h2db;

import cn.hutool.extra.spring.SpringUtil;
import com.alibaba.fastjson2.JSONArray;
import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.db.DbExtConfig;
import org.dromara.jpom.db.StorageServiceFactory;
import org.dromara.jpom.model.data.NodeModel;
import org.dromara.jpom.model.node.ProjectInfoCacheModel;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.node.ProjectInfoCacheService;
import org.dromara.jpom.service.system.WorkspaceService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.context.MessageSource;
import org.springframework.context.support.GenericApplicationContext;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 「同步节点项目/脚本时插件端没有拉到任何数据」必须把节点统计归零的行为级回归。
 * <p>
 * 背景：节点列表的「项目数/脚本数」读的是节点表上的统计字段（{@code NODE_INFO.jpom_project_count}），
 * 只由 {@code syncExecuteNode} 拉到数据后和插件端心跳的 workspaceStat 快照写入。
 * 用户删掉节点上最后一个项目后，同步会走到「拉取为空」分支：缓存被清空、项目列表变成「暂无数据」，
 * 但该分支此前直接 return，没有再刷新统计，于是节点列表一直显示还有 1 个项目，
 * 界面上点多少次「同步」都不会变化，重装服务端也清不掉（值落在数据库里）。
 * </p>
 * <p>
 * 断言方式：空数据分支必须调用 {@code refreshCacheStat(nodeId, 0)}。
 * 把这一行改回去（不调用）本用例即失败，构成「改回错误实现必失败」的反证。
 * </p>
 *
 * @author jpom
 */
public class NodeSyncEmptyPullStatTest {

    private static final String NODE_ID = "node-empty-pull";
    private static final String NODE_NAME = "node-empty-pull";

    @BeforeAll
    public static void initContext() {
        TestI18nSupport.init();
        DbExtConfig dbExtConfig = mock(DbExtConfig.class);
        when(dbExtConfig.getMode()).thenReturn(DbExtConfig.Mode.H2);
        StorageServiceFactory.getInstance().setMode(DbExtConfig.Mode.H2);
        MessageSource messageSource = mock(MessageSource.class);
        when(messageSource.getMessage(anyString(), Mockito.any(), Mockito.any(Locale.class)))
            .thenAnswer(invocation -> invocation.getArgument(0));
        GenericApplicationContext applicationContext = new GenericApplicationContext();
        applicationContext.getBeanFactory().registerSingleton("messageSource", messageSource);
        applicationContext.getBeanFactory().registerSingleton("dbExtConfig", dbExtConfig);
        applicationContext.refresh();
        new SpringUtil().setApplicationContext(applicationContext);
    }

    private static NodeModel node() {
        NodeModel nodeModel = new NodeModel();
        nodeModel.setId(NODE_ID);
        nodeModel.setName(NODE_NAME);
        nodeModel.setOpenStatus(1);
        nodeModel.setWorkspaceId("DEFAULT");
        return nodeModel;
    }

    /**
     * 插件端返回空列表：缓存清理后必须把统计写成 0，否则节点列表的「项目数」永远是旧值。
     */
    @Test
    public void testEmptyPullResetsNodeStat() {
        NodeService nodeService = mock(NodeService.class);
        WorkspaceService workspaceService = mock(WorkspaceService.class);
        BaseNodeService<ProjectInfoCacheModel> service =
            Mockito.spy(new ProjectInfoCacheService(nodeService, workspaceService));

        NodeModel nodeModel = node();
        // 插件端本次没有拉到任何项目
        doReturn(new JSONArray()).when(service).getLitDataArray(any(NodeModel.class));
        // 隔离数据库：缓存清理与统计写库都用桩替换，只断言「空数据分支触发了统计归零」
        doReturn(0).when(service).clearNodeCache(any(NodeModel.class));
        Mockito.doNothing().when(service).refreshCacheStat(anyString(), anyInt());

        String msg = service.syncExecuteNode(nodeModel);

        verify(service, times(1)).refreshCacheStat(eq(NODE_ID), eq(0));
        // 空数据分支仍然返回「没有拉取到任何 X」的提示，保持原有交互文案
        assertNotNull(msg, "空数据分支必须返回提示信息");
    }

}
