/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.controller.pipeline;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.CharsetUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.extra.servlet.ServletUtil;
import com.alibaba.fastjson2.JSONObject;
import cn.keepbx.jpom.IJsonMessage;
import cn.keepbx.jpom.model.JsonMessage;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.common.validator.ValidatorItem;
import org.dromara.jpom.common.validator.ValidatorRule;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.model.enums.BuildStatus;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.pipeline.PipelineRunner;
import org.dromara.jpom.pipeline.model.PipelineInfoModel;
import org.dromara.jpom.pipeline.model.PipelineRunModel;
import org.dromara.jpom.pipeline.engine.PipelineArtifactStore;
import org.dromara.jpom.pipeline.engine.PipelineLogReader;
import org.dromara.jpom.pipeline.engine.PipelineRunRetention;
import org.dromara.jpom.pipeline.model.PipelineOptions;
import org.dromara.jpom.pipeline.service.PipelineInfoService;
import org.dromara.jpom.pipeline.service.PipelineRunService;
import org.dromara.jpom.pipeline.service.PipelineVersionFacade;
import org.dromara.jpom.service.h2db.BaseDbService;
import org.springframework.http.MediaType;
import org.springframework.util.Assert;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 流水线运行记录与运行日志
 * <p>
 * 与配置读写分开：运行记录是高频轮询入口（运行中每 2 秒拉一次日志），
 * 单独一个控制器便于后续限流/审计，也让两个类的职责各自收敛。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
@RestController
@RequestMapping(value = "/pipeline/run")
@Feature(cls = ClassFeature.PIPELINE)
public class PipelineRunController extends BaseServerController {

    /**
     * 单次读取行数（与前端翻页粒度一致）
     */
    private static final int LOG_PAGE_SIZE = 1000;

    private final PipelineInfoService pipelineInfoService;
    private final PipelineRunService pipelineRunService;
    private final PipelineRunner pipelineRunner;
    private final PipelineVersionFacade pipelineVersionFacade;

    public PipelineRunController(PipelineInfoService pipelineInfoService,
                                 PipelineRunService pipelineRunService,
                                 PipelineRunner pipelineRunner,
                                 PipelineVersionFacade pipelineVersionFacade) {
        this.pipelineInfoService = pipelineInfoService;
        this.pipelineRunService = pipelineRunService;
        this.pipelineRunner = pipelineRunner;
        this.pipelineVersionFacade = pipelineVersionFacade;
    }

    /**
     * 运行记录列表（分页，按运行编号倒序）
     *
     * @param pipelineId 流水线 ID
     * @param request    请求
     * @return 记录
     */
    @RequestMapping(value = "/list", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<PageResultDto<PipelineRunModel>> runList(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.no_data.1ac0") String pipelineId,
                                          HttpServletRequest request) {
        PipelineInfoModel item = pipelineInfoService.getByKey(pipelineId, request);
        Assert.notNull(item, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        Map<String, String> paramMap = ServletUtil.getParamMap(request);
        // 强制条件：流水线与工作空间都只认服务端校验后的值，客户端传的同名字段一律剔除
        BaseDbService.putForcedFilter(paramMap, "pipelineId", pipelineId);
        BaseDbService.putForcedFilter(paramMap, "workspaceId", item.getWorkspaceId());
        if (!paramMap.containsKey("order_field")) {
            paramMap.put("order_field", "runNumber");
            paramMap.put("order", "descend");
        }
        PageResultDto<PipelineRunModel> page = pipelineRunService.listPage(paramMap);
        page.each(run -> {
            File logFile = pipelineRunner.logFile(run.getPipelineId(), run.getRunNumber());
            long size = FileUtil.isFile(logFile) ? logFile.length() : 0L;
            run.setLogFileSize(size);
            run.setHasLog(size > 0);
            run.setHasArtifact(!PipelineArtifactStore.create().stageDirs(run.getPipelineId(), run.getRunNumber()).isEmpty());
        });
        return JsonMessage.success("", page);
    }

    /**
     * 读取运行日志（增量：从 line 行开始取，与在线构建 {@code get-now-log} 同一套读取器）
     *
     * @param runId 运行记录 ID
     * @param line  起始行号（1 开始）
     * @param request 请求
     * @return 日志片段与运行状态
     */
    @RequestMapping(value = "/log", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<JSONObject> runLog(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.no_data.1ac0") String runId,
                                           Integer line,
                                           HttpServletRequest request) {
        PipelineRunModel run = pipelineRunService.getByKey(runId, request);
        Assert.notNull(run, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        File logFile = pipelineRunner.logFile(run.getPipelineId(), run.getRunNumber());
        if (!FileUtil.isFile(logFile)) {
            return new JsonMessage<>(300, I18nMessageUtil.get("i18n.log_file_does_not_exist.f6c6"));
        }
        // 分页读取（每页 1000 行）：按行号推进，前端翻页直到 hasMore=false，保证「完整日志」；
        // 只读到窗口末尾（见 PipelineLogReader），长日志下不再每次整文件读入内存。
        int start = line == null || line < 1 ? 1 : line;
        PipelineLogReader.Window window;
        try {
            window = PipelineLogReader.read(logFile, start, LOG_PAGE_SIZE);
        } catch (IOException e) {
            throw new IllegalStateException(I18nMessageUtil.get("i18n.log_file_does_not_exist.f6c6"), e);
        }
        JSONObject data = new JSONObject();
        data.put("dataLines", window.getLines());
        data.put("line", start + window.getLines().size());
        data.put("getLine", start);
        data.put("totalLine", window.getTotalLines());
        data.put("hasMore", window.isHasMore());
        data.put("run", this.isRunning(run.getStatus()));
        data.put("status", run.getStatus());
        data.put("statusMsg", run.getStatusMsg());
        data.put("runNumber", run.getRunNumber());
        data.put("logFileSize", logFile.length());
        return JsonMessage.success("", data);
    }

    /**
     * 下载运行日志
     *
     * @param runId    运行记录 ID
     * @param request  请求
     * @param response 响应
     */
    @RequestMapping(value = "/download-log", method = RequestMethod.GET)
    @Feature(method = MethodFeature.DOWNLOAD)
    public void downloadLog(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.no_data.1ac0") String runId,
                            HttpServletRequest request, HttpServletResponse response) {
        PipelineRunModel run = pipelineRunService.getByKey(runId, request);
        Assert.notNull(run, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        File logFile = pipelineRunner.logFile(run.getPipelineId(), run.getRunNumber());
        if (FileUtil.isFile(logFile)) {
            ServletUtil.write(response, logFile);
        }
    }

    /**
     * 查询该运行在各目标上的版本快照（与在线构建同一份结构）
     *
     * @param runId   运行记录 ID
     * @param request 请求
     * @return 版本信息
     */
    @RequestMapping(value = "/version-list", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<JSONObject> versionList(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.no_data.1ac0") String runId,
                                                HttpServletRequest request) {
        PipelineRunModel run = pipelineRunService.getByKey(runId, request);
        Assert.notNull(run, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        PipelineInfoModel item = pipelineInfoService.getByKey(run.getPipelineId(), request);
        Assert.notNull(item, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        return JsonMessage.success("", pipelineVersionFacade.versions(item, run));
    }

    /**
     * 快速回滚到该运行的版本（切换节点本地版本，不重新传输产物）
     *
     * @param runId     运行记录 ID
     * @param restart   是否重启项目
     * @param versionId 指定版本（SSH 项目可选）
     * @param projectId 指定项目（SSH 项目多选发布时定位）
     * @param request   请求
     * @return 新的构建编号
     */
    @RequestMapping(value = "/rollback-version", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EXECUTE)
    public IJsonMessage<Integer> rollbackVersion(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.no_data.1ac0") String runId,
                                                 Boolean restart,
                                                 String versionId,
                                                 String projectId,
                                                 HttpServletRequest request) {
        PipelineRunModel run = pipelineRunService.getByKey(runId, request);
        Assert.notNull(run, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        PipelineInfoModel item = pipelineInfoService.getByKey(run.getPipelineId(), request);
        Assert.notNull(item, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        int buildId = pipelineVersionFacade.rollback(item, run, getUser(), !Boolean.FALSE.equals(restart),
            versionId, projectId);
        return JsonMessage.success(I18nMessageUtil.get("i18n.quick_rollback_started.5e04"), buildId);
    }

    /**
     * 按上次产物重新发布（不拉源码、不执行构建阶段）
     * <p>
     * 与在线构建的「重新发布」同义。产物缺失时 {@code PipelineRunner.startReRelease} 在启动阶段就失败，
     * 返回明确的「没有可复用产物」而不是发一个空包。
     * </p>
     *
     * @param runId   源运行记录 ID
     * @param remark  备注
     * @param request 请求
     * @return 新运行记录 ID
     */
    @RequestMapping(value = "/re-release", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EXECUTE)
    public IJsonMessage<String> reRelease(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.no_data.1ac0") String runId,
                                          String remark,
                                          HttpServletRequest request) {
        PipelineRunModel run = pipelineRunService.getByKey(runId, request);
        Assert.notNull(run, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        return JsonMessage.success(I18nMessageUtil.get("i18n.pipeline_release_started.7b02"),
            pipelineRunner.startReRelease(runId, getUser(), StrUtil.emptyToDefault(remark, "re-release")));
    }

    /**
     * 保留策略预览：将清理多少条运行、裁剪多少次产物（数据安全 D2：删除前必须告知数量）
     * <p>
     * 只算不删：与运行结束后真正执行的裁剪用同一个 {@link PipelineRunRetention#plan}，
     * 因此「预览说 3 条、实际删 3 条」由同一份逻辑保证。
     * </p>
     *
     * @param pipelineId 流水线 ID
     * @param request    请求
     * @return 预览结果
     */
    @RequestMapping(value = "/retention-preview", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<JSONObject> retentionPreview(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.no_data.1ac0") String pipelineId,
                                                     HttpServletRequest request) {
        PipelineInfoModel item = pipelineInfoService.getByKey(pipelineId, request);
        Assert.notNull(item, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        PipelineOptions options = item.options();
        PipelineRunRetention.Plan plan = PipelineRunRetention.plan(
            pipelineRunService.listByPipeline(pipelineId), options, System.currentTimeMillis());
        JSONObject data = new JSONObject();
        data.put("enabled", options.hasRetention());
        data.put("keepDay", options.keepDay());
        data.put("keepCount", options.keepCount());
        data.put("maxHistoryCount", options.maxHistory());
        data.put("deleteRunCount", plan.deleteRunIds().size());
        data.put("trimArtifactCount", plan.trimArtifactRunIds().size());
        return JsonMessage.success("", data);
    }

    /**
     * 删除运行记录（单条或逗号分隔批量）
     * <p>
     * 数据安全：界面必须先告知「将删除 N 条记录 + 对应日志与产物」并二次确认（D2/D3），
     * 本接口按对象执行，删除失败不回滚已删除项但逐条记日志（D4 审计落在操作日志与运行日志）。
     * </p>
     *
     * @param runId   运行记录 ID（逗号分隔）
     * @param request 请求
     * @return 删除条数说明
     */
    @RequestMapping(value = "/delete", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.DEL)
    public IJsonMessage<String> deleteRun(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.no_data.1ac0") String runId,
                                          HttpServletRequest request) {
        List<String> ids = StrUtil.splitTrim(runId, StrUtil.COMMA);
        int deleted = 0;
        for (String id : ids) {
            PipelineRunModel run = pipelineRunService.getByKey(id, request);
            if (run == null) {
                continue;
            }
            if (this.isRunning(run.getStatus())) {
                return new JsonMessage<>(400, I18nMessageUtil.get("i18n.pipeline_run_delete_running.7a51"));
            }
            pipelineRunService.deleteRunData(run);
            pipelineRunService.delByKey(id, request);
            deleted++;
        }
        return JsonMessage.success(I18nMessageUtil.get("i18n.pipeline_run_deleted.7a52"), String.valueOf(deleted));
    }

    /**
     * 下载运行产物（按运行或按阶段，zip）
     * <p>
     * 支持 {@code Range} 断点续传：大产物在弱网/断流重试时不必从头再下（与在线构建的历史产物下载同一诉求）。
     * 产物目录只经 {@link PipelineArtifactStore} 解析，避免控制器自己拼路径。
     * </p>
     *
     * @param runId     运行记录 ID
     * @param stageId   阶段 ID（为空表示整次运行）
     * @param request   请求
     * @param response  响应
     */
    @RequestMapping(value = "/download-artifact", method = RequestMethod.GET)
    @Feature(method = MethodFeature.DOWNLOAD)
    public void downloadArtifact(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.no_data.1ac0") String runId,
                                 String stageId,
                                 HttpServletRequest request, HttpServletResponse response) {
        PipelineRunModel run = pipelineRunService.getByKey(runId, request);
        Assert.notNull(run, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        // 前端某些老代码会把可选参数序列化成字符串 "undefined"/"null"（query 拼接的常见坑）：
        // 当成阶段 ID 去查必然找不到产物，用户看到「明明有产物却说没有」，这里按「未指定阶段」处理
        if (StrUtil.equalsAnyIgnoreCase(stageId, "undefined", "null")) {
            stageId = null;
        }
        File zip = PipelineArtifactStore.create().pack(run.getPipelineId(), run.getRunNumber(), stageId);
        if (zip == null || !FileUtil.isFile(zip)) {
            ServletUtil.write(response, JsonMessage.getString(404,
                I18nMessageUtil.get("i18n.pipeline_artifact_not_found.7a41")), MediaType.APPLICATION_JSON_VALUE);
            return;
        }
        this.writeWithRange(request, response, zip, run.getPipelineId() + "-" + run.getRunNumber()
            + (StrUtil.isBlank(stageId) ? "" : "-" + stageId) + ".zip");
    }

    /**
     * 带 Range 的二进制写出（206 + Content-Range；无 Range 时按 200 全量）
     *
     * @param request    请求（取 Range 头）
     * @param response   响应
     * @param file       文件
     * @param fileName   下载文件名
     */
    private void writeWithRange(HttpServletRequest request, HttpServletResponse response, File file, String fileName) {
        long length = file.length();
        long start = 0;
        long end = length - 1;
        String range = request == null ? null : request.getHeader("Range");
        try {
            String encoded = URLEncoder.encode(fileName, "UTF-8");
            response.setHeader("Accept-Ranges", "bytes");
            response.setHeader("Content-Disposition", "attachment; filename=\"" + encoded + "\"");
            response.setContentType("application/zip");
            if (StrUtil.startWith(range, "bytes=")) {
                String text = StrUtil.removePrefix(range, "bytes=");
                List<String> parts = StrUtil.split(text, '-', false, false);
                if (!parts.isEmpty() && StrUtil.isNotEmpty(parts.get(0))) {
                    start = Math.max(0, Long.parseLong(parts.get(0).trim()));
                }
                if (parts.size() > 1 && StrUtil.isNotEmpty(parts.get(1))) {
                    end = Math.min(end, Long.parseLong(parts.get(1).trim()));
                }
                response.setStatus(HttpServletResponse.SC_PARTIAL_CONTENT);
                response.setHeader("Content-Range", "bytes " + start + "-" + end + "/" + length);
            }
            response.setContentLengthLong(Math.max(0, end - start + 1));
            try (RandomAccessFile raf = new RandomAccessFile(file, "r");
                 OutputStream out = response.getOutputStream()) {
                raf.seek(start);
                byte[] buffer = new byte[8192];
                long remaining = end - start + 1;
                while (remaining > 0) {
                    int read = raf.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                    if (read < 0) {
                        break;
                    }
                    out.write(buffer, 0, read);
                    remaining -= read;
                }
                out.flush();
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * 运行中判定：只有这些状态才继续轮询日志
     *
     * @param status 状态码
     * @return true 表示仍在执行
     */
    private boolean isRunning(Integer status) {
        if (status == null) {
            return false;
        }
        return status == BuildStatus.Ing.getCode()
            || status == BuildStatus.PubIng.getCode()
            || status == BuildStatus.WaitExec.getCode()
            || status == BuildStatus.CancelRequested.getCode();
    }
}
