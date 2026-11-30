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

import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.model.enums.BuildBuildNodeState;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * 构建节点事件会话：exit 帧与断流对账的终态语义。
 * <p>
 * 背景（2026-11-28 群反馈）：节点构建在日志洪峰下丢了 exit 帧，服务端只能等 30 分钟阶段超时；
 * 断流看门狗用 /build/status 对账注入终态，因此「注入终态」必须与「收到 exit 帧」等价，
 * 且重复触发（重连补发、看门狗重复轮询）不得覆盖已有终态。
 * </p>
 *
 * @author jpom
 * @since 2026/11/28
 */
public class RemoteBuildSessionTest {

    @Test
    public void exitFrameRecordsTerminalAndSeq() {
        RemoteBuildSession session = new RemoteBuildSession();
        session.accept(frame(1, "stage", "pull"));
        JSONObject exit = frame(2, "exit", null);
        exit.put("code", 0);
        exit.put("state", BuildBuildNodeState.SUCCESS);
        session.accept(exit);
        // 重连补发的重复帧不能改变终态
        session.accept(exit);
        Assertions.assertTrue(session.isExited());
        Assertions.assertEquals(BuildBuildNodeState.SUCCESS, session.getState());
        Assertions.assertEquals(0, session.getExitCode());
        Assertions.assertEquals(2, session.getLastSeq());
    }

    @Test
    public void applyTerminalReconcilesMissingExitFrame() {
        RemoteBuildSession session = new RemoteBuildSession();
        session.accept(frame(5, "log", null));
        Assertions.assertFalse(session.isExited());
        Assertions.assertTrue(session.applyTerminal(BuildBuildNodeState.SUCCESS, 0, null));
        Assertions.assertDoesNotThrow(() -> session.awaitExit(100));
        Assertions.assertEquals(BuildBuildNodeState.SUCCESS, session.getState());
        Assertions.assertEquals(0, session.getExitCode());
        Assertions.assertEquals(5, session.getLastSeq(), "对账不应改动 seq 水位");
        // 看门狗重复触发不再覆盖已注入的终态
        Assertions.assertFalse(session.applyTerminal(BuildBuildNodeState.FAILED, 1, "boom"));
        Assertions.assertEquals(BuildBuildNodeState.SUCCESS, session.getState());
    }

    @Test
    public void exitFrameWinsOverLaterReconcile() {
        RemoteBuildSession session = new RemoteBuildSession();
        JSONObject exit = frame(9, "exit", null);
        exit.put("code", 1);
        exit.put("state", BuildBuildNodeState.FAILED);
        exit.put("message", "script failed");
        session.accept(exit);
        Assertions.assertFalse(session.applyTerminal(BuildBuildNodeState.SUCCESS, 0, null));
        Assertions.assertEquals(BuildBuildNodeState.FAILED, session.getState());
        Assertions.assertEquals(1, session.getExitCode());
        Assertions.assertEquals("script failed", session.getExitMessage());
    }

    private static JSONObject frame(int seq, String type, String stage) {
        JSONObject json = new JSONObject();
        json.put("seq", seq);
        json.put("type", type);
        if (stage != null) {
            json.put("stage", stage);
        }
        return json;
    }
}
