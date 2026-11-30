/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You may use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.pipeline.engine;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.pipeline.model.PipelineOptions;
import org.dromara.jpom.util.AntPathUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 差异构建守卫（对齐在线构建的 checkRepositoryDiff + 路径过滤）
 * <p>
 * 只做判定，不碰 git 与文件系统：变更文件由调用方传入 provider（拿不到时返回 null），
 * 判定规则因此可以确定性单测——真跑一次流水线验证「该跳过时跳没跳」代价太高。
 * </p>
 * <p>
 * 判定顺序：未开启 → 跑；没有上次成功记录 → 跑；源集合不同 → 跑；提交全等 → 跳过；
 * 有变更但不匹配路径规则 → 跳过；拿不到变更文件 → **跑**（宁可多构建一次，不能漏构建）。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public final class PipelineDiffGuard {

    private PipelineDiffGuard() {
    }

    /**
     * 判定结果
     */
    public static final class Decision {
        private final boolean skip;
        private final String message;

        Decision(boolean skip, String message) {
            this.skip = skip;
            this.message = message;
        }

        public boolean skip() {
            return skip;
        }

        public String message() {
            return message;
        }
    }

    /**
     * 判定本次是否跳过构建
     *
     * @param options              流水线选项
     * @param currentCommits       本次各源实际提交
     * @param previousCommitsJson  上次成功运行的提交 JSON（可为空）
     * @param changedFilesProvider 给定源 id 与新旧提交返回变更文件（相对仓库根，以 / 开头）；拿不到返回 null
     * @return 判定结果
     */
    public static Decision decide(PipelineOptions options, Map<String, String> currentCommits,
                                  String previousCommitsJson,
                                  Function<ChangeQuery, List<String>> changedFilesProvider) {
        if (options == null || !options.diffEnabled()) {
            return new Decision(false, StrUtil.EMPTY);
        }
        if (CollUtil.isEmpty(currentCommits)) {
            return new Decision(false, StrUtil.EMPTY);
        }
        JSONObject previous = parse(previousCommitsJson);
        if (previous.isEmpty()) {
            return new Decision(false, "no-previous-run");
        }
        if (!previous.keySet().equals(currentCommits.keySet())) {
            // 源增删改：已经没有可比基线，直接构建
            return new Decision(false, "sources-changed");
        }
        List<ChangeQuery> changes = new ArrayList<>();
        for (Map.Entry<String, String> entry : currentCommits.entrySet()) {
            String before = previous.getString(entry.getKey());
            if (!StrUtil.equals(before, entry.getValue())) {
                changes.add(new ChangeQuery(entry.getKey(), before, entry.getValue()));
            }
        }
        if (changes.isEmpty()) {
            return new Decision(true, "no-commit-change");
        }
        boolean filter = StrUtil.isNotBlank(options.getDiffIncludePath()) || StrUtil.isNotBlank(options.getDiffExcludePath());
        if (!filter) {
            return new Decision(false, StrUtil.EMPTY);
        }
        boolean matched = false;
        for (ChangeQuery change : changes) {
            List<String> files = changedFilesProvider == null ? null : changedFilesProvider.apply(change);
            if (files == null) {
                // 取不到变更列表：按「有变更」处理，绝不因取数失败而跳过构建
                return new Decision(false, "changed-files-unavailable");
            }
            for (String file : files) {
                if (AntPathUtil.matchDiffPath(file, options.getDiffIncludePath(), options.getDiffExcludePath())) {
                    matched = true;
                    break;
                }
            }
            if (matched) {
                break;
            }
        }
        return matched ? new Decision(false, StrUtil.EMPTY) : new Decision(true, "changed-outside-watch-scope");
    }

    private static JSONObject parse(String json) {
        if (StrUtil.isBlank(json)) {
            return new JSONObject();
        }
        try {
            JSONObject object = JSON.parseObject(json);
            return object == null ? new JSONObject() : object;
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /**
     * 变更查询参数
     */
    public static final class ChangeQuery {
        private final String sourceId;
        private final String before;
        private final String after;

        public ChangeQuery(String sourceId, String before, String after) {
            this.sourceId = sourceId;
            this.before = before;
            this.after = after;
        }

        public String sourceId() {
            return sourceId;
        }

        public String before() {
            return before;
        }

        public String after() {
            return after;
        }
    }
}
