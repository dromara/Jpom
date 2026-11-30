/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.ref;

/**
 * 流水线可能引用的实体类型
 * <p>
 * 每种类型对应一个 {@link PipelineReferenceProvider} 实现。类型只用于在删除入口表达「我要检查哪一类引用」，
 * 具体的提取与存在性判断都在实现类里，调用方不感知流水线 JSON 结构。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public enum PipelineReferenceKind {

    /**
     * 代码仓库
     */
    REPOSITORY("i18n.pipeline_ref_kind_repository.8e01"),
    /**
     * 构建节点
     */
    NODE("i18n.pipeline_ref_kind_node.8e02"),
    /**
     * 节点项目
     */
    PROJECT("i18n.pipeline_ref_kind_project.8e03"),
    /**
     * SSH 条目
     */
    SSH("i18n.pipeline_ref_kind_ssh.8e04"),
    /**
     * SSH 项目
     */
    SSH_PROJECT("i18n.pipeline_ref_kind_ssh_project.8e05"),
    /**
     * 节点分发项目
     */
    OUTGIVING("i18n.pipeline_ref_kind_outgiving.8e06"),
    /**
     * 脚本
     */
    SCRIPT("i18n.pipeline_ref_kind_script.8e07"),
    /**
     * 脚本库
     */
    SCRIPT_LIBRARY("i18n.pipeline_ref_kind_script_library.8e08"),
    ;

    private final String labelKey;

    PipelineReferenceKind(String labelKey) {
        this.labelKey = labelKey;
    }

    public String labelKey() {
        return labelKey;
    }
}
