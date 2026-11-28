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

import lombok.Data;
import org.dromara.jpom.pipeline.hook.PipelineHookDef;
import org.dromara.jpom.pipeline.model.PipelineDefinition;
import org.dromara.jpom.pipeline.model.PipelineOptions;
import org.dromara.jpom.pipeline.model.PipelineSource;
import org.dromara.jpom.pipeline.model.PipelineStageDef;

import java.util.ArrayList;
import java.util.List;

/**
 * 一份 YAML 配置读出来的内容
 * <p>
 * 与 {@link PipelineDefinition} 的关系：结构完全一致，只是多带一个 {@code version} 与运行选项，
 * 目的是让「YAML 解析」这一步的产物能直接交给现有的 {@link PipelineDefinition#check()} 与引用校验，
 * 不再另写一套校验规则。
 * </p>
 * <p>
 * 不含名称与分组：它们是流水线的管理信息（列表页也在用），只由编辑页顶部表单维护，
 * 放进 YAML 会出现「导出的文件带名字、导入时又不该覆盖名字」的歧义字段。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
@Data
public class PipelineYamlDocument {

    /**
     * 结构版本
     */
    private Integer version = PipelineYamlCodec.CURRENT_VERSION;

    private List<PipelineSource> sources = new ArrayList<>();

    private List<PipelineStageDef> stages = new ArrayList<>();

    private List<PipelineHookDef> hooks = new ArrayList<>();

    private PipelineOptions options = new PipelineOptions();

    /**
     * @return 转换后的流水线定义（交给现有校验与存储）
     */
    public PipelineDefinition definition() {
        PipelineDefinition definition = new PipelineDefinition();
        definition.setSchemaVersion(this.version == null ? PipelineYamlCodec.CURRENT_VERSION : this.version);
        definition.setSources(this.sources == null ? new ArrayList<>() : this.sources);
        definition.setStages(this.stages == null ? new ArrayList<>() : this.stages);
        definition.setHooks(this.hooks == null ? new ArrayList<>() : this.hooks);
        return definition;
    }
}
