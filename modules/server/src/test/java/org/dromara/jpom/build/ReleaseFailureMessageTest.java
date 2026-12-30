/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.build;

import cn.keepbx.jpom.model.JsonMessage;
import com.alibaba.fastjson2.JSONObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

/**
 * 发布失败原因提取：节点返回 data.msgs 要被单独抽出来，而不是把整段 JSON 丢给用户
 */
class ReleaseFailureMessageTest {

    @Test
    void extractsCauseFromJsonObject() {
        JSONObject data = new JSONObject();
        data.put("success", false);
        data.put("msgs", Arrays.asList("重启脚本已执行，但状态检测未通过"));
        JsonMessage<Object> message = new JsonMessage<>(405, "上传成功但重启失败", data);
        Assertions.assertEquals("重启脚本已执行，但状态检测未通过", ReleaseManage.releaseFailureCause(message));
    }

    @Test
    void extractsCauseFromJsonString() {
        JSONObject data = new JSONObject();
        data.put("success", false);
        data.put("msgs", Arrays.asList("重启脚本已执行，但状态检测未通过"));
        JsonMessage<Object> message = new JsonMessage<>(405, "上传成功但重启失败", data.toJSONString());
        Assertions.assertEquals("重启脚本已执行，但状态检测未通过", ReleaseManage.releaseFailureCause(message));
    }

    @Test
    void emptyWhenNoCause() {
        Assertions.assertEquals("", ReleaseManage.releaseFailureCause(new JsonMessage<>(405, "上传成功但重启失败")));
        JSONObject data = new JSONObject();
        data.put("success", true);
        Assertions.assertEquals("", ReleaseManage.releaseFailureCause(new JsonMessage<>(405, "上传成功但重启失败", data)));
    }
}
