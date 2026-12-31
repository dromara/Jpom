/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.controller.script;

import cn.keepbx.jpom.IJsonMessage;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.TestI18nSupport;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.model.script.ScriptModel;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.pipeline.ref.PipelineReferenceFinder;
import org.dromara.jpom.service.node.NodeService;
import org.dromara.jpom.service.node.script.NodeScriptServer;
import org.dromara.jpom.service.script.ScriptExecuteLogServer;
import org.dromara.jpom.service.script.ScriptServer;
import org.dromara.jpom.service.system.WorkspaceService;
import org.dromara.jpom.service.user.TriggerUrlAssembler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 脚本模板列表/详情不得下发触发器 token（token 即免登录执行凭据）。
 * <p>
 * 报告 #16：list / list-all / get 原样返回 ScriptModel 的 triggerToken，只读成员拿到即可触发。
 * 去掉清空逻辑（或去掉模型的 @JsonIgnore）对应断言必失败。
 * </p>
 */
public class ScriptControllerTokenExposureTest {

    private static final String TOKEN = "script-trigger-token";
    private MockHttpServletRequest request;
    private ScriptServer scriptServer;
    private NodeService nodeService;
    private ScriptController controller;

    @BeforeEach
    public void setUp() {
        TestI18nSupport.init();
        request = new MockHttpServletRequest();
        request.addParameter("workspaceId", "wsA");
        scriptServer = mock(ScriptServer.class);
        nodeService = mock(NodeService.class);
        controller = new ScriptController(scriptServer,
            mock(NodeScriptServer.class),
            mock(ScriptExecuteLogServer.class),
            mock(TriggerUrlAssembler.class),
            mock(WorkspaceService.class),
            mock(PipelineReferenceFinder.class));
        ReflectionTestUtils.setField(controller, "nodeService", nodeService);
        UserModel userModel = new UserModel();
        userModel.setId("user-a");
        userModel.setSystemUser(1);
        BaseServerController.resetInfo(userModel);
    }

    @AfterEach
    public void tearDown() {
        BaseServerController.removeAll();
    }

    private ScriptModel script() {
        ScriptModel model = new ScriptModel();
        model.setId("script-1");
        model.setWorkspaceId("GLOBAL");
        model.setTriggerToken(TOKEN);
        return model;
    }

    @Test
    public void listDoesNotReturnTriggerToken() {
        PageResultDto<ScriptModel> page = new PageResultDto<>(1, 10, 1);
        page.setResult(new ArrayList<>(Collections.singletonList(script())));
        when(scriptServer.listPage(any(HttpServletRequest.class))).thenReturn(page);
        IJsonMessage<PageResultDto<ScriptModel>> message = controller.scriptList(request);
        Assertions.assertNull(message.getData().getResult().get(0).getTriggerToken(), "list 不得下发 triggerToken");
    }

    @Test
    public void listAllDoesNotReturnTriggerToken() {
        when(scriptServer.listByWorkspace(any(HttpServletRequest.class))).thenReturn(new ArrayList<>(Collections.singletonList(script())));
        IJsonMessage<List<ScriptModel>> message = controller.scriptListAll(request);
        Assertions.assertNull(message.getData().get(0).getTriggerToken(), "list-all 不得下发 triggerToken");
    }

    @Test
    public void getDoesNotReturnTriggerToken() {
        when(scriptServer.getCheckUserWorkspace(any())).thenReturn("wsA");
        when(scriptServer.getByKeyAndGlobal(eq("script-1"), any())).thenReturn(script());
        IJsonMessage<JSONObject> message = controller.get("script-1", request);
        JSONObject data = message.getData();
        Assertions.assertFalse(data.toJSONString().contains("triggerToken"), "get 不得下发 triggerToken");
        Object server = data.get("data");
        Assertions.assertTrue(server instanceof ScriptModel);
        Assertions.assertNull(((ScriptModel) server).getTriggerToken(), "get 返回的模型 token 应已清空");
    }
}
