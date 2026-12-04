/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.service;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.build.BuildExecuteService;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.build.version.BuildVersionService;
import org.dromara.jpom.model.data.BuildInfoModel;
import org.dromara.jpom.model.log.BuildHistoryLog;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.pipeline.model.PipelineInfoModel;
import org.dromara.jpom.pipeline.model.PipelineRunModel;
import org.dromara.jpom.pipeline.model.PipelineStageDef;
import org.dromara.jpom.pipeline.model.PipelineStageType;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 流水线复用「在线构建」的版本快照能力（查询 / 快速回滚）
 * <p>
 * 版本快照是按「构建数据 id + 构建编号」落库的；流水线发布时把流水线 id 当构建 id、运行号当构建编号
 * （见 {@code ReleaseManageInvoker}），因此这里合成一个 {@link BuildHistoryLog} 键即可复用
 * {@link BuildVersionService} 与 {@link BuildExecuteService#quickRollback}，不重写版本逻辑。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
@Service
public class PipelineVersionFacade {

    private final BuildVersionService buildVersionService;
    private final BuildExecuteService buildExecuteService;

    public PipelineVersionFacade(BuildVersionService buildVersionService, BuildExecuteService buildExecuteService) {
        this.buildVersionService = buildVersionService;
        this.buildExecuteService = buildExecuteService;
    }

    /**
     * 查询某次运行在各节点/目标上的版本快照
     *
     * @param item 流水线配置
     * @param run  运行记录
     * @return 版本信息（与在线构建同一份结构）
     */
    public JSONObject versions(PipelineInfoModel item, PipelineRunModel run) {
        BuildHistoryLog log = this.synthetic(item, run);
        if (log == null) {
            return BuildVersionService.unsupportedSnapshotPayload();
        }
        return this.buildVersionService.listByLog(log);
    }

    /**
     * 快速回滚到某次运行的版本（不重新传输产物）
     *
     * @param item      流水线配置
     * @param run       运行记录
     * @param user      操作人
     * @param restart   是否重启项目
     * @param versionId 指定版本（SSH 项目可选）
     * @param projectId 指定项目（SSH 项目多选发布时定位）
     * @return 新的构建编号
     */
    public int rollback(PipelineInfoModel item, PipelineRunModel run, UserModel user, boolean restart,
                        String versionId, String projectId) {
        BuildHistoryLog log = this.synthetic(item, run);
        if (log == null) {
            throw new IllegalArgumentException(I18nMessageUtil.get("i18n.build_version_snapshot_unsupported.6e3a"));
        }
        BuildInfoModel buildInfoModel = new BuildInfoModel();
        buildInfoModel.setId(item.getId());
        buildInfoModel.setName(item.getName());
        buildInfoModel.setWorkspaceId(item.getWorkspaceId());
        return this.buildExecuteService.quickRollback(log, buildInfoModel, user, restart, versionId, projectId);
    }

    /**
     * 合成构建历史键（取第一个「支持版本快照」的发布目标；没有则返回 null）
     */
    BuildHistoryLog synthetic(PipelineInfoModel item, PipelineRunModel run) {
        Map<String, Object> target = this.firstSnapshotTarget(item);
        if (target == null) {
            return null;
        }
        Object method = target.get("method");
        int releaseMethod = method == null ? 0 : Integer.parseInt(String.valueOf(method));
        Object extra = target.get("extra");
        BuildHistoryLog log = new BuildHistoryLog();
        log.setBuildDataId(item.getId());
        log.setBuildNumberId(run.getRunNumber());
        log.setBuildName(item.getName() + " #" + run.getRunNumber());
        log.setWorkspaceId(item.getWorkspaceId());
        log.setReleaseMethod(releaseMethod);
        log.setResultDirFile(StrUtil.SLASH);
        log.setExtraData(extra == null ? null : JSON.toJSONString(extra));
        return log;
    }

    /**
     * 取第一个发布方式支持版本快照的目标配置
     */
    private Map<String, Object> firstSnapshotTarget(PipelineInfoModel item) {
        List<PipelineStageDef> stages = item.definition().getStages();
        if (CollUtil.isEmpty(stages)) {
            return null;
        }
        for (PipelineStageDef stage : stages) {
            if (stage == null || stage.getType() != PipelineStageType.RELEASE || stage.getConfig() == null) {
                continue;
            }
            Object targets = stage.getConfig().get("targets");
            if (!(targets instanceof List)) {
                continue;
            }
            for (Object element : (List<?>) targets) {
                if (!(element instanceof Map)) {
                    continue;
                }
                @SuppressWarnings("unchecked")
                Map<String, Object> target = (Map<String, Object>) element;
                Object method = target.get("method");
                int code = method == null ? 0 : Integer.parseInt(String.valueOf(method));
                if (BuildVersionService.supportsSnapshot(code)) {
                    return target;
                }
            }
        }
        return null;
    }
}
