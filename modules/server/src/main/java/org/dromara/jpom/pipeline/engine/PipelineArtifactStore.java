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
import cn.hutool.core.util.ZipUtil;
import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.JpomApplication;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 流水线产物目录的唯一收口点（打包下载 / 删除 / 保留策略都只经过这里）
 * <p>
 * 目录约定与 {@link PipelineWorkspace} 保持一致：`artifacts/&lt;pipelineId&gt;/&lt;runNumber&gt;/&lt;stageId&gt;`。
 * 集中在这里的原因：产物删除是不可逆动作，若有第二个地方拼路径，就会出现「某个入口删不掉/删错了」。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public class PipelineArtifactStore {

    private final PipelineWorkspace workspace;
    /**
     * 打包输出目录（放在 data 目录下，与产物同盘，避免跨盘移动开销）
     */
    private final File tempDir;

    public PipelineArtifactStore(File dataDir) {
        this.workspace = new PipelineWorkspace(dataDir);
        this.tempDir = FileUtil.file(dataDir, "temp", "pipeline-download");
    }

    public static PipelineArtifactStore create() {
        return new PipelineArtifactStore(new File(JpomApplication.getInstance().getDataPath()));
    }

    /**
     * 某次运行的产物根目录（不创建）
     *
     * @param pipelineId 流水线
     * @param runNumber  运行号
     * @return 目录
     */
    public File runDir(String pipelineId, int runNumber) {
        return FileUtil.file(this.workspace.root(), "artifacts", this.safe(pipelineId), String.valueOf(runNumber));
    }

    /**
     * 某次运行里存在产物的阶段目录（用于打包与「有没有可下载产物」判定）
     *
     * @param pipelineId 流水线
     * @param runNumber  运行号
     * @return 目录列表（永不为 null）
     */
    public List<File> stageDirs(String pipelineId, int runNumber) {
        File runDir = this.runDir(pipelineId, runNumber);
        List<File> list = new ArrayList<>();
        if (!FileUtil.isDirectory(runDir)) {
            return list;
        }
        File[] children = runDir.listFiles();
        if (children == null) {
            return list;
        }
        for (File child : children) {
            if (FileUtil.isDirectory(child) && FileUtil.isNotEmpty(child)) {
                list.add(child);
            }
        }
        return list;
    }

    /**
     * 打包下载：指定阶段目录（为空表示整次运行）打成 zip
     *
     * @param pipelineId 流水线
     * @param runNumber  运行号
     * @param stageId    阶段（可为空）
     * @return zip 文件；没有产物返回 null
     */
    public File pack(String pipelineId, int runNumber, String stageId) {
        File source;
        if (StrUtil.isBlank(stageId)) {
            source = this.runDir(pipelineId, runNumber);
            if (!FileUtil.isDirectory(source) || !FileUtil.isNotEmpty(source)) {
                return null;
            }
        } else {
            source = FileUtil.file(this.runDir(pipelineId, runNumber), this.safe(stageId));
            if (!FileUtil.isDirectory(source) || !FileUtil.isNotEmpty(source)) {
                return null;
            }
        }
        File zip = FileUtil.file(this.tempDir,
            this.safe(pipelineId) + "-" + runNumber + "-" + StrUtil.emptyToDefault(stageId, "all") + ".zip");
        FileUtil.del(zip);
        FileUtil.mkParentDirs(zip);
        // 打包含内容本身（false）：解压即得到阶段产物目录下的文件，而不是多一层目录
        ZipUtil.zip(zip, false, source);
        return zip;
    }

    /**
     * 删除某次运行的产物（保留策略与手动删除共用）
     *
     * @param pipelineId 流水线
     * @param runNumber  运行号
     * @return 是否删除了内容
     */
    public boolean deleteRun(String pipelineId, int runNumber) {
        File runDir = this.runDir(pipelineId, runNumber);
        if (!FileUtil.exist(runDir)) {
            return false;
        }
        FileUtil.del(runDir);
        return true;
    }

    /**
     * 删除整条流水线的全部产物（删除流水线时级联清理）
     *
     * @param pipelineId 流水线
     * @return 是否删除了内容
     */
    public boolean deletePipeline(String pipelineId) {
        File dir = FileUtil.file(this.workspace.root(), "artifacts", this.safe(pipelineId));
        if (!FileUtil.exist(dir)) {
            return false;
        }
        FileUtil.del(dir);
        return true;
    }

    private String safe(String value) {
        String text = StrUtil.nullToEmpty(value);
        if (text.contains("..") || text.contains(StrUtil.SLASH) || text.contains("\\")) {
            throw new IllegalArgumentException("invalid path segment: " + value);
        }
        return text;
    }
}
