/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service;

import cn.keepbx.jpom.model.BaseIdModel;
import org.dromara.jpom.func.files.service.FileStorageService;
import org.dromara.jpom.func.files.service.StaticFileStorageService;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.service.system.WorkspaceEnvVarService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/**
 * 触发器权限契约
 * <p>
 * 触发器地址是不需要登录的调用入口（token 即凭据），所以「谁有权造出这个地址」必须与「谁有权执行」一致：
 * 默认要求 EXECUTE；只读写数据的三个功能显式声明 NULL。删掉这三个 override 就等于悄悄放开权限，用返回值守住。
 * </p>
 */
public class TriggerTokenPermissionContractTest {

    /**
     * 默认实现必须是 EXECUTE（新增触发器默认收进执行权限，不能默认放行）
     */
    @Test
    public void defaultIssueMethodIsExecute() {
        Assertions.assertEquals(MethodFeature.EXECUTE, new DefaultMethodToken().triggerIssueMethod());
    }

    /**
     * 只读写数据的类型必须真实返回 NULL（只断言方法存在时，把 override 改回 EXECUTE 仍能通过）
     */
    @Test
    public void dataOnlyServicesReturnNull() {
        Assertions.assertEquals(MethodFeature.NULL,
            Mockito.mock(FileStorageService.class, Mockito.CALLS_REAL_METHODS).triggerIssueMethod());
        Assertions.assertEquals(MethodFeature.NULL,
            Mockito.mock(StaticFileStorageService.class, Mockito.CALLS_REAL_METHODS).triggerIssueMethod());
        Assertions.assertEquals(MethodFeature.NULL,
            Mockito.mock(WorkspaceEnvVarService.class, Mockito.CALLS_REAL_METHODS).triggerIssueMethod());
    }

    private static final class DefaultMethodToken implements ITriggerToken {
        @Override
        public String typeName() {
            return "TEST";
        }

        @Override
        public String getDataDesc() {
            return "test";
        }

        @Override
        public boolean exists(String dataId) {
            return false;
        }

        @Override
        public BaseIdModel getByKey(String keyValue) {
            return null;
        }
    }
}
