/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.user;

import com.alibaba.fastjson2.JSON;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.dromara.jpom.func.files.model.FileStorageModel;
import org.dromara.jpom.func.files.model.StaticFileStorageModel;
import org.dromara.jpom.model.data.BuildInfoModel;
import org.dromara.jpom.model.data.CommandModel;
import org.dromara.jpom.model.data.SshProjectModel;
import org.dromara.jpom.model.data.WorkspaceEnvVarModel;
import org.dromara.jpom.model.node.NodeScriptCacheModel;
import org.dromara.jpom.model.node.ProjectInfoCacheModel;
import org.dromara.jpom.model.script.ScriptModel;
import org.dromara.jpom.pipeline.model.PipelineInfoModel;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;

/**
 * 触发器 token 序列化契约：token 即免登录凭据，任何接口响应都不得回显。
 * <p>
 * 模型层用 Jackson（HTTP 响应）与 fastjson2（内部 JSON）双注解隐藏字段，字段本身仍保留供执行端比对；
 * 删掉任一注解，对应序列化断言必失败。管理员专用的触发记录台账（TriggerTokenLogBean）不在本约束内。
 * </p>
 */
public class TriggerTokenExposureTest {

    private static final String TOKEN = "trigger-token-should-not-leak";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    public void triggerTokenIsHiddenFromSerializedModels() throws Exception {
        for (Object model : tokenModels()) {
            String className = model.getClass().getSimpleName();
            String jackson = MAPPER.writeValueAsString(model);
            Assertions.assertFalse(jackson.contains("triggerToken"), className + " Jackson 泄露了 triggerToken: " + jackson);
            String fastjson = JSON.toJSONString(model);
            Assertions.assertFalse(fastjson.contains("triggerToken"), className + " fastjson2 泄露了 triggerToken: " + fastjson);
            Assertions.assertEquals(TOKEN, readTriggerToken(model), className + " 内部读取 token 仍应可用");
        }
    }

    private static Object readTriggerToken(Object model) throws Exception {
        Field field = model.getClass().getDeclaredField("triggerToken");
        field.setAccessible(true);
        return field.get(model);
    }

    private static List<Object> tokenModels() {
        ScriptModel script = new ScriptModel();
        script.setTriggerToken(TOKEN);
        CommandModel command = new CommandModel();
        command.setTriggerToken(TOKEN);
        BuildInfoModel build = new BuildInfoModel();
        build.setTriggerToken(TOKEN);
        SshProjectModel sshProject = new SshProjectModel();
        sshProject.setTriggerToken(TOKEN);
        PipelineInfoModel pipeline = new PipelineInfoModel();
        pipeline.setTriggerToken(TOKEN);
        WorkspaceEnvVarModel envVar = new WorkspaceEnvVarModel();
        envVar.setTriggerToken(TOKEN);
        NodeScriptCacheModel nodeScript = new NodeScriptCacheModel();
        nodeScript.setTriggerToken(TOKEN);
        ProjectInfoCacheModel project = new ProjectInfoCacheModel();
        project.setTriggerToken(TOKEN);
        FileStorageModel file = new FileStorageModel();
        file.setTriggerToken(TOKEN);
        StaticFileStorageModel staticFile = new StaticFileStorageModel();
        staticFile.setTriggerToken(TOKEN);
        return Arrays.asList(script, command, build, sshProject, pipeline, envVar, nodeScript, project, file, staticFile);
    }
}
