/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.yaml;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.JpomApplication;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.model.data.RepositoryModel;
import org.dromara.jpom.pipeline.model.PipelineDefinition;
import org.dromara.jpom.pipeline.model.PipelineInfoModel;
import org.dromara.jpom.pipeline.model.PipelineOptions;
import org.dromara.jpom.pipeline.model.PipelineSource;
import org.dromara.jpom.pipeline.repo.PipelineSourceSync;
import org.dromara.jpom.service.dblog.RepositoryService;
import org.dromara.jpom.service.share.RepositoryAccessService;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import jakarta.servlet.http.HttpServletRequest;
import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

/**
 * 流水线 YAML 配置的读、写、导入
 * <p>
 * 与界面、接口的分工：解析/生成在 {@link PipelineYamlCodec}，校验在 {@link org.dromara.jpom.pipeline.service.PipelineDefinitionGuard}，
 * 本类只做「取哪份文本、从哪来」这类编排，不重复实现任何规则。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
@Slf4j
@Service
public class PipelineYamlService {

    /**
     * 从仓库读取的配置文件上限（1 MiB）：配置不是数据文件，超过这个量基本是拉错了文件
     */
    private static final long MAX_PULL_BYTES = 1024 * 1024L;

    private final PipelineSourceSync sourceSync;
    private final RepositoryService repositoryService;
    private final RepositoryAccessService repositoryAccessService;

    public PipelineYamlService(PipelineSourceSync sourceSync, RepositoryService repositoryService,
                               RepositoryAccessService repositoryAccessService) {
        this.sourceSync = sourceSync;
        this.repositoryService = repositoryService;
        this.repositoryAccessService = repositoryAccessService;
    }

    /**
     * 取某条流水线的 YAML 文本
     * <p>
     * 存过原文就返回原文（注释与排版不丢）；没存过按下定义生成一份（只读预览，不落库）。
     * </p>
     *
     * @param item 流水线记录
     * @return YAML 文本
     */
    public String textOf(PipelineInfoModel item) {
        if (item == null) {
            return PipelineYamlCodec.dump(new PipelineYamlDocument(), null);
        }
        if (StrUtil.isNotBlank(item.getYamlText())) {
            return item.getYamlText();
        }
        return this.dump(item.definition(), item.options(), item.getName());
    }

    /**
     * 按定义生成 YAML 文本
     *
     * @param definition 定义
     * @param options    运行选项
     * @param title      首行注释（流水线名称）
     * @return YAML 文本
     */
    public String dump(PipelineDefinition definition, PipelineOptions options, String title) {
        PipelineYamlDocument document = new PipelineYamlDocument();
        if (definition != null) {
            document.setVersion(definition.getSchemaVersion());
            document.setSources(definition.getSources());
            document.setStages(definition.getStages());
            document.setHooks(definition.getHooks());
        }
        document.setOptions(options == null ? new PipelineOptions() : options);
        return PipelineYamlCodec.dump(document, title);
    }

    /**
     * 解析 YAML 文本
     *
     * @param text YAML 文本
     * @return 解析结果
     */
    public PipelineYamlDocument parse(String text) {
        return PipelineYamlCodec.parse(text);
    }

    /**
     * 把解析/校验异常转成可展示的文案（带行号列号与位置路径）
     *
     * @param e 异常
     * @return 文案
     */
    public String messageOf(PipelineYamlException e) {
        String template = I18nMessageUtil.get(e.getKey());
        // 文案里的 {} 由细节填充；没有占位符的文案（如「内容为空」）保持原样
        StringBuilder builder = new StringBuilder(template.contains("{}")
            ? StrUtil.format(template, StrUtil.nullToEmpty(e.getDetail())) : template);
        if (e.getLine() > 0) {
            builder.append('（')
                .append(StrUtil.format(I18nMessageUtil.get("i18n.pipeline_yaml_position.7d0d"), e.getLine(), e.getColumn()))
                .append('）');
        }
        if (StrUtil.isNotBlank(e.getPath())) {
            builder.append(' ')
                .append(StrUtil.format(I18nMessageUtil.get("i18n.pipeline_yaml_path.7d0e"), e.getPath()));
        }
        return builder.toString();
    }

    /**
     * 从仓库读取配置文件内容（只读，不落库、不进流水线工作区）
     * <p>
     * 用的是流水线运行期同一套拉取实现，因此「导入能用」意味着「运行能拉」：不会出现界面导入成功、
     * 运行时却因为私有仓库凭据没配好而失败。
     * </p>
     *
     * @param repoId  仓库 ID
     * @param ref     引用（{@code branch:名称} / {@code tag:名称}，空表示默认分支）
     * @param path    文件路径（相对仓库根，空表示 {@code pipeline.yml}）
     * @param request 请求（仓库按当前工作空间校验）
     * @return 文件内容
     * @throws Exception 拉取失败
     */
    public String pull(String repoId, String ref, String path, HttpServletRequest request) throws Exception {
        RepositoryModel repository = repositoryAccessService.getVisible(repoId, request, false);
        Assert.notNull(repository, I18nMessageUtil.get("i18n.no_data_found.4ffb"));
        String filePath = StrUtil.emptyToDefault(StrUtil.trim(path), PipelineYamlSchema.FILE_NAME);
        if (StrUtil.contains(filePath, "..") || StrUtil.startWith(filePath, StrUtil.SLASH)
            || StrUtil.contains(filePath, '\\') || StrUtil.containsAny(filePath, '\r', '\n')) {
            throw new IllegalArgumentException(I18nMessageUtil.get("i18n.pipeline_yaml_path_invalid.7d0b"));
        }
        File root = new File(new File(JpomApplication.getInstance().getDataPath(), "pipeline/yaml-pull"), IdUtil.fastSimpleUUID());
        try {
            File sourceDir = FileUtil.mkdir(new File(root, "source"));
            File cacheDir = FileUtil.mkdir(new File(root, "cache"));
            PipelineSource source = new PipelineSource();
            source.setId("yaml");
            source.setRepoId(repoId);
            source.setRef(ref);
            source.setMount(".");
            StringWriter buffer = new StringWriter();
            PrintWriter writer = new PrintWriter(buffer);
            try {
                sourceSync.syncOne(cacheDir, repository, source, sourceDir, new FetchLog(writer));
            } catch (Exception e) {
                // 引用留空时，拉取实现可能拿不到默认分支（例如插件端 JGit 报 "Branch name <null>"）：
                // 直接把「请填写引用」作为提示，比抛底层异常名更可操作
                if (StrUtil.isBlank(ref)) {
                    throw new IllegalArgumentException(I18nMessageUtil.get("i18n.pipeline_yaml_pull_need_ref.7d11"), e);
                }
                throw e;
            }
            File target = new File(sourceDir, filePath);
            if (!FileUtil.isFile(target) || !this.inside(sourceDir, target)) {
                throw new IllegalArgumentException(StrUtil.format(
                    I18nMessageUtil.get("i18n.pipeline_yaml_file_missing.7d0c"), filePath));
            }
            long size = FileUtil.size(target);
            if (size > MAX_PULL_BYTES) {
                throw new IllegalArgumentException(StrUtil.format(
                    I18nMessageUtil.get("i18n.pipeline_yaml_pull_too_large.7d10"), size, MAX_PULL_BYTES));
            }
            return FileUtil.readString(target, StandardCharsets.UTF_8);
        } finally {
            // 中间目录只服务本次读取，读完即删（不保留、也不进 data/ 的其它清理链路）
            FileUtil.del(root);
        }
    }

    /**
     * 目标文件必须落在本次拉取目录内（挡住仓库里的软链接指向系统文件）
     */
    private boolean inside(File root, File target) {
        try {
            String rootPath = root.getCanonicalPath();
            String targetPath = target.getCanonicalPath();
            return StrUtil.startWith(targetPath, rootPath + File.separator);
        } catch (Exception e) {
            log.debug("resolve canonical path failed: {}", e.getMessage());
            return false;
        }
    }

    /**
     * 拉取日志出口：导入是一次同步请求，日志只用来补充异常说明
     */
    private static class FetchLog implements PipelineSourceSync.LogSink {

        private final PrintWriter writer;

        FetchLog(PrintWriter writer) {
            this.writer = writer;
        }

        @Override
        public void info(String message) {
            writer.println(message);
            writer.flush();
        }

        @Override
        public PrintWriter writer() {
            return writer;
        }
    }
}
