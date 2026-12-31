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

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.cron.task.Task;
import org.dromara.jpom.JpomApplication;
import cn.hutool.extra.spring.SpringUtil;
import cn.keepbx.jpom.cron.ICron;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.cron.CronUtils;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.dialect.DialectUtil;
import org.dromara.jpom.pipeline.PipelineRunner;
import org.dromara.jpom.pipeline.model.PipelineInfoModel;
import org.dromara.jpom.pipeline.engine.PipelineArtifactStore;
import org.dromara.jpom.pipeline.engine.PipelineWorkspace;
import org.dromara.jpom.pipeline.model.PipelineOptions;
import org.dromara.jpom.pipeline.model.PipelineRunModel;
import org.dromara.jpom.service.ITriggerToken;
import org.dromara.jpom.service.h2db.BaseWorkspaceService;
import org.dromara.jpom.util.StringUtil;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 流水线配置服务
 *
 * @author jpom
 * @since 2.11.16
 */
@Slf4j
@Service
public class PipelineInfoService extends BaseWorkspaceService<PipelineInfoModel> implements ITriggerToken, ICron<PipelineInfoModel> {

    @Override
    public String typeName() {
        return getTableName();
    }

    /**
     * 删除流水线：撤销定时任务并级联清理运行记录与磁盘数据
     * <p>
     * 与在线构建的差异在于流水线自带运行记录表与三处磁盘目录（工作区 / 日志 / 产物），只删配置行会留下
     * 「库里查不到、盘上还在」的孤儿。清理范围严格限定本条流水线主键，不触碰任何其它记录；
     * 界面侧必须先做输入名称确认（数据安全 D3）。
     * </p>
     */
    @Override
    public int delByKey(String keyValue, HttpServletRequest request) {
        // 运行线程仍在写日志/索引：先拒绝删除，否则删完会被重新写出孤儿文件
        PipelineRunService runService = SpringUtil.getBean(PipelineRunService.class);
        if (runService.hasActiveRun(keyValue)) {
            throw new IllegalArgumentException(I18nMessageUtil.get("i18n.pipeline_delete_running.7c07"));
        }
        int count = super.delByKey(keyValue, request);
        CronUtils.remove("pipeline:" + keyValue);
        try {
            List<PipelineRunModel> runs = runService.listByPipeline(keyValue);
            for (PipelineRunModel run : runs) {
                runService.deleteRunData(run);
                runService.delByKey(run.getId());
            }
            PipelineWorkspace workspace = new PipelineWorkspace(new File(JpomApplication.getInstance().getDataPath()));
            FileUtil.del(workspace.pipelineWorkspacePath(keyValue));
            FileUtil.del(workspace.pipelineLogPath(keyValue));
            PipelineArtifactStore.create().deletePipeline(keyValue);
        } catch (Exception e) {
            log.error("pipeline cascade delete failed, id: {}", keyValue, e);
        }
        return count;
    }

    @Override
    public int insert(PipelineInfoModel info) {
        int count = super.insert(info);
        this.checkCron(info);
        return count;
    }

    @Override
    public int updateById(PipelineInfoModel info) {
        int count = super.updateById(info);
        if (count > 0) {
            this.checkCron(info);
        }
        return count;
    }

    /**
     * 启动时重建定时任务（流水线选项存在 optionsJson，只能逐条判断）
     */
    @Override
    public List<PipelineInfoModel> queryStartingList() {
        List<PipelineInfoModel> list = this.list();
        List<PipelineInfoModel> starting = new ArrayList<>();
        if (list == null) {
            return starting;
        }
        for (PipelineInfoModel item : list) {
            if (item == null) {
                continue;
            }
            if (StrUtil.isNotEmpty(PipelineOptions.parse(item.getOptionsJson()).cron())) {
                starting.add(item);
            }
        }
        return starting;
    }

    /**
     * 注册/撤销定时任务
     * <p>
     * 任务 id 用「pipeline:业务主键」：与在线构建的「build:主键」同一套约定，删除流水线时按同一 id 撤销，
     * 避免删掉配置后定时任务继续存在并反复抛异常。
     * </p>
     *
     * @param model 流水线配置
     * @return true 表示已登记定时
     */
    @Override
    public boolean checkCron(PipelineInfoModel model) {
        String id = model.getId();
        if (StrUtil.isEmpty(id)) {
            return false;
        }
        String taskId = "pipeline:" + id;
        String cron = StringUtil.parseCron(PipelineOptions.parse(model.getOptionsJson()).cron());
        if (StrUtil.isEmpty(cron)) {
            CronUtils.remove(taskId);
            return false;
        }
        log.debug("start pipeline cron {} {} {}", id, model.getName(), cron);
        CronUtils.upsert(taskId, cron, new CronTask(id, cron));
        return true;
    }

    /**
     * 定时任务体：只按「定时」身份起一次运行，变量/差异构建/保留策略与其他入口完全一致
     */
    private static class CronTask implements Task {

        private final String pipelineId;
        private final String cron;

        CronTask(String pipelineId, String cron) {
            this.pipelineId = pipelineId;
            this.cron = cron;
        }

        @Override
        public void execute() {
            PipelineRunner runner = SpringUtil.getBean(PipelineRunner.class);
            try {
                BaseServerController.resetInfo(UserModel.EMPTY);
                // triggerType=1：运行记录里可区分「定时」触发（界面已有对应文案）
                runner.start(this.pipelineId, UserModel.EMPTY, "auto build:" + this.cron, 1);
            } finally {
                BaseServerController.removeAll();
            }
        }
    }

    @Override
    public boolean exists(String dataId) {
        return this.getByKey(dataId) != null;
    }

    /**
     * 分组列表（当前工作空间内去重）
     * <p>
     * 与在线构建、仓库、SSH、FTP、项目同一套「虚拟逻辑分组」语义：分组不是独立管理的实体，
     * 而是已有记录分组字段的去重结果，新增分组随记录保存自动出现（无需单独建分组表）。
     * </p>
     * <p>
     * 必须覆盖父类：{@link BaseWorkspaceService#listGroup(HttpServletRequest)} 查的是 {@code group} 列，
     * 而流水线的分组字段是 {@code groupName}（见 {@link PipelineInfoModel}）。
     * </p>
     *
     * @param request 请求
     * @return 分组名称列表（不含空分组：没填分组的记录不产生下拉候选项）
     */
    @Override
    public List<String> listGroup(HttpServletRequest request) {
        String workspaceId = getCheckUserWorkspace(request);
        String group = DialectUtil.wrapField("groupName");
        String sql = String.format("select %s from %s where workspaceId=? group by %s", group, getTableName(), group);
        List<String> list = super.listGroupByName(sql, "groupName", workspaceId);
        list.removeIf(StrUtil::isBlank);
        return list;
    }

    @Override
    public void updateTriggerToken(String id, String triggerToken) {
        PipelineInfoModel update = new PipelineInfoModel();
        update.setId(id);
        update.setTriggerToken(triggerToken);
        this.updateById(update);
    }

    /**
     * 分配下一个运行编号（供产物目录与运行记录使用）
     *
     * @param id 流水线 ID
     * @return 新编号
     */
    public int nextRunNumber(String id) {
        PipelineInfoModel item = this.getByKey(id);
        int next = (item == null || item.getRunNumber() == null ? 0 : item.getRunNumber()) + 1;
        PipelineInfoModel update = new PipelineInfoModel();
        update.setId(id);
        update.setRunNumber(next);
        this.updateById(update);
        return next;
    }

    /**
     * 更新运行状态
     *
     * @param id     流水线 ID
     * @param status 状态码
     * @param msg    说明
     * @param runId  运行记录 ID
     */
    public void updateRunStatus(String id, Integer status, String msg, String runId) {
        PipelineInfoModel update = new PipelineInfoModel();
        update.setId(id);
        update.setStatus(status);
        update.setStatusMsg(msg);
        update.setLastRunId(runId);
        this.updateById(update);
    }

    @Override
    public String triggerWorkspaceId(String dataId) {
        PipelineInfoModel data = super.getByKey(dataId);
        return data == null ? null : data.getWorkspaceId();
    }
}
