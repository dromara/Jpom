/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.engine;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.pipeline.model.PipelineSource;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 流水线工作区布局
 * <pre>
 * data/pipeline/
 *   workspace/&lt;pipelineId&gt;/&lt;runNumber&gt;/&lt;mount&gt;   每个源一个子目录（每次运行独立）
 *   cache/&lt;仓库&gt;-&lt;key&gt;.git                      仓库源本地缓存（跨运行复用，可重建）
 *   artifacts/&lt;pipelineId&gt;/&lt;runNumber&gt;/&lt;stageId&gt;/ 阶段产物
 *   log/&lt;pipelineId&gt;/&lt;runNumber&gt;.log                运行日志
 * </pre>
 * <p>
 * 布局集中在这里，是为了让「路径规则」只有一处：阶段执行器、发布目标、清理逻辑都从这取，
 * 不允许各自拼路径（拼接式路径是路径穿越与不一致的温床）。挂载目录已在定义校验里禁止 {@code ..}，
 * 这里再做一次规范化确认，双保险。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public final class PipelineWorkspace {

    private final File root;

    public PipelineWorkspace(File dataDir) {
        this.root = FileUtil.file(dataDir, "pipeline");
    }

    /**
     * @return 流水线数据根目录（{@code data/pipeline}），产物/日志/工作区都在其下
     */
    public File root() {
        return this.root;
    }

    /**
     * 运行工作区根目录
     *
     * @param pipelineId 流水线
     * @param runNumber  运行编号
     * @return 目录
     */
    /**
     * 某次运行的工作区路径（不创建目录，供删除/统计使用）
     *
     * @param pipelineId 流水线
     * @param runNumber  运行号
     * @return 路径
     */
    public File runPath(String pipelineId, int runNumber) {
        return FileUtil.file(this.root, "workspace", safe(pipelineId), String.valueOf(runNumber));
    }

    /**
     * 整条流水线的工作区目录（不创建，供删除流水线时级联清理）
     *
     * @param pipelineId 流水线
     * @return 路径
     */
    /**
     * 复用型工作区目录（{@code cacheBuild=true}）：同一流水线固定一个目录，跨运行复用
     * <p>
     * 与「每次运行独立目录」的差别只在是否复用：源目录交给 git 插件做增量 pull，
     * 未跟踪的构建中间产物也得以保留，避免大项目每次全量重来。
     * </p>
     *
     * @param pipelineId 流水线
     * @return 目录
     */
    public File sharedWorkspace(String pipelineId) {
        return FileUtil.mkdir(FileUtil.file(this.root, "workspace", safe(pipelineId), "shared"));
    }

    /**
     * 某次运行的工作区（按是否复用选择目录）
     *
     * @param pipelineId 流水线
     * @param runNumber  运行号
     * @param reuse      是否复用固定目录
     * @return 目录
     */
    public File workspace(String pipelineId, int runNumber, boolean reuse) {
        return reuse ? this.sharedWorkspace(pipelineId) : this.workspace(pipelineId, runNumber);
    }

    /**
     * 源挂载目录（按是否复用选择工作区根）
     *
     * @param pipelineId 流水线
     * @param runNumber  运行号
     * @param source     源
     * @param reuse      是否复用固定目录
     * @return 目录
     */
    public File mountDir(String pipelineId, int runNumber, PipelineSource source, boolean reuse) {
        if (!reuse) {
            return this.mountDir(pipelineId, runNumber, source);
        }
        File base = this.sharedWorkspace(pipelineId);
        String mount = StrUtil.trimToEmpty(source.getMount());
        if (StrUtil.isEmpty(mount)) {
            return base;
        }
        File dir = FileUtil.file(base, mount);
        String basePath = FileUtil.getAbsolutePath(base);
        String target = FileUtil.getAbsolutePath(dir);
        if (!StrUtil.startWith(target, basePath)) {
            throw new IllegalArgumentException("mount outside workspace: " + mount);
        }
        return FileUtil.mkdir(dir);
    }

    /**
     * 多源挂载目录（按是否复用）
     *
     * @param pipelineId 流水线
     * @param runNumber  运行号
     * @param sources    源列表
     * @param reuse      是否复用固定目录
     * @return 目录列表
     */
    public List<File> mountDirs(String pipelineId, int runNumber, List<PipelineSource> sources, boolean reuse) {
        List<File> list = new ArrayList<>();
        for (PipelineSource source : sources) {
            list.add(this.mountDir(pipelineId, runNumber, source, reuse));
        }
        return list;
    }

    public File pipelineWorkspacePath(String pipelineId) {
        return FileUtil.file(this.root, "workspace", safe(pipelineId));
    }

    /**
     * 整条流水线的日志目录（不创建）
     *
     * @param pipelineId 流水线
     * @return 路径
     */
    public File pipelineLogPath(String pipelineId) {
        return FileUtil.file(this.root, "log", safe(pipelineId));
    }

    public File workspace(String pipelineId, int runNumber) {
        return FileUtil.mkdir(FileUtil.file(root, "workspace", safe(pipelineId), String.valueOf(runNumber)));
    }

    /**
     * 仓库源缓存根目录（跨运行复用；纯系统中间产物，删掉只会触发重新克隆）
     *
     * @return 目录
     */
    public File cacheDir() {
        return FileUtil.mkdir(FileUtil.file(root, "cache"));
    }

    /**
     * 单个仓库源的挂载目录
     *
     * @param pipelineId 流水线
     * @param runNumber  运行编号
     * @param source     仓库源
     * @return 目录
     */
    public File mountDir(String pipelineId, int runNumber, PipelineSource source) {
        File base = this.workspace(pipelineId, runNumber);
        String mount = StrUtil.trimToEmpty(source.getMount());
        if (StrUtil.isEmpty(mount)) {
            return base;
        }
        File dir = FileUtil.file(base, mount);
        String basePath = FileUtil.getAbsolutePath(base);
        String target = FileUtil.getAbsolutePath(dir);
        if (!StrUtil.startWith(target, basePath)) {
            // 挂载目录逃出工作区：拒绝（定义校验已拦一次，这里防手工改库）
            throw new IllegalArgumentException("mount outside workspace: " + mount);
        }
        return FileUtil.mkdir(dir);
    }

    /**
     * 阶段产物目录
     *
     * @param pipelineId 流水线
     * @param runNumber  运行编号
     * @param stageId    阶段
     * @return 目录
     */
    public File artifactDir(String pipelineId, int runNumber, String stageId) {
        return FileUtil.mkdir(FileUtil.file(root, "artifacts", safe(pipelineId), String.valueOf(runNumber), safe(stageId)));
    }

    /**
     * 运行日志文件
     *
     * @param pipelineId 流水线
     * @param runNumber  运行编号
     * @return 文件
     */
    public File logFile(String pipelineId, int runNumber) {
        File dir = FileUtil.mkdir(FileUtil.file(root, "log", safe(pipelineId)));
        return FileUtil.file(dir, runNumber + ".log");
    }

    /**
     * 运行日志的阶段索引文件（派生数据：只记录阶段区间，丢了不影响日志本身）
     *
     * @param pipelineId 流水线
     * @param runNumber  运行编号
     * @return 文件（父目录已创建）
     */
    public File stageIndexFile(String pipelineId, int runNumber) {
        File dir = FileUtil.mkdir(FileUtil.file(root, "log", safe(pipelineId)));
        return FileUtil.file(dir, runNumber + ".stages");
    }

    /**
     * 列出本次运行所有源的挂载目录（诊断/日志用）
     *
     * @param pipelineId 流水线
     * @param runNumber  运行编号
     * @param sources    源
     * @return 目录列表
     */
    public List<File> mountDirs(String pipelineId, int runNumber, List<PipelineSource> sources) {
        List<File> list = new ArrayList<>();
        for (PipelineSource source : sources) {
            list.add(this.mountDir(pipelineId, runNumber, source));
        }
        return list;
    }

    /**
     * 目录名安全化（id 会进文件路径）
     */
    private static String safe(String value) {
        String text = StrUtil.nullToEmpty(value);
        if (text.contains("..") || text.contains(StrUtil.SLASH) || text.contains("\\")) {
            throw new IllegalArgumentException("invalid path segment: " + value);
        }
        return text;
    }
}