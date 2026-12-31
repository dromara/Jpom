/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.dblog;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.cron.task.Task;
import cn.hutool.db.Entity;
import cn.hutool.extra.spring.SpringUtil;
import cn.keepbx.jpom.cron.ICron;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.build.BuildExecuteService;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.cron.CronUtils;
import org.dromara.jpom.dialect.DialectUtil;
import org.dromara.jpom.common.Const;
import org.dromara.jpom.model.data.BuildInfoModel;
import org.dromara.jpom.model.enums.BuildReleaseMethod;
import org.dromara.jpom.model.enums.BuildStatus;
import org.dromara.jpom.model.user.UserModel;
import org.dromara.jpom.service.IStatusRecover;
import org.dromara.jpom.service.build.NodeBuildVersionService;
import org.dromara.jpom.service.ITriggerToken;
import org.dromara.jpom.service.h2db.BaseWorkspaceService;
import org.dromara.jpom.util.StringUtil;
import org.springframework.stereotype.Service;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;

/**
 * 构建 service 新版本，数据从数据库里面加载
 *
 * @author Hotstrip
 * @since 2021-08-10
 **/
@Service
@Slf4j
public class BuildInfoService extends BaseWorkspaceService<BuildInfoModel> implements ICron<BuildInfoModel>, IStatusRecover, ITriggerToken {

    @Override
    public void updateTriggerToken(String id, String triggerToken) {
        BuildInfoModel update = new BuildInfoModel();
        update.setId(id);
        update.setTriggerToken(triggerToken);
        this.updateById(update);
    }

    /**
     * 更新状态
     *
     * @param id          ID
     * @param buildStatus to Status
     */
    public void updateStatus(String id, BuildStatus buildStatus, String desc) {
        BuildInfoModel buildInfoModel = new BuildInfoModel();
        buildInfoModel.setId(id);
        buildInfoModel.setStatusMsg(desc);
        buildInfoModel.setStatus(buildStatus.getCode());
        this.updateById(buildInfoModel);
    }

    /**
     * 更新状态
     *
     * @param id            ID
     * @param buildNumberId 构建编号id
     * @param buildStatus   to Status
     */
    public void updateStatus(String id, int buildNumberId, BuildStatus buildStatus, String msg) {

        BuildInfoModel buildInfoModel = new BuildInfoModel();
        buildInfoModel.setId(id);
        buildInfoModel.setBuildId(buildNumberId);
        Entity where = this.dataBeanToQueryEntity(buildInfoModel);
        //
        BuildInfoModel dataModel = new BuildInfoModel();
        dataModel.setStatus(buildStatus.getCode());
        dataModel.setStatusMsg(msg);
        Entity data = this.dataBeanToEntity(dataModel);
        this.update(data, where);
    }

    @Override
    public int insert(BuildInfoModel buildInfoModel) {
        int count = super.insert(buildInfoModel);
        this.checkCron(buildInfoModel);
        return count;
    }

    @Override
    public int updateById(BuildInfoModel info, HttpServletRequest request) {
        int update = super.updateById(info, request);
        if (update > 0) {
            this.checkCron(info);
        }
        return update;
    }

    @Override
    public int delByKey(String keyValue, HttpServletRequest request) {
        int delByKey = super.delByKey(keyValue, request);
        // 定时任务 id 是「build:业务主键」（见 checkCron），不能用受影响行数（恒为 0/1），
        // 否则旧任务残留：删除构建后仍按 cron 触发并持续抛异常，极端情况下还会误删 id=1 的任务
        CronUtils.remove("build:" + keyValue);
        if (delByKey > 0) {
            // 清理该构建留下的节点版本记录（NODE_BUILD_VERSION 没有独立的删除入口）。
            // 不清理时工作空间预检一直判定「存在关联数据」，该工作空间永远删不掉。
            NodeBuildVersionService nodeBuildVersionService = SpringUtil.getBean(NodeBuildVersionService.class);
            nodeBuildVersionService.delByWorkspace(request, entity -> entity.set("buildDataId", keyValue));
        }
        return delByKey;
    }

    /**
     * 开启定时构建任务
     */
    @Override
    public List<BuildInfoModel> queryStartingList() {
        String autoBuildCron = DialectUtil.wrapField("autoBuildCron");
        String sql =StrUtil.format("select * from {} where {} is not null and {} <> ''",
        super.getTableName(),autoBuildCron,autoBuildCron);
        return super.queryList(sql);
    }

/*    @Override
    public int statusRecover() {
        // 恢复异常数据
        String updateSql = "update " + super.getTableName() + " set status=? where status=? or status=? or status=?";
        return super.execute(updateSql, BuildStatus.AbnormalShutdown.getCode(), BuildStatus.Ing.getCode(), BuildStatus.PubIng.getCode(), BuildStatus.WaitExec.getCode());
    }*/

    @Override
    public int statusRecover() {
        // 创建 Entity 对象并设置更新的字段和新值
        Entity entity = Entity.create(super.getTableName());
        entity.set("status", BuildStatus.AbnormalShutdown.getCode()); // 设置新状态为 AbnormalShutdown

        // 创建条件 Entity 对象，模拟多个条件
        Entity condition = Entity.create(super.getTableName())
            // 状态为 Ing  或者状态为 PubIng 或者状态为 WaitExec
            .set("status", CollUtil.newArrayList(
                BuildStatus.Ing.getCode(),
                BuildStatus.PubIng.getCode(),
                BuildStatus.WaitExec.getCode(),
                // 「取消中」是过渡态：服务重启后既没人确认退出、也没有进程句柄，只能落异常关闭，
                // 否则界面会永远停在「取消中」
                BuildStatus.CancelRequested.getCode())
            );

        return this.update(entity,condition);
//        return super.execute(entity, condition);
    }

    /**
     * 检查定时任务 状态
     *
     * @param buildInfoModel 构建信息
     */
    @Override
    public boolean checkCron(BuildInfoModel buildInfoModel) {
        String id = buildInfoModel.getId();
        String taskId = "build:" + id;
        String autoBuildCron = buildInfoModel.getAutoBuildCron();
        autoBuildCron = StringUtil.parseCron(autoBuildCron);
        if (StrUtil.isEmpty(autoBuildCron)) {
            CronUtils.remove(taskId);
            return false;
        }
        log.debug("start build cron {} {} {}", id, buildInfoModel.getName(), autoBuildCron);
        CronUtils.upsert(taskId, autoBuildCron, new CronTask(id, autoBuildCron));
        return true;
    }

    @Override
    public String typeName() {
        return getTableName();
    }


    public List<BuildInfoModel> hasResultKeep() {
        Entity entity = Entity.create("BUILD_INFO");
        entity.set("resultKeepDay", "> 0");
        List<Entity> list = super.queryList(entity);

        return list.stream()
            .map(e -> e.toBean(BuildInfoModel.class))
            .collect(Collectors.toList());
    }

    private static class CronTask implements Task {

        private final String buildId;
        private final String autoBuildCron;

        public CronTask(String buildId, String autoBuildCron) {
            this.buildId = buildId;
            this.autoBuildCron = autoBuildCron;
        }

        @Override
        public void execute() {
            BuildExecuteService buildExecuteService = SpringUtil.getBean(BuildExecuteService.class);
            try {
                BaseServerController.resetInfo(UserModel.EMPTY);
                buildExecuteService.start(this.buildId, null, null, 2, "auto build:" + this.autoBuildCron);
            } finally {
                BaseServerController.removeEmpty();
            }
        }
    }


    /**
     * 判断是否存在 节点关联
     *
     * @param nodeId 节点ID
     * @return true 关联
     */
    public boolean checkNode(String nodeId, HttpServletRequest request) {
        Entity entity = new Entity();
        entity.set("releaseMethod", BuildReleaseMethod.Project.getCode());
        String workspaceId = this.getCheckUserWorkspace(request);
        entity.set("workspaceId", workspaceId);
        entity.set("releaseMethodDataId", StrUtil.format(" like '{}:%'", nodeId));
        return super.exists(entity);
    }

    /**
     * 统计把该节点当作「构建节点」使用的构建配置数量
     * <p>
     * 构建方式为「节点构建」时，构建配置通过 buildNodeId 指向节点；节点被删除后这条引用会变成悬空，
     * 构建配置在列表里看不到节点、编辑页又因为节点已不在下拉里而无法直接替换。因此删除节点前必须先拦住。
     * 工作空间维度与列表接口保持一致：当前工作空间 + GLOBAL 共享数据。
     *
     * @param nodeId  节点 ID
     * @param request 请求（用于工作空间隔离）
     * @return 引用数量
     */
    public int countBuildNodeUsage(String nodeId, HttpServletRequest request) {
        if (StrUtil.isEmpty(nodeId)) {
            return 0;
        }
        String workspaceId = this.getCheckUserWorkspace(request);
        return CollUtil.size(super.queryList(buildNodeUsageWhere(nodeId, workspaceId)));
    }

    /**
     * 「被当作构建节点」的查询条件：只看 buildNodeId 与工作空间，与「发布目标是本节点项目」是两件事
     * <p>
     * 工作空间维度与构建节点列表接口保持一致：当前工作空间 + GLOBAL 共享数据。
     * 抽成静态方法是为了让回归用例能直接锁住这两个条件——历史上漏掉 buildNodeId 这条，
     * 删除节点后构建配置会留下悬空引用（列表看不到节点、编辑页又选不回来）。
     *
     * @param nodeId      节点 ID
     * @param workspaceId 当前工作空间 ID
     * @return 查询条件
     */
    public static Entity buildNodeUsageWhere(String nodeId, String workspaceId) {
        Entity entity = Entity.create();
        entity.set("workspaceId", CollUtil.newArrayList(workspaceId, Const.WORKSPACE_GLOBAL));
        entity.set("buildNodeId", nodeId);
        return entity;
    }

    /**
     * 判断是否存在 发布关联
     *
     * @param dataId        数据ID
     * @param releaseMethod 发布方法
     * @param request       请求对象
     * @return true 关联
     */
    public boolean checkReleaseMethodByLike(String dataId, HttpServletRequest request, BuildReleaseMethod releaseMethod) {
        Entity entity = new Entity();
        entity.set("releaseMethod", releaseMethod.getCode());
        String workspaceId = this.getCheckUserWorkspace(request);
        entity.set("workspaceId", workspaceId);
        entity.set("releaseMethodDataId", StrUtil.format(" like '%{}%'", dataId));
        return super.exists(entity);
    }

    /**
     * 判断是否存在 发布关联
     *
     * @param dataId        数据ID
     * @param releaseMethod 发布方法
     * @return true 关联
     */
    public boolean checkReleaseMethodByLike(String dataId, BuildReleaseMethod releaseMethod) {
        Entity entity = new Entity();
        entity.set("releaseMethod", releaseMethod.getCode());
        entity.set("releaseMethodDataId", StrUtil.format(" like '%{}%'", dataId));
        return super.exists(entity);
    }

    /**
     * 判断是否存在 发布关联
     *
     * @param dataId        数据ID
     * @param request       请求对象
     * @param releaseMethod 发布方法
     * @return true 关联
     */
    public boolean checkReleaseMethod(String dataId, HttpServletRequest request, BuildReleaseMethod releaseMethod) {
        BuildInfoModel buildInfoModel = new BuildInfoModel();
        String workspaceId = this.getCheckUserWorkspace(request);
        buildInfoModel.setWorkspaceId(workspaceId);
        buildInfoModel.setReleaseMethodDataId(dataId);
        buildInfoModel.setReleaseMethod(releaseMethod.getCode());
        return super.exists(buildInfoModel);
    }

    /**
     * releaseMethodDataId 是否包含指定目标
     * <p>
     * 多目标发布（SSH 项目多选）把目标存成逗号分隔列表，判断「某目标是否被构建引用」
     * 必须按成员精确比对：整体等值会把多选构建当成没引用，子串匹配（like '%p1%'）又会让
     * p1 命中 p11。两者都会让「被构建引用的 SSH 项目禁止删除」失效或误伤。
     *
     * @param releaseMethodDataId 发布的关联数据 id（可能是逗号分隔多值）
     * @param targetId            目标 id
     * @return true 包含该目标
     */
    public static boolean containsReleaseTarget(String releaseMethodDataId, String targetId) {
        if (StrUtil.isBlank(releaseMethodDataId) || StrUtil.isBlank(targetId)) {
            return false;
        }
        return StrUtil.splitTrim(releaseMethodDataId, StrUtil.COMMA).contains(targetId);
    }

    /**
     * 判断是否存在发布关联（目标 id 为逗号分隔多值之一）
     *
     * @param dataId        数据ID
     * @param request       请求对象
     * @param releaseMethod 发布方法
     * @return true 关联
     */
    public boolean checkReleaseMethodTarget(String dataId, HttpServletRequest request, BuildReleaseMethod releaseMethod) {
        if (StrUtil.isBlank(dataId)) {
            return false;
        }
        BuildInfoModel buildInfoModel = new BuildInfoModel();
        buildInfoModel.setWorkspaceId(this.getCheckUserWorkspace(request));
        buildInfoModel.setReleaseMethod(releaseMethod.getCode());
        return super.listByBean(buildInfoModel, false)
            .stream()
            .anyMatch(model -> containsReleaseTarget(model.getReleaseMethodDataId(), dataId));
    }

    /**
     * 判断是否存在发布关联（系统级，不按工作空间过滤；目标 id 为逗号分隔多值之一）
     *
     * @param dataId        数据ID
     * @param releaseMethod 发布方法
     * @return true 关联
     */
    public boolean checkReleaseMethodTarget(String dataId, BuildReleaseMethod releaseMethod) {
        if (StrUtil.isBlank(dataId)) {
            return false;
        }
        BuildInfoModel buildInfoModel = new BuildInfoModel();
        buildInfoModel.setReleaseMethod(releaseMethod.getCode());
        return super.listByBean(buildInfoModel, false)
            .stream()
            .anyMatch(model -> containsReleaseTarget(model.getReleaseMethodDataId(), dataId));
    }

    /**
     * 查询发布关联的构建
     *
     * @param dataId        数据ID
     * @param request       请求对象
     * @param releaseMethod 发布方法
     * @return list
     */
    public List<BuildInfoModel> listReleaseMethod(String dataId, HttpServletRequest request, BuildReleaseMethod releaseMethod) {
        BuildInfoModel buildInfoModel = new BuildInfoModel();
        String workspaceId = this.getCheckUserWorkspace(request);
        buildInfoModel.setWorkspaceId(workspaceId);
        buildInfoModel.setReleaseMethodDataId(dataId);
        buildInfoModel.setReleaseMethod(releaseMethod.getCode());
        return super.listByBean(buildInfoModel);
    }

    @Override
    public String triggerWorkspaceId(String dataId) {
        BuildInfoModel data = super.getByKey(dataId);
        return data == null ? null : data.getWorkspaceId();
    }
}
