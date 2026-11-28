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

import lombok.Getter;
import org.yaml.snakeyaml.error.Mark;

/**
 * YAML 配置读写失败
 * <p>
 * 必须带位置：用户面对的是几十到几百行文本，只回一句「格式错误」等于让他自己逐行找。
 * 行号/列号从 1 开始，取不到时为 0（例如整份内容为空）。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
@Getter
public class PipelineYamlException extends IllegalArgumentException {

    /**
     * 提示文案的 i18n key
     */
    private final String key;
    /**
     * 具体细节（键名、类型名、父提示），拼在文案后面
     */
    private final String detail;
    /**
     * 出问题位置的路径，例如 {@code stages[1].run}
     */
    private final String path;
    /**
     * 行号（1 起，0 表示未知）
     */
    private final int line;
    /**
     * 列号（1 起，0 表示未知）
     */
    private final int column;

    public PipelineYamlException(String key, String detail, String path, int line, int column) {
        super(key + (detail == null ? "" : ":" + detail) + (line > 0 ? "@" + line + ":" + column : ""));
        this.key = key;
        this.detail = detail;
        this.path = path == null ? "" : path;
        this.line = line;
        this.column = column;
    }

    /**
     * 按节点位置构造
     *
     * @param key    文案 key
     * @param detail 细节
     * @param path   路径
     * @param mark   节点位置（可为空）
     * @return 异常
     */
    public static PipelineYamlException at(String key, String detail, String path, Mark mark) {
        if (mark == null) {
            return new PipelineYamlException(key, detail, path, 0, 0);
        }
        return new PipelineYamlException(key, detail, path, mark.getLine() + 1, mark.getColumn() + 1);
    }
}
