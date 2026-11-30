/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.executor;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.CharsetUtil;
import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.model.EnvironmentMapBuilder;
import org.dromara.jpom.pipeline.engine.PipelineContext;
import org.dromara.jpom.pipeline.engine.PipelineLog;
import org.dromara.jpom.pipeline.model.PipelineDefinition;
import org.dromara.jpom.pipeline.model.PipelineInfoModel;
import org.dromara.jpom.pipeline.model.PipelineSource;
import org.dromara.jpom.pipeline.model.PipelineStageDef;
import org.dromara.jpom.pipeline.model.PipelineStageType;
import org.dromara.jpom.service.system.WorkspaceEnvVarService;
import org.dromara.jpom.util.StringUtil;
import org.springframework.stereotype.Service;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 流水线运行变量解析（构建 / 命令 / 发布 / 通知四个阶段共用）
 * <p>
 * 优先级（后者覆盖前者，与在线构建一致）：工作空间环境变量 &lt; 流水线内置变量 &lt; `BUILD_*` 兼容别名 &lt; 阶段配置的环境变量。
 * `BUILD_*` 别名是为了让在线构建的既有脚本/发布命令原样可用：老脚本里写 `${BUILD_ID}`、`${BUILD_NAME}` 的不再需要改。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
@Service
public class PipelineVariableResolver {

    private final WorkspaceEnvVarService workspaceEnvVarService;

    public PipelineVariableResolver(WorkspaceEnvVarService workspaceEnvVarService) {
        this.workspaceEnvVarService = workspaceEnvVarService;
    }

    /**
     * 注入流水线级基础变量
     * <p>
     * 只写「流水线级」的值；阶段自己的配置仍由执行器在最后叠加，保证阶段优先。
     * </p>
     *
     * @param context    运行上下文
     * @param item       流水线配置
     * @param definition 流水线定义
     */
    public void inject(PipelineContext context, PipelineInfoModel item, PipelineDefinition definition) {
        // 1) 工作空间环境变量：与在线构建同一来源（工作空间 → 环境变量）
        this.workspaceEnv(item.getWorkspaceId()).forEach(context::putVariable);
        // 2) 流水线内置变量
        String pipelineId = StrUtil.nullToEmpty(item.getId());
        String pipelineName = StrUtil.nullToEmpty(item.getName());
        context.putVariable("PIPELINE_ID", pipelineId);
        context.putVariable("PIPELINE_NAME", pipelineName);
        context.putVariable("PIPELINE_RUN", String.valueOf(context.getRunNumber()));
        context.putVariable("PIPELINE_WORKSPACE", FileUtil.getAbsolutePath(context.getWorkspaceDir()));
        // 3) BUILD_* 兼容别名：让在线构建的脚本、发布前后命令、通知脚本不必改写
        context.putVariable("BUILD_ID", pipelineId);
        context.putVariable("BUILD_NAME", pipelineName);
        context.putVariable("BUILD_NUMBER_ID", String.valueOf(context.getRunNumber()));
        List<PipelineSource> sources = definition == null ? null : definition.getSources();
        PipelineSource first = CollUtil.getFirst(sources);
        if (first != null) {
            context.putVariable("BUILD_CONFIG_BRANCH_NAME", StrUtil.nullToEmpty(first.refName()));
            context.putVariable("BUILD_SOURCE_FILE", FileUtil.getAbsolutePath(
                FileUtil.file(context.getWorkspaceDir(), StrUtil.nullToEmpty(first.getMount()))));
        } else {
            context.putVariable("BUILD_CONFIG_BRANCH_NAME", StrUtil.EMPTY);
            context.putVariable("BUILD_SOURCE_FILE", FileUtil.getAbsolutePath(context.getWorkspaceDir()));
        }
        context.putVariable("BUILD_ORIGINAL_RESULT_DIR_FILE", this.resultDirHint(definition));
    }

    /**
     * 环境变量文件行归一化
     * <p>
     * 与构建阶段「环境变量文本域」同一套写法：支持 `export` 前缀与 `#` 注释，空行忽略。
     * 既有解析器 {@code StringUtil.parseEnvStr} 不剥 `export`，不归一化会把键解析成 "export FOO"。
     * </p>
     *
     * @param lines 原始行
     * @return 归一化后的行
     */
    static List<String> normalize(List<String> lines) {
        List<String> list = new ArrayList<>();
        if (lines == null) {
            return list;
        }
        for (String raw : lines) {
            String line = StrUtil.trim(raw);
            if (StrUtil.isEmpty(line) || StrUtil.startWith(line, "#")) {
                continue;
            }
            if (StrUtil.startWithIgnoreCase(line, "export ")) {
                line = StrUtil.trim(StrUtil.subSuf(line, 7));
            }
            list.add(line);
        }
        return list;
    }

    /**
     * 取文案：i18n 不可用（如无 Spring 上下文的单测）时回落到内置模板，不让消息构造本身抛错
     *
     * @param key       i18n key
     * @param fallback  回落模板
     * @param args      占位参数
     * @return 文案
     */
    public static String message(String key, String fallback, Object... args) {
        String template;
        try {
            template = I18nMessageUtil.get(key);
        } catch (Throwable e) {
            template = fallback;
        }
        String text = StrUtil.format(template, args);
        // 兜底：文案缺占位符（比如 key 未命中退回 key 本身）时，把首个参数追加到末尾，
        // 保证「哪个文件缺失」这类关键信息一定出现在消息里，不会只剩一句通用提示
        if (args != null && args.length > 0 && !text.contains(String.valueOf(args[0]))) {
            text = text + String.valueOf(args[0]);
        }
        return text;
    }

    /**
     * 工作空间环境变量（独立方法便于单测替换：解析顺序才是被测对象，DB 不是）
     *
     * @param workspaceId 工作空间
     * @return 变量表（永不为 null）
     */
    protected Map<String, String> workspaceEnv(String workspaceId) {
        EnvironmentMapBuilder builder = this.workspaceEnvVarService.getEnv(workspaceId);
        return builder == null ? new LinkedHashMap<>() : builder.environment();
    }

    /**
     * 构建阶段「产物目录」提示值：取第一个启用的构建阶段配置的产物规则（对齐在线构建的 resultDirFile 语义）
     *
     * @param definition 定义
     * @return 逗号分隔的产物规则；没有则返回 `/`（整个工作区）
     */
    private String resultDirHint(PipelineDefinition definition) {
        if (definition == null || CollUtil.isEmpty(definition.getStages())) {
            return StrUtil.SLASH;
        }
        for (PipelineStageDef stage : definition.getStages()) {
            if (stage == null || !stage.enabled() || stage.getType() != PipelineStageType.BUILD) {
                continue;
            }
            Map<String, Object> config = stage.getConfig();
            Object outputs = config == null ? null : config.get("outputs");
            if (outputs == null) {
                continue;
            }
            if (outputs instanceof List) {
                String join = CollUtil.join((List<?>) outputs, ",");
                if (StrUtil.isNotBlank(join)) {
                    return join;
                }
            } else if (StrUtil.isNotBlank(String.valueOf(outputs))) {
                return String.valueOf(outputs);
            }
        }
        return StrUtil.SLASH;
    }

    /**
     * 解析附加环境变量文件（构建阶段的 `attachEnv`）
     * <p>
     * 语义与在线构建一致：逗号分隔的若干文件路径，相对阶段工作目录；文件中每行 `KEY=VALUE`。
     * 与旧实现的区别：**文件不存在时明确失败**，不再静默跳过（静默跳过会让构建以缺变量的方式跑出错误产物）。
     * </p>
     *
     * @param cwd       阶段工作目录
     * @param attachEnv 文件列表配置
     * @param log       日志出口（可为 null）
     * @return 变量表（永不为 null）
     */
    public Map<String, String> resolveAttachEnv(File cwd, String attachEnv, PipelineLog log) {
        Map<String, String> env = new LinkedHashMap<>();
        if (StrUtil.isBlank(attachEnv)) {
            return env;
        }
        for (String item : StrUtil.splitTrim(attachEnv, StrUtil.COMMA)) {
            File envFile = FileUtil.file(cwd, item);
            if (!FileUtil.isFile(envFile)) {
                throw new IllegalArgumentException(message("i18n.pipeline_attach_env_missing.7a21",
                    "附加环境变量文件不存在：{}（相对构建工作目录）", item));
            }
            env.putAll(StringUtil.parseEnvStr(normalize(FileUtil.readLines(envFile, CharsetUtil.CHARSET_UTF_8))));
        }
        if (log != null) {
            log.info(message("i18n.pipeline_attach_env_loaded.7a22",
                "读取附加环境变量文件 {}：{} 条", StrUtil.nullToEmpty(attachEnv), env.size()));
        }
        return env;
    }
}
