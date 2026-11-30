/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You may use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.engine;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 从「源运行的阶段结果」找回各构建阶段产物目录（重新发布的产物来源）
 * <p>
 * 重新发布不重新构建，因此必须知道源运行每个构建阶段落在哪个目录。判定口径：
 * 阶段结果存在、状态为 SUCCESS、且目录里真的有文件——三者缺一就不算可用产物，
 * 否则会出现「界面说重新发布成功、实际发了个空包」。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public final class PipelineArtifactResolver {

    private PipelineArtifactResolver() {
    }

    /**
     * 解析可复用产物
     *
     * @param store            产物收口点
     * @param pipelineId       源运行所属流水线
     * @param runNumber        源运行号
     * @param stagesResultJson 源运行阶段结果 JSON（可为空）
     * @return 阶段 id → 产物目录（只含可用项，永不为 null）
     */
    public static Map<String, File> resolve(PipelineArtifactStore store, String pipelineId, int runNumber,
                                            String stagesResultJson) {
        Map<String, File> map = new LinkedHashMap<>();
        if (store == null || StrUtil.isBlank(stagesResultJson)) {
            return map;
        }
        JSONArray array;
        try {
            array = JSON.parseArray(stagesResultJson);
        } catch (Exception e) {
            return map;
        }
        if (array == null) {
            return map;
        }
        for (int i = 0; i < array.size(); i++) {
            JSONObject stage = array.getJSONObject(i);
            if (stage == null) {
                continue;
            }
            String stageId = stage.getString("stageId");
            if (StrUtil.isBlank(stageId) || !"SUCCESS".equalsIgnoreCase(stage.getString("status"))) {
                continue;
            }
            File dir = FileUtil.file(store.runDir(pipelineId, runNumber), stageId);
            if (FileUtil.isDirectory(dir) && FileUtil.isNotEmpty(dir)) {
                map.put(stageId, dir);
            }
        }
        return map;
    }
}
