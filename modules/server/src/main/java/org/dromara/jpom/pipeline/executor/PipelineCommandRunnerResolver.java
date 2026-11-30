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

import cn.hutool.core.util.StrUtil;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 命令执行方式装配点
 * <p>
 * 构建/命令阶段只写「我要用哪种方式」，实际实现由这里按 {@link PipelineCommandRunner#mode()} 查表：
 * 新增一种执行方式＝新增实现类（Spring 自动收集），执行器零改动。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
@Component
public class PipelineCommandRunnerResolver {

    /**
     * 默认方式码
     */
    public static final String DEFAULT_MODE = "default";

    private final Map<String, PipelineCommandRunner> runners = new LinkedHashMap<>();

    public PipelineCommandRunnerResolver(List<PipelineCommandRunner> list) {
        if (list != null) {
            for (PipelineCommandRunner runner : list) {
                this.runners.put(StrUtil.emptyToDefault(runner.mode(), DEFAULT_MODE), runner);
            }
        }
    }

    /**
     * 按方式码取执行器
     *
     * @param mode 方式码（空/未知一律回落到 default，避免历史配置因拼写差异直接不可用）
     * @return 执行器；一个都没有时返回 null（调用方按失败处理，不静默跳过）
     */
    public PipelineCommandRunner resolve(String mode) {
        PipelineCommandRunner runner = this.runners.get(StrUtil.emptyToDefault(StrUtil.trim(mode), DEFAULT_MODE));
        if (runner != null) {
            return runner;
        }
        runner = this.runners.get(DEFAULT_MODE);
        if (runner != null) {
            return runner;
        }
        // 兜底：一个都没按默认方式注册时，取任意已注册实现（宁可执行得不够"优选"，也不要整条流水线不可用）
        return this.runners.isEmpty() ? null : this.runners.values().iterator().next();
    }

    /**
     * @param mode 方式码
     * @return 是否存在该方式
     */
    public boolean exists(String mode) {
        return this.runners.containsKey(StrUtil.trimToEmpty(mode));
    }
}
