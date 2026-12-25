/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.model;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.convert.Convert;
import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.build.DockerYmlDsl;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 阶段「必填项」校验（保存前调用）
 * <p>
 * 与前端编辑页的阶段校验是**同一套规则**：前端在表单里逐项提示并阻止保存，服务端在这里做同样的判定。
 * 只靠前端会留下「直接调接口写入半成品配置」的口子——这种数据打开编辑页后一保存就被拒，用户看到的是
 * 「数据莫名其妙存不住」。因此规则表只有一份，两侧文案 key 一一对应：
 * 前端 {@code i18n_pipeline_stage_invalid_*}，服务端 {@code i18n.pipeline_stage_*}。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public final class PipelineStageValidator {

    /**
     * 阶段名称（前端「阶段配置不完整」中的名称与标识）
     */
    public static final String KEY_NAME_REQUIRED = "i18n.pipeline_stage_name_required.4f21";
    /**
     * 构建/命令阶段的执行命令
     */
    public static final String KEY_COMMAND_REQUIRED = "i18n.pipeline_stage_command_required.4f22";
    /**
     * 节点构建缺少节点或仓库
     */
    public static final String KEY_NODE_REQUIRED = "i18n.pipeline_stage_node_required.4f23";
    /**
     * 容器构建缺少镜像
     */
    public static final String KEY_IMAGE_REQUIRED = "i18n.pipeline_stage_image_required.4f24";
    /**
     * 容器构建镜像名不合法（白名单之外，含换行/空格等）
     */
    public static final String KEY_IMAGE_INVALID = "i18n.pipeline_stage_image_invalid.4f28";
    /**
     * 发布阶段没有目标
     */
    public static final String KEY_TARGET_REQUIRED = "i18n.pipeline_stage_target_required.4f25";
    /**
     * 发布目标没有选择具体资产
     */
    public static final String KEY_TARGET_INVALID = "i18n.pipeline_stage_target_invalid.4f26";
    /**
     * 通知阶段没有脚本
     */
    public static final String KEY_NOTIFY_REQUIRED = "i18n.pipeline_stage_notify_required.4f27";
    /**
     * 审批阶段暂未开放（有枚举值、没有执行器）
     */
    public static final String KEY_APPROVAL_UNSUPPORTED = "i18n.pipeline_stage_approval_unsupported.7c03";

    private PipelineStageValidator() {
    }

    /**
     * 校验单个阶段
     *
     * @param stage 阶段定义
     * @throws PipelineValidateException 校验失败（带 i18n key 与阶段标识）
     */
    public static void check(PipelineStageDef stage) {
        if (stage == null) {
            throw new PipelineValidateException(KEY_NAME_REQUIRED, null);
        }
        if (StrUtil.isBlank(stage.getName())) {
            throw new PipelineValidateException(KEY_NAME_REQUIRED, label(stage));
        }
        Map<String, Object> config = stage.getConfig() == null ? new LinkedHashMap<>() : stage.getConfig();
        PipelineStageType type = stage.getType();
        if (type == PipelineStageType.BUILD || type == PipelineStageType.COMMAND) {
            checkCommand(stage, config);
        } else if (type == PipelineStageType.RELEASE) {
            checkTargets(stage, config);
        } else if (type == PipelineStageType.APPROVAL) {
            // 有枚举值没有执行器：放进来只会在运行到该阶段时失败，保存阶段就拦住
            throw new PipelineValidateException(KEY_APPROVAL_UNSUPPORTED, label(stage));
        } else if (type == PipelineStageType.NOTIFY) {
            if (CollUtil.isEmpty(asList(config.get("scripts")))) {
                throw new PipelineValidateException(KEY_NOTIFY_REQUIRED, label(stage));
            }
        }
    }

    private static void checkCommand(PipelineStageDef stage, Map<String, Object> config) {
        if (StrUtil.isBlank(str(config.get("run")))) {
            throw new PipelineValidateException(KEY_COMMAND_REQUIRED, label(stage));
        }
        String executor = StrUtil.emptyToDefault(str(config.get("executor")), "local");
        // 与 BuildStageExecutor 的运行期分派保持一致（大小写不敏感），避免大小写变体绕过保存期校验
        if (StrUtil.equalsIgnoreCase(executor, "node")) {
            // 节点构建必须有节点与仓库：缺一个都跑不起来，不能在运行期才发现
            if (StrUtil.isBlank(str(config.get("nodeId"))) || StrUtil.isBlank(str(config.get("repoId")))) {
                throw new PipelineValidateException(KEY_NODE_REQUIRED, label(stage));
            }
        } else if (StrUtil.equalsIgnoreCase(executor, "container")) {
            String image = str(config.get("image"));
            if (StrUtil.isBlank(image)) {
                throw new PipelineValidateException(KEY_IMAGE_REQUIRED, label(stage));
            }
            // image 会被用来查询/匹配 docker 镜像 tag：与在线构建 fromTag 同一白名单，
            // 禁止换行、空白、引号等字符（否则会被拼进 Docker 构建 DSL 注入任意顶层字段）
            try {
                DockerYmlDsl.validateFromTag(image);
            } catch (Exception e) {
                throw new PipelineValidateException(KEY_IMAGE_INVALID, label(stage));
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void checkTargets(PipelineStageDef stage, Map<String, Object> config) {
        Object raw = config.get("targets");
        List<Object> targets = asList(raw);
        if (CollUtil.isEmpty(targets)) {
            throw new PipelineValidateException(KEY_TARGET_REQUIRED, label(stage));
        }
        for (Object item : targets) {
            if (!(item instanceof Map)) {
                throw new PipelineValidateException(KEY_TARGET_INVALID, label(stage));
            }
            Map<String, Object> target = (Map<String, Object>) item;
            if (!targetReady(target)) {
                throw new PipelineValidateException(KEY_TARGET_INVALID, label(stage));
            }
        }
    }

    /**
     * 单个发布目标是否有可发布的落点（与前端 targetValid 同规则）
     *
     * @param target 目标配置
     * @return true 可用
     */
    public static boolean targetReady(Map<String, Object> target) {
        if (target == null) {
            return false;
        }
        int method = Convert.toInt(target.get("method"), -1);
        String id = str(target.get("id"));
        switch (method) {
            case 1:
            case 3:
            case 6:
            case 7:
                return StrUtil.isNotBlank(id);
            case 2:
                // 项目发布的目标 ID 是「节点:项目」，缺一段就发不出去
                String[] nodes = StrUtil.splitToArray(id, ':');
                return nodes.length == 2 && StrUtil.isNotBlank(nodes[0]) && StrUtil.isNotBlank(nodes[1]);
            case 4:
            case 5:
            case 8:
                // 本地命令 / Docker 镜像 / 文件中心：不依赖既有资产，地址与参数都可选
                return true;
            default:
                return false;
        }
    }

    private static String label(PipelineStageDef stage) {
        String name = stage.getName();
        String id = stage.getId();
        if (StrUtil.isNotBlank(name) && StrUtil.isNotBlank(id) && !StrUtil.equals(name, id)) {
            return name + "(" + id + ")";
        }
        return StrUtil.blankToDefault(name, StrUtil.nullToEmpty(id));
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> asList(Object value) {
        if (value instanceof Collection) {
            return new ArrayList<>((Collection<Object>) value);
        }
        return new ArrayList<>();
    }
}
