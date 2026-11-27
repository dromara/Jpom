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
import org.dromara.jpom.JpomApplication;
import org.dromara.jpom.util.ApacheExecUtil;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 命令执行：Apache commons-exec 通道（构建阶段 {@code commandExecMode=apache_exec}）
 * <p>
 * 在线构建里这个方式用于个别对 shell 包装敏感的脚本（输出按行泵送、退出码由 commons-exec 给出）。
 * 流水线复用同一个 {@link ApacheExecUtil}，不另写进程管理；取消仍通过进程回调交给运行上下文杀进程树。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
@Service
public class ApacheExecPipelineCommandRunner implements PipelineCommandRunner {

    @Override
    public String mode() {
        return "apache_exec";
    }

    @Override
    public int run(File workDir, Map<String, String> env, String script, Consumer<String> lineSink,
                   Consumer<Process> processSink) {
        return JpomApplication.getInstance().execScript(script, file -> {
            try {
                return ApacheExecUtil.exec("pipeline-" + file.getName(), file, workDir, env,
                    StrUtil.EMPTY, lineSink, processSink);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }
}
