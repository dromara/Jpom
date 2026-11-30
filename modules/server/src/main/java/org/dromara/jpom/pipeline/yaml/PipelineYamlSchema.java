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

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.pipeline.model.PipelineStageType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * YAML 配置键表（解析与生成共用一张表）
 * <p>
 * 键名与引擎里的 {@code config} 键完全一致，不再做二次命名映射：界面、JSON、YAML 三处看到的是同一个名字。
 * 新增一个配置项＝在对应表里加一行，解析（带类型与别名）和生成（按同一顺序）同时生效，
 * 不会出现「能读不能写」或「写出去读不回来」的单边实现。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public final class PipelineYamlSchema {

    /**
     * 约定的配置文件名（从仓库导入时的默认路径）
     */
    public static final String FILE_NAME = "pipeline.yml";

    public static final String KEY_VERSION = "version";
    public static final String KEY_SOURCES = "sources";
    public static final String KEY_STAGES = "stages";
    public static final String KEY_HOOKS = "hooks";
    public static final String KEY_OPTIONS = "options";
    /**
     * 类型相关的原始配置（阶段平铺键没覆盖到的部分走这里，保证信息不丢）
     */
    public static final String KEY_CONFIG = "config";
    public static final String KEY_TARGETS = "targets";

    /**
     * 顶层允许出现的键
     */
    public static final List<String> ROOT_KEYS = Collections.unmodifiableList(
        Arrays.asList(KEY_VERSION, KEY_SOURCES, KEY_STAGES, KEY_HOOKS, KEY_OPTIONS));

    /**
     * 值类型：按表声明解析，不依赖 YAML 自动类型推断
     * <p>
     * 自动推断有两个坑：{@code 0012} 会被当八进制、{@code no} 会被当 false。标识类字段（仓库 ID、节点 ID）
     * 一旦被推断成数字就会变形，所以这些键统一按 {@link #STRING} 取原始文本。
     * </p>
     */
    public enum ValueType {
        /**
         * 字符串（取 YAML 中的原始文本，不做类型推断）
         */
        STRING,
        /**
         * 布尔（true/false/yes/no/on/off/1/0）
         */
        BOOLEAN,
        /**
         * 整数
         */
        INTEGER,
        /**
         * 字符串列表
         */
        STRING_LIST,
        /**
         * 键值对
         */
        MAP,
        /**
         * 原样保留（不校验类型）
         */
        ANY
    }

    /**
     * 一个配置键
     */
    public static final class Key {
        private final String name;
        private final ValueType type;
        private final List<String> aliases;

        private Key(String name, ValueType type, String... aliases) {
            this.name = name;
            this.type = type;
            this.aliases = aliases == null ? Collections.emptyList() : Collections.unmodifiableList(Arrays.asList(aliases));
        }

        public String name() {
            return name;
        }

        public ValueType type() {
            return type;
        }

        public List<String> aliases() {
            return aliases;
        }
    }

    private static Key key(String name, ValueType type, String... aliases) {
        return new Key(name, type, aliases);
    }

    /**
     * 仓库源
     */
    public static final List<Key> SOURCE_KEYS = Collections.unmodifiableList(Arrays.asList(
        key("id", ValueType.STRING),
        key("repoId", ValueType.STRING, "repo"),
        key("ref", ValueType.STRING),
        key("mount", ValueType.STRING),
        key("cloneDepth", ValueType.INTEGER)
    ));

    /**
     * 阶段公共键（映射到阶段模型字段，不进 {@code config}）
     */
    public static final List<Key> STAGE_META_KEYS = Collections.unmodifiableList(Arrays.asList(
        key("id", ValueType.STRING),
        key("name", ValueType.STRING),
        key("type", ValueType.STRING),
        key("enabled", ValueType.BOOLEAN),
        key("failFast", ValueType.BOOLEAN)
    ));

    /**
     * 发布目标
     * <p>
     * {@code method} / {@code id} / {@code from} 是目标本身的字段，其余键都属于目标附加配置
     * （与界面里每种发布方式的下拉、输入一一对应），读写都不丢字段。
     * </p>
     */
    public static final List<Key> TARGET_KEYS = Collections.unmodifiableList(Arrays.asList(
        key("method", ValueType.INTEGER),
        key("id", ValueType.STRING),
        key("from", ValueType.STRING),
        key("afterOpt", ValueType.INTEGER),
        key("projectSecondaryDirectory", ValueType.STRING, "secondaryDirectory"),
        key("projectUploadCloseFirst", ValueType.BOOLEAN, "closeFirst"),
        key("releasePath", ValueType.STRING),
        key("releaseFtpPath", ValueType.STRING),
        key("releaseBeforeCommand", ValueType.STRING, "beforeCommand"),
        key("releaseCommand", ValueType.STRING, "afterCommand"),
        key("clearOld", ValueType.BOOLEAN),
        key("diffSync", ValueType.BOOLEAN),
        key("versionSnapshot", ValueType.BOOLEAN),
        key("versionKeepCount", ValueType.INTEGER),
        key("fileStorageKeepDay", ValueType.INTEGER),
        key("aliasCode", ValueType.STRING),
        key("fromTag", ValueType.STRING),
        key("dockerfile", ValueType.STRING),
        key("dockerTag", ValueType.STRING),
        key("dockerBuildArgs", ValueType.STRING),
        key("dockerImagesLabels", ValueType.STRING),
        key("dockerImagesNetworkMode", ValueType.STRING),
        key("dockerSwarmId", ValueType.STRING),
        key("dockerSwarmServiceName", ValueType.STRING),
        key("pushToRepository", ValueType.BOOLEAN),
        key("pushToRepositoryAfterDelete", ValueType.BOOLEAN),
        key("dockerBuildPull", ValueType.BOOLEAN),
        key("dockerNoCache", ValueType.BOOLEAN),
        key("dockerTagIncrement", ValueType.BOOLEAN)
    ));

    /**
     * 目标附加配置里属于「目标本身字段」的三个键
     */
    public static final List<String> TARGET_BASE_KEYS = Collections.unmodifiableList(Arrays.asList("method", "id", "from"));

    /**
     * 构建 / 命令阶段共用的配置键
     */
    private static final List<Key> COMMAND_KEYS = Collections.unmodifiableList(Arrays.asList(
        key("cwd", ValueType.STRING),
        key("run", ValueType.STRING),
        key("executor", ValueType.STRING),
        key("env", ValueType.STRING),
        key("attachEnv", ValueType.STRING),
        key("commandExecMode", ValueType.STRING),
        key("failOnNonZero", ValueType.BOOLEAN),
        key("nodeId", ValueType.STRING),
        key("repoId", ValueType.STRING, "repo"),
        key("ref", ValueType.STRING),
        key("resultDirFile", ValueType.STRING),
        key("image", ValueType.STRING)
    ));

    private static final Map<PipelineStageType, List<Key>> STAGE_CONFIG_KEYS;

    static {
        Map<PipelineStageType, List<Key>> map = new EnumMap<>(PipelineStageType.class);
        map.put(PipelineStageType.BUILD, buildKeys());
        map.put(PipelineStageType.COMMAND, COMMAND_KEYS);
        map.put(PipelineStageType.RELEASE, releaseKeys());
        map.put(PipelineStageType.NOTIFY, notifyKeys());
        // 只有枚举、还没有执行器的类型不给平铺键：给出了就是「看着能配、跑起来必失败」
        map.put(PipelineStageType.APPROVAL, Collections.emptyList());
        STAGE_CONFIG_KEYS = Collections.unmodifiableMap(map);
    }

    private static List<Key> buildKeys() {
        List<Key> keys = new ArrayList<>(COMMAND_KEYS);
        keys.add(key("outputs", ValueType.STRING_LIST));
        return Collections.unmodifiableList(keys);
    }

    private static List<Key> releaseKeys() {
        return Collections.unmodifiableList(Arrays.asList(
            key("from", ValueType.STRING),
            key("parallel", ValueType.BOOLEAN),
            // 与阶段策略同名同值：界面里发布阶段这两个值本来就是同一个开关，YAML 不再造第二个名字
            key("failFast", ValueType.BOOLEAN),
            key("strictlyEnforce", ValueType.BOOLEAN),
            key("excludeReleaseAnt", ValueType.STRING),
            // targets 单独按目标键表解析（见 PipelineYamlCodec#readTargets），这里只登记键名
            key("targets", ValueType.ANY)
        ));
    }

    private static List<Key> notifyKeys() {
        return Collections.unmodifiableList(Arrays.asList(
            key("scripts", ValueType.STRING_LIST),
            key("event", ValueType.STRING)
        ));
    }

    /**
     * 事件钩子
     */
    public static final List<Key> HOOK_KEYS = Collections.unmodifiableList(Arrays.asList(
        key("type", ValueType.STRING),
        key("enabled", ValueType.BOOLEAN),
        key("events", ValueType.STRING_LIST),
        key("scriptId", ValueType.STRING),
        key("url", ValueType.STRING),
        key("method", ValueType.STRING),
        key("bodyType", ValueType.STRING),
        key("headers", ValueType.STRING)
    ));

    /**
     * 运行选项
     */
    public static final List<Key> OPTION_KEYS = Collections.unmodifiableList(Arrays.asList(
        key("autoBuildCron", ValueType.STRING, "cron"),
        key("checkRepositoryDiff", ValueType.BOOLEAN, "diffBuild"),
        key("diffIncludePath", ValueType.STRING),
        key("diffExcludePath", ValueType.STRING),
        key("cacheBuild", ValueType.BOOLEAN),
        key("saveBuildFile", ValueType.BOOLEAN),
        key("resultKeepDay", ValueType.INTEGER),
        key("resultKeepCount", ValueType.INTEGER),
        key("maxHistoryCount", ValueType.INTEGER)
    ));

    private PipelineYamlSchema() {
    }

    /**
     * 某类型的阶段可用的平铺配置键
     *
     * @param type 阶段类型
     * @return 键表（未知类型返回空表：只能用 {@code config} 原样配置）
     */
    public static List<Key> stageConfigKeys(PipelineStageType type) {
        if (type == null) {
            return Collections.emptyList();
        }
        List<Key> list = STAGE_CONFIG_KEYS.get(type);
        return list == null ? Collections.emptyList() : list;
    }

    /**
     * 建「键名/别名 → 键」的查找表
     *
     * @param keys 键表
     * @return 查找表
     */
    public static Map<String, Key> lookup(List<Key> keys) {
        Map<String, Key> map = new LinkedHashMap<>();
        for (Key item : keys) {
            map.put(item.name(), item);
            for (String alias : item.aliases()) {
                map.put(alias, item);
            }
        }
        return map;
    }

    /**
     * 可用键的可读清单（错误提示里点名，避免用户靠猜）
     *
     * @param keys 键表
     * @return 形如 {@code id, name, type, enabled, failFast}
     */
    public static String allowedText(List<Key> keys) {
        List<String> names = new ArrayList<>();
        for (Key item : keys) {
            names.add(item.name());
        }
        return CollUtil.join(names, ", ");
    }

    /**
     * 阶段可用的全部键（公共键 + 该类型的配置键 + {@code config}）
     *
     * @param type 阶段类型
     * @return 可读清单
     */
    public static String stageAllowedText(PipelineStageType type) {
        // 用有序集合去重：发布阶段的 failFast 同时属于阶段策略与发布配置，提示里列两遍会让人误以为写了两次
        Set<String> names = new LinkedHashSet<>();
        for (Key item : STAGE_META_KEYS) {
            names.add(item.name());
        }
        for (Key item : stageConfigKeys(type)) {
            names.add(item.name());
        }
        names.add(KEY_CONFIG);
        return StrUtil.join(", ", names);
    }
}
