/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.whitelist;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 授权解析规则（纯函数，便于单测覆盖）。
 * <p>
 * 四条规则：
 * 1. 作用域优先级 `MACHINE > GROUP > SPACE > GLOBAL`；
 * 2. `ADD` 取并集，`MACHINE` 级 `OVERRIDE` 取代该用途下所有低优先级条目；
 * 3. 目录授权按「路径相等」判定（与插件端 `checkPath` 一致，不做父子包含）；
 * 4. 同一台机器上所有空间授权的目录并集必须两两无父子关系，否则视为冲突并给出可执行建议。
 * </p>
 *
 * @author jpom
 * @since 2.11.17
 */
public final class WhitelistRules {

    private WhitelistRules() {
    }

    /**
     * 按优先级解析条目：覆盖型优先，其余取并集
     *
     * @param entries 同用途的全部条目
     * @return 生效条目
     */
    public static List<WhitelistEntry> applyPriority(List<WhitelistEntry> entries) {
        if (CollUtil.isEmpty(entries)) {
            return new ArrayList<>();
        }
        // 覆盖型：取优先级最高的那一层，作为该用途的唯一来源
        WhitelistEntry overrideTop = null;
        for (WhitelistEntry entry : entries) {
            if (!entry.override()) {
                continue;
            }
            if (overrideTop == null || entry.scopePriority() > overrideTop.scopePriority()) {
                overrideTop = entry;
            }
        }
        if (overrideTop != null) {
            List<WhitelistEntry> result = new ArrayList<>();
            for (WhitelistEntry entry : entries) {
                if (entry.override() || entry.scopePriority() >= overrideTop.scopePriority()) {
                    result.add(entry);
                }
            }
            return distinct(result);
        }
        return distinct(entries);
    }

    /**
     * 去重（同值只保留优先级最高的一条）
     *
     * @param entries 条目
     * @return 去重结果
     */
    public static List<WhitelistEntry> distinct(List<WhitelistEntry> entries) {
        Map<String, WhitelistEntry> map = new LinkedHashMap<>();
        for (WhitelistEntry entry : entries) {
            String key = StrUtil.nullToEmpty(entry.getValue());
            WhitelistEntry exists = map.get(key);
            if (exists == null || entry.scopePriority() > exists.scopePriority()) {
                map.put(key, entry);
            }
        }
        return new ArrayList<>(map.values());
    }

    /**
     * 判断路径是否在授权列表内（路径相等，与插件端语义一致）
     *
     * @param entries 条目
     * @param path    待校验路径
     * @return true 已授权
     */
    public static boolean containsPath(List<WhitelistEntry> entries, String path) {
        if (CollUtil.isEmpty(entries) || StrUtil.isEmpty(path)) {
            return false;
        }
        File target = FileUtil.file(path);
        for (WhitelistEntry entry : entries) {
            if (StrUtil.isEmpty(entry.getValue())) {
                continue;
            }
            if (FileUtil.pathEquals(FileUtil.file(entry.getValue()), target)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 找出与新条目存在父子关系的既有条目
     *
     * @param exists   机器上已占用的条目（跨工作空间并集）
     * @param newValue 新条目
     * @return 冲突条目（空表示无冲突）
     */
    public static List<WhitelistEntry> findConflicts(List<WhitelistEntry> exists, String newValue) {
        if (CollUtil.isEmpty(exists) || StrUtil.isEmpty(newValue)) {
            return new ArrayList<>();
        }
        File newFile = FileUtil.file(FileUtil.normalize(newValue));
        return exists.stream().filter(entry -> {
            if (StrUtil.isEmpty(entry.getValue())) {
                return false;
            }
            File existsFile = FileUtil.file(FileUtil.normalize(entry.getValue()));
            return FileUtil.pathEquals(existsFile, newFile) || FileUtil.isSub(newFile, existsFile) || FileUtil.isSub(existsFile, newFile);
        }).collect(Collectors.toList());
    }

    /**
     * 只找「父子包含」冲突（同值不算冲突：多空间各自授权同一目录是合法且常见的）
     *
     * @param exists   既有条目
     * @param newValue 新值
     * @return 冲突条目
     */
    public static List<WhitelistEntry> findContainmentConflicts(List<WhitelistEntry> exists, String newValue) {
        if (CollUtil.isEmpty(exists) || StrUtil.isEmpty(newValue)) {
            return new ArrayList<>();
        }
        File newFile = FileUtil.file(FileUtil.normalize(newValue));
        return exists.stream().filter(entry -> {
            if (StrUtil.isEmpty(entry.getValue())) {
                return false;
            }
            File existsFile = FileUtil.file(FileUtil.normalize(entry.getValue()));
            if (FileUtil.pathEquals(existsFile, newFile)) {
                // 同一条目录在多空间各自授权是合法的，不算冲突
                return false;
            }
            return FileUtil.isSub(newFile, existsFile) || FileUtil.isSub(existsFile, newFile);
        }).collect(Collectors.toList());
    }

    /**
     * 从候选值里挑出「本次新增」的值（已存在的值不算新增）
     * <p>
     * 存量部署里可能原本就存在跨空间父子目录：用户再次保存同一组值时不能被冲突检查挡住，
     * 否则连「改个备注 / 原样再提交一次」都会失败，等于把既有数据锁死。
     * </p>
     *
     * @param candidates 本次提交的值
     * @param existing   已经存在的值
     * @return 新增的值（去重、去空）
     */
    public static List<String> newValues(List<String> candidates, List<String> existing) {
        List<String> result = new ArrayList<>();
        if (CollUtil.isEmpty(candidates)) {
            return result;
        }
        for (String candidate : candidates) {
            if (StrUtil.isEmpty(candidate)) {
                continue;
            }
            if (existing != null && existing.contains(candidate)) {
                continue;
            }
            if (!result.contains(candidate)) {
                result.add(candidate);
            }
        }
        return result;
    }

    /**
     * 生成可执行的冲突建议。
     * <p>
     * 三种模板：新条目是子目录 / 新条目是父目录 / 同后缀不同编码。文案要能直接照着改。
     * </p>
     *
     * @param newValue   新条目
     * @param usage      用途
     * @param conflicts  冲突条目
     * @param ownerLabel 空间/机器标签（用于说明冲突方）
     * @return 建议文案，无冲突返回 null
     */
    public static String suggestion(String newValue, String usage, List<WhitelistEntry> conflicts, Function<WhitelistEntry, String> ownerLabel) {
        if (CollUtil.isEmpty(conflicts)) {
            return null;
        }
        WhitelistEntry first = conflicts.get(0);
        String owner = ownerLabel == null ? StrUtil.nullToEmpty(first.getWorkspaceId()) : ownerLabel.apply(first);
        String existsValue = StrUtil.nullToEmpty(first.getValue());
        if (WhitelistConst.USAGE_FILE_EDIT_SUFFIX.equals(usage)) {
            return StrUtil.format("与【{}】的 {} 冲突：同一台机器上同一后缀只能有一种编码，请统一编码，或改用不同后缀。", owner, existsValue);
        }
        File newFile = FileUtil.file(FileUtil.normalize(newValue));
        File existsFile = FileUtil.file(FileUtil.normalize(existsValue));
        if (FileUtil.pathEquals(newFile, existsFile)) {
            return StrUtil.format("与【{}】的 {} 重复：同一台机器上同一条授权只需要配一次，请直接复用该条目。", owner, existsValue);
        }
        // FileUtil.isSub(parent, child)：第一个参数是父目录。新值是既有目录的子目录 → 已在授权范围内
        if (FileUtil.isSub(existsFile, newFile)) {
            return StrUtil.format("与【{}】的 {} 冲突：新值 {} 是它的子目录，请改到与 {} 并列的独立目录（例如 {}），或先把【{}】收敛到子目录。",
                owner, existsValue, newValue, existsValue, siblingSuggestion(existsValue), owner);
        }
        return StrUtil.format("与【{}】的 {} 冲突：新增的父目录会覆盖该子目录授权，请改到并列的独立目录（例如 {}），或先确认【{}】已完成迁移。",
            owner, existsValue, siblingSuggestion(newValue), owner);
    }

    /**
     * 给出一个并列目录建议：把被冲突路径的最后一级替换为 -b 后缀。
     * <p>
     * 必须基于「被挡住的那条路径」而不是新值：新值是子目录时，按新值加 -b 仍然落在父目录内，等于没改。
     * </p>
     *
     * @param conflictPath 被挡住的路径
     * @return 建议路径
     */
    static String siblingSuggestion(String conflictPath) {
        String normalized = FileUtil.normalize(StrUtil.nullToEmpty(conflictPath));
        String name = FileUtil.getName(normalized);
        if (StrUtil.isEmpty(name)) {
            return normalized + "-b";
        }
        String parent = FileUtil.getParent(normalized, 1);
        return FileUtil.normalize(StrUtil.format("{}/{}-b", parent, name));
    }
}
