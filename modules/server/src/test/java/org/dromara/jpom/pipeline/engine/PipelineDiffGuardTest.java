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

import com.alibaba.fastjson2.JSON;
import org.dromara.jpom.pipeline.model.PipelineOptions;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 差异构建判定测试
 * <p>
 * 锁住的契约：未开启/无基线/拿不到变更列表一律**构建**（宁可多构建，不能漏构建）；
 * 提交全等或变更落在观察范围外才跳过。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public class PipelineDiffGuardTest {

    private Map<String, String> commits(String commit) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("backend", commit);
        return map;
    }

    private PipelineOptions options(boolean enabled, String include, String exclude) {
        PipelineOptions options = new PipelineOptions();
        options.setCheckRepositoryDiff(enabled);
        options.setDiffIncludePath(include);
        options.setDiffExcludePath(exclude);
        return options;
    }

    @Test
    public void shouldRunWhenDisabled() {
        PipelineDiffGuard.Decision decision = PipelineDiffGuard.decide(options(false, null, null),
            commits("b"), JSON.toJSONString(commits("a")), change -> null);
        Assertions.assertFalse(decision.skip());
    }

    @Test
    public void shouldRunWithoutBaseline() {
        PipelineDiffGuard.Decision decision = PipelineDiffGuard.decide(options(true, null, null),
            commits("b"), null, change -> null);
        Assertions.assertFalse(decision.skip());
    }

    @Test
    public void shouldSkipWhenCommitsEqual() {
        PipelineDiffGuard.Decision decision = PipelineDiffGuard.decide(options(true, null, null),
            commits("a"), JSON.toJSONString(commits("a")), change -> null);
        Assertions.assertTrue(decision.skip());
        Assertions.assertEquals("no-commit-change", decision.message());
    }

    @Test
    public void shouldRunWhenCommitChangedWithoutPathFilter() {
        PipelineDiffGuard.Decision decision = PipelineDiffGuard.decide(options(true, null, null),
            commits("b"), JSON.toJSONString(commits("a")), change -> Arrays.asList("/README.md"));
        Assertions.assertFalse(decision.skip());
    }

    @Test
    public void shouldSkipWhenChangesOutsideWatchScope() {
        PipelineDiffGuard.Decision decision = PipelineDiffGuard.decide(options(true, "/modules/server/**,/pom.xml", null),
            commits("b"), JSON.toJSONString(commits("a")), change -> Arrays.asList("/README.md", "/docs/a.md"));
        Assertions.assertTrue(decision.skip());
        Assertions.assertEquals("changed-outside-watch-scope", decision.message());
    }

    @Test
    public void shouldRunWhenChangesMatchWatchScope() {
        PipelineDiffGuard.Decision decision = PipelineDiffGuard.decide(options(true, "/modules/server/**", null),
            commits("b"), JSON.toJSONString(commits("a")), change -> Arrays.asList("/README.md", "/modules/server/A.java"));
        Assertions.assertFalse(decision.skip());
    }

    @Test
    public void shouldRunWhenChangedFilesUnavailable() {
        PipelineDiffGuard.Decision decision = PipelineDiffGuard.decide(options(true, "/modules/server/**", null),
            commits("b"), JSON.toJSONString(commits("a")), change -> null);
        Assertions.assertFalse(decision.skip());
        Assertions.assertEquals("changed-files-unavailable", decision.message());
    }

    @Test
    public void shouldRunWhenSourceSetChanged() {
        Map<String, String> previous = new LinkedHashMap<>();
        previous.put("backend", "a");
        previous.put("frontend", "a");
        PipelineDiffGuard.Decision decision = PipelineDiffGuard.decide(options(true, null, null),
            commits("a"), JSON.toJSONString(previous), change -> Arrays.asList());
        Assertions.assertFalse(decision.skip());
        Assertions.assertEquals("sources-changed", decision.message());
    }
}
