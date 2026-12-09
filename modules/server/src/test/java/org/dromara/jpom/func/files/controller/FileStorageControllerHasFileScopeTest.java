/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.files.controller;

import cn.keepbx.jpom.IJsonMessage;
import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.common.ServerConst;
import org.dromara.jpom.controller.outgiving.OutGivingWhitelistService;
import org.dromara.jpom.func.files.model.FileStorageModel;
import org.dromara.jpom.func.files.service.FileStorageService;
import org.dromara.jpom.service.user.TriggerUrlAssembler;
import org.dromara.jpom.system.ServerConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * 文件中心 has-file 的工作空间隔离
 * <p>
 * 文件中心按 md5 内容寻址，同一内容在全系统只有一条记录。查询当前工作空间（含 GLOBAL）之外的记录时，
 * 只能返回「已存在」标记，不能返回归属工作空间、名称、路径、描述或触发器 token；
 * 本工作空间与 GLOBAL 的记录则保留完整元数据，但不再下发触发器 token。
 * </p>
 * <p>
 * 反证：把实现改回不带请求信息的 {@code getByKey(fileSumMd5)}，跨空间用例拿到的将是 null（mock 只对
 * {@code getByKey(md5, request)} 打桩）或直接命中被禁止的单参调用，用例即失败。
 * </p>
 *
 * @author jpom
 */
public class FileStorageControllerHasFileScopeTest {

    private static final String FILE_MD5 = "0123456789abcdef0123456789abcdef";

    private MockHttpServletRequest request;
    private FileStorageService fileStorageService;
    private FileStorageController controller;

    @BeforeEach
    public void setUp() {
        TestI18nSupport.init();
        request = new MockHttpServletRequest();
        fileStorageService = mock(FileStorageService.class);
        controller = new FileStorageController(mock(ServerConfig.class), fileStorageService,
            mock(OutGivingWhitelistService.class), mock(TriggerUrlAssembler.class));
    }

    /**
     * 其他工作空间的文件：只回重复标记，任何元数据都不下发
     */
    @Test
    public void testForeignFileOnlyDuplicateFlag() {
        FileStorageModel marker = new FileStorageModel();
        marker.setId(FILE_MD5);
        marker.setDuplicated(true);
        when(fileStorageService.getByKey(FILE_MD5, request)).thenReturn(null);
        when(fileStorageService.getDuplicateMarker(FILE_MD5)).thenReturn(marker);

        IJsonMessage<FileStorageModel> result = controller.hasFile(FILE_MD5, request);
        FileStorageModel data = result.getData();
        assertNotNull(data);
        assertEquals(FILE_MD5, data.getId());
        assertEquals(Boolean.TRUE, data.getDuplicated());
        assertNull(data.getName());
        assertNull(data.getPath());
        assertNull(data.getWorkspaceId());
        assertNull(data.getDescription());
        assertNull(data.getTriggerToken());
        verify(fileStorageService).getByKey(FILE_MD5, request);
        // 不允许回退到不带工作空间条件的查询
        verify(fileStorageService, never()).getByKey(FILE_MD5);
    }

    /**
     * 本工作空间的文件：元数据保留，触发器 token 置空
     */
    @Test
    public void testOwnFileTokenStripped() {
        FileStorageModel own = new FileStorageModel();
        own.setId(FILE_MD5);
        own.setName("demo.jar");
        own.setPath("/20261208/" + FILE_MD5 + ".jar");
        own.setWorkspaceId("workspace-a");
        own.setTriggerToken("trigger-token-a");
        when(fileStorageService.getByKey(FILE_MD5, request)).thenReturn(own);

        FileStorageModel data = controller.hasFile(FILE_MD5, request).getData();
        assertNotNull(data);
        assertEquals("demo.jar", data.getName());
        assertEquals("/20261208/" + FILE_MD5 + ".jar", data.getPath());
        assertNull(data.getTriggerToken());
        assertNull(data.getDuplicated());
        verify(fileStorageService, never()).getDuplicateMarker(anyString());
        verify(fileStorageService, never()).getByKey(FILE_MD5);
    }

    /**
     * GLOBAL 文件按既有语义对所有工作空间可见（工作空间条件由 service 层的「当前空间 + GLOBAL」保证）
     */
    @Test
    public void testGlobalFileVisible() {
        FileStorageModel global = new FileStorageModel();
        global.setId(FILE_MD5);
        global.setName("shared.zip");
        global.setWorkspaceId(ServerConst.WORKSPACE_GLOBAL);
        global.setTriggerToken("trigger-token-global");
        when(fileStorageService.getByKey(FILE_MD5, request)).thenReturn(global);

        FileStorageModel data = controller.hasFile(FILE_MD5, request).getData();
        assertNotNull(data);
        assertEquals("shared.zip", data.getName());
        assertEquals(ServerConst.WORKSPACE_GLOBAL, data.getWorkspaceId());
        assertNull(data.getTriggerToken());
        verify(fileStorageService, never()).getDuplicateMarker(anyString());
    }

    /**
     * 系统内不存在该内容：返回 null，前端按「可上传」继续
     */
    @Test
    public void testUnknownFileReturnsNull() {
        when(fileStorageService.getByKey(FILE_MD5, request)).thenReturn(null);
        when(fileStorageService.getDuplicateMarker(FILE_MD5)).thenReturn(null);

        FileStorageModel data = controller.hasFile(FILE_MD5, request).getData();
        assertNull(data);
        verify(fileStorageService).getByKey(FILE_MD5, request);
        verify(fileStorageService).getDuplicateMarker(FILE_MD5);
        verify(fileStorageService, never()).getByKey(FILE_MD5);
    }
}
