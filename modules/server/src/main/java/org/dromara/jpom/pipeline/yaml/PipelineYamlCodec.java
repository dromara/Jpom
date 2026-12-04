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
import cn.hutool.core.util.NumberUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSON;
import org.dromara.jpom.pipeline.hook.PipelineHookDef;
import org.dromara.jpom.pipeline.model.PipelineOptions;
import org.dromara.jpom.pipeline.model.PipelineSource;
import org.dromara.jpom.pipeline.model.PipelineStageDef;
import org.dromara.jpom.pipeline.model.PipelineStageType;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.Mark;
import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;
import org.yaml.snakeyaml.nodes.Tag;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 流水线 YAML 配置的读写（解析与生成只有这一份实现）
 * <p>
 * 模型仍是 {@link org.dromara.jpom.pipeline.model.PipelineDefinition}：YAML 只是同一份定义的另一种写法。
 * 因此这里不做「YAML 专用模型」，而是按 {@link PipelineYamlSchema} 的键表把文本映射成模型；
 * 生成方向走同一张表，保证「写得出去就读得回来」。
 * </p>
 * <p>
 * 解析用 SnakeYAML 的 compose 只建节点树、不实例化任何类：配置来自用户输入，任何按 tag 反射构造对象的路径都是攻击面。
 * 键名拼错、类型不符、键重复一律报错并给出行列与路径——YAML 最贵的错误是「写错了但被静默忽略」。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public final class PipelineYamlCodec {

    /**
     * 当前 YAML 结构版本
     */
    public static final int CURRENT_VERSION = 1;

    /**
     * 文本上限（1 MiB）：配置不是数据文件，超过这个量的内容基本是误粘贴
     */
    private static final int MAX_TEXT_LENGTH = 1024 * 1024;

    private static final String KEY_EMPTY = "i18n.pipeline_yaml_empty.7d01";
    private static final String KEY_SYNTAX = "i18n.pipeline_yaml_syntax_error.7d02";
    private static final String KEY_ROOT_TYPE = "i18n.pipeline_yaml_root_type.7d03";
    private static final String KEY_UNKNOWN_KEY = "i18n.pipeline_yaml_unknown_key.7d04";
    private static final String KEY_DUPLICATE_KEY = "i18n.pipeline_yaml_duplicate_key.7d05";
    private static final String KEY_VALUE_TYPE = "i18n.pipeline_yaml_value_type.7d06";
    private static final String KEY_TAG = "i18n.pipeline_yaml_tag_unsupported.7d07";
    private static final String KEY_STAGE_TYPE_UNKNOWN = "i18n.pipeline_yaml_stage_type_unknown.7d08";
    private static final String KEY_VERSION = "i18n.pipeline_yaml_version_unsupported.7d09";
    private static final String KEY_TOO_LONG = "i18n.pipeline_yaml_too_long.7d0a";
    private static final String KEY_STAGE_TYPE_REQUIRED = "i18n.pipeline_stage_type_required.6a3c";

    private static final String KEY_TYPE = "type";

    private PipelineYamlCodec() {
    }

    // ------------------------------------------------------------------ 解析

    /**
     * 解析 YAML 配置文本
     *
     * @param text YAML 文本
     * @return 解析结果（源 / 阶段 / 钩子 / 选项）
     * @throws PipelineYamlException 文本为空、语法错误、键名或类型不符
     */
    public static PipelineYamlDocument parse(String text) {
        if (StrUtil.isBlank(text)) {
            throw new PipelineYamlException(KEY_EMPTY, null, "", 0, 0);
        }
        if (text.length() > MAX_TEXT_LENGTH) {
            throw new PipelineYamlException(KEY_TOO_LONG, String.valueOf(text.length()), "", 0, 0);
        }
        Node root = compose(text);
        if (root == null || Tag.NULL == root.getTag()) {
            throw new PipelineYamlException(KEY_EMPTY, null, "", 0, 0);
        }
        checkTag(root, "");
        if (!(root instanceof MappingNode)) {
            throw PipelineYamlException.at(KEY_ROOT_TYPE, null, "", root.getStartMark());
        }
        PipelineYamlDocument document = new PipelineYamlDocument();
        Set<String> seen = new HashSet<>();
        for (NodeTuple tuple : ((MappingNode) root).getValue()) {
            String name = keyName(tuple, "");
            if (!seen.add(name)) {
                throw PipelineYamlException.at(KEY_DUPLICATE_KEY, name, name, tuple.getKeyNode().getStartMark());
            }
            String path = name;
            Node value = tuple.getValueNode();
            checkTag(value, path);
            if (PipelineYamlSchema.KEY_VERSION.equals(name)) {
                document.setVersion(intOf(value, path));
            } else if (PipelineYamlSchema.KEY_SOURCES.equals(name)) {
                document.setSources(readSources(value));
            } else if (PipelineYamlSchema.KEY_STAGES.equals(name)) {
                document.setStages(readStages(value));
            } else if (PipelineYamlSchema.KEY_HOOKS.equals(name)) {
                document.setHooks(readHooks(value));
            } else if (PipelineYamlSchema.KEY_OPTIONS.equals(name)) {
                document.setOptions(readOptions(value));
            } else {
                throw unknownKey(path, name, CollUtil.join(PipelineYamlSchema.ROOT_KEYS, ", "), tuple.getKeyNode());
            }
        }
        Integer version = document.getVersion();
        if (version != null && version > CURRENT_VERSION) {
            throw new PipelineYamlException(KEY_VERSION, String.valueOf(version), PipelineYamlSchema.KEY_VERSION, 0, 0);
        }
        return document;
    }

    private static Node compose(String text) {
        try {
            LoaderOptions loaderOptions = new LoaderOptions();
            loaderOptions.setCodePointLimit(MAX_TEXT_LENGTH * 4);
            // 锚点/别名在配置里几乎只会是粘贴事故；限制为 1 次，正常文档（0 次）不受影响
            loaderOptions.setMaxAliasesForCollections(1);
            Yaml yaml = new Yaml(new SafeConstructor(loaderOptions));
            return yaml.compose(new StringReader(text));
        } catch (YAMLException e) {
            // 语法错误的位置在 MarkedYAMLException 上；其它 YAML 异常只给原因
            Mark mark = e instanceof MarkedYAMLException ? ((MarkedYAMLException) e).getProblemMark() : null;
            throw PipelineYamlException.at(KEY_SYNTAX, firstLine(e.getMessage()), "", mark);
        }
    }

    private static String firstLine(String message) {
        String text = StrUtil.nullToEmpty(message);
        int index = text.indexOf('\n');
        return StrUtil.trim(index < 0 ? text : text.substring(0, index));
    }

    private static List<PipelineSource> readSources(Node node) {
        List<PipelineSource> list = new ArrayList<>();
        if (isEmptyNode(node)) {
            return list;
        }
        requireSequence(node, PipelineYamlSchema.KEY_SOURCES);
        Map<String, PipelineYamlSchema.Key> lookup = PipelineYamlSchema.lookup(PipelineYamlSchema.SOURCE_KEYS);
        int index = 0;
        for (Node item : ((SequenceNode) node).getValue()) {
            String path = PipelineYamlSchema.KEY_SOURCES + "[" + index + "]";
            checkTag(item, path);
            if (!(item instanceof MappingNode)) {
                throw PipelineYamlException.at(KEY_VALUE_TYPE, path, path, item.getStartMark());
            }
            Map<String, Object> flat = new LinkedHashMap<>();
            Set<String> seen = new HashSet<>();
            for (NodeTuple tuple : ((MappingNode) item).getValue()) {
                String name = keyName(tuple, path);
                String keyPath = path + "." + name;
                if (!seen.add(name)) {
                    throw PipelineYamlException.at(KEY_DUPLICATE_KEY, name, keyPath, tuple.getKeyNode().getStartMark());
                }
                PipelineYamlSchema.Key spec = lookup.get(name);
                if (spec == null) {
                    throw unknownKey(keyPath, name, PipelineYamlSchema.allowedText(PipelineYamlSchema.SOURCE_KEYS), tuple.getKeyNode());
                }
                flat.put(spec.name(), valueOf(tuple.getValueNode(), spec, keyPath));
            }
            list.add(toBean(flat, PipelineSource.class));
            index++;
        }
        return list;
    }

    private static List<PipelineStageDef> readStages(Node node) {
        List<PipelineStageDef> list = new ArrayList<>();
        if (isEmptyNode(node)) {
            return list;
        }
        requireSequence(node, PipelineYamlSchema.KEY_STAGES);
        Map<String, PipelineYamlSchema.Key> metaLookup = PipelineYamlSchema.lookup(PipelineYamlSchema.STAGE_META_KEYS);
        int index = 0;
        for (Node item : ((SequenceNode) node).getValue()) {
            String path = PipelineYamlSchema.KEY_STAGES + "[" + index + "]";
            checkTag(item, path);
            if (!(item instanceof MappingNode)) {
                throw PipelineYamlException.at(KEY_VALUE_TYPE, path, path, item.getStartMark());
            }
            List<NodeTuple> tuples = ((MappingNode) item).getValue();
            // 先解析类型：配置键的可用范围由类型决定，否则无法判断哪个键是「未知键」
            PipelineStageType type = null;
            for (NodeTuple tuple : tuples) {
                if (KEY_TYPE.equals(keyName(tuple, path))) {
                    type = stageType(tuple.getValueNode(), path + "." + KEY_TYPE);
                }
            }
            if (type == null) {
                throw PipelineYamlException.at(KEY_STAGE_TYPE_REQUIRED, path, path, item.getStartMark());
            }
            Map<String, PipelineYamlSchema.Key> configLookup = PipelineYamlSchema.lookup(PipelineYamlSchema.stageConfigKeys(type));
            Map<String, Object> meta = new LinkedHashMap<>();
            Map<String, Object> config = new LinkedHashMap<>();
            Set<String> seen = new HashSet<>();
            for (NodeTuple tuple : tuples) {
                String name = keyName(tuple, path);
                String keyPath = path + "." + name;
                if (!seen.add(name)) {
                    throw PipelineYamlException.at(KEY_DUPLICATE_KEY, name, keyPath, tuple.getKeyNode().getStartMark());
                }
                Node value = tuple.getValueNode();
                if (PipelineYamlSchema.KEY_CONFIG.equals(name)) {
                    config.putAll(nativeMap(value, keyPath));
                    continue;
                }
                PipelineYamlSchema.Key metaSpec = metaLookup.get(name);
                if (metaSpec != null) {
                    if (!KEY_TYPE.equals(metaSpec.name())) {
                        meta.put(metaSpec.name(), valueOf(value, metaSpec, keyPath));
                    }
                    continue;
                }
                PipelineYamlSchema.Key spec = configLookup.get(name);
                if (spec == null) {
                    throw unknownKey(keyPath, name, PipelineYamlSchema.stageAllowedText(type), tuple.getKeyNode());
                }
                if (PipelineYamlSchema.KEY_TARGETS.equals(spec.name())) {
                    config.put(spec.name(), readTargets(value, keyPath));
                    continue;
                }
                config.put(spec.name(), valueOf(value, spec, keyPath));
            }
            meta.put(KEY_TYPE, type.name());
            meta.put(PipelineYamlSchema.KEY_CONFIG, config);
            PipelineStageDef stage = toBean(meta, PipelineStageDef.class);
            if (type == PipelineStageType.RELEASE) {
                // 发布阶段的「失败即停」在引擎里读的是 config.failFast，与阶段策略是同一个开关，这里补一次避免两处不一致
                // 注意：toBean 反序列化出的 config 是新的 Map，必须写回阶段对象的 config 才生效
                stage.getConfig().put("failFast", stage.failFast());
            }
            list.add(stage);
            index++;
        }
        return list;
    }

    private static List<Object> readTargets(Node node, String path) {
        List<Object> list = new ArrayList<>();
        if (isEmptyNode(node)) {
            return list;
        }
        requireSequence(node, path);
        Map<String, PipelineYamlSchema.Key> lookup = PipelineYamlSchema.lookup(PipelineYamlSchema.TARGET_KEYS);
        int index = 0;
        for (Node item : ((SequenceNode) node).getValue()) {
            String itemPath = path + "[" + index + "]";
            checkTag(item, itemPath);
            if (!(item instanceof MappingNode)) {
                throw PipelineYamlException.at(KEY_VALUE_TYPE, itemPath, itemPath, item.getStartMark());
            }
            Map<String, Object> target = new LinkedHashMap<>();
            Map<String, Object> extra = new LinkedHashMap<>();
            Set<String> seen = new HashSet<>();
            for (NodeTuple tuple : ((MappingNode) item).getValue()) {
                String name = keyName(tuple, itemPath);
                String keyPath = itemPath + "." + name;
                if (!seen.add(name)) {
                    throw PipelineYamlException.at(KEY_DUPLICATE_KEY, name, keyPath, tuple.getKeyNode().getStartMark());
                }
                PipelineYamlSchema.Key spec = lookup.get(name);
                if (spec == null) {
                    throw unknownKey(keyPath, name, PipelineYamlSchema.allowedText(PipelineYamlSchema.TARGET_KEYS), tuple.getKeyNode());
                }
                if ("extra".equals(spec.name())) {
                    extra.putAll(nativeMap(tuple.getValueNode(), keyPath));
                    continue;
                }
                Object value = valueOf(tuple.getValueNode(), spec, keyPath);
                if (PipelineYamlSchema.TARGET_BASE_KEYS.contains(spec.name())) {
                    target.put(spec.name(), value);
                } else {
                    extra.put(spec.name(), value);
                }
            }
            if (!extra.isEmpty()) {
                target.put("extra", extra);
            }
            list.add(target);
            index++;
        }
        return list;
    }

    private static List<PipelineHookDef> readHooks(Node node) {
        List<PipelineHookDef> list = new ArrayList<>();
        if (isEmptyNode(node)) {
            return list;
        }
        requireSequence(node, PipelineYamlSchema.KEY_HOOKS);
        int index = 0;
        for (Node item : ((SequenceNode) node).getValue()) {
            String path = PipelineYamlSchema.KEY_HOOKS + "[" + index + "]";
            checkTag(item, path);
            list.add(toBean(readFlatMap(item, PipelineYamlSchema.HOOK_KEYS, path), PipelineHookDef.class));
            index++;
        }
        return list;
    }

    private static PipelineOptions readOptions(Node node) {
        if (isEmptyNode(node)) {
            return new PipelineOptions();
        }
        return toBean(readFlatMap(node, PipelineYamlSchema.OPTION_KEYS, PipelineYamlSchema.KEY_OPTIONS), PipelineOptions.class);
    }

    private static Map<String, Object> readFlatMap(Node node, List<PipelineYamlSchema.Key> keys, String path) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (isEmptyNode(node)) {
            return result;
        }
        if (!(node instanceof MappingNode)) {
            throw PipelineYamlException.at(KEY_VALUE_TYPE, path, path, node.getStartMark());
        }
        Map<String, PipelineYamlSchema.Key> lookup = PipelineYamlSchema.lookup(keys);
        Set<String> seen = new HashSet<>();
        for (NodeTuple tuple : ((MappingNode) node).getValue()) {
            String name = keyName(tuple, path);
            String keyPath = path + "." + name;
            if (!seen.add(name)) {
                throw PipelineYamlException.at(KEY_DUPLICATE_KEY, name, keyPath, tuple.getKeyNode().getStartMark());
            }
            PipelineYamlSchema.Key spec = lookup.get(name);
            if (spec == null) {
                throw unknownKey(keyPath, name, PipelineYamlSchema.allowedText(keys), tuple.getKeyNode());
            }
            result.put(spec.name(), valueOf(tuple.getValueNode(), spec, keyPath));
        }
        return result;
    }

    private static Object valueOf(Node node, PipelineYamlSchema.Key spec, String path) {
        checkTag(node, path);
        switch (spec.type()) {
            case STRING:
                return scalarText(node, path);
            case BOOLEAN:
                return booleanOf(node, path);
            case INTEGER:
                return intOf(node, path);
            case STRING_LIST:
                return stringListOf(node, path);
            case MAP:
                return nativeMap(node, path);
            default:
                return nativeValue(node, path);
        }
    }

    private static PipelineStageType stageType(Node node, String path) {
        String text = StrUtil.trimToEmpty(scalarText(node, path));
        if (StrUtil.isBlank(text)) {
            throw PipelineYamlException.at(KEY_STAGE_TYPE_REQUIRED, path, path, node.getStartMark());
        }
        try {
            return PipelineStageType.valueOf(text.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw PipelineYamlException.at(KEY_STAGE_TYPE_UNKNOWN, text, path, node.getStartMark());
        }
    }

    private static String scalarText(Node node, String path) {
        if (isEmptyNode(node)) {
            return null;
        }
        if (!(node instanceof ScalarNode)) {
            throw PipelineYamlException.at(KEY_VALUE_TYPE, path, path, node.getStartMark());
        }
        // 取原始文本而不是解析后的值：0012 这类标识一旦被当作数字就会变形
        return ((ScalarNode) node).getValue();
    }

    private static Boolean booleanOf(Node node, String path) {
        String text = scalarText(node, path);
        if (StrUtil.isBlank(text)) {
            return null;
        }
        String value = StrUtil.trim(text).toLowerCase(Locale.ROOT);
        if (StrUtil.equalsAny(value, "true", "yes", "on", "y", "1")) {
            return Boolean.TRUE;
        }
        if (StrUtil.equalsAny(value, "false", "no", "off", "n", "0")) {
            return Boolean.FALSE;
        }
        throw PipelineYamlException.at(KEY_VALUE_TYPE, path + " = " + text, path, node.getStartMark());
    }

    private static Integer intOf(Node node, String path) {
        String text = scalarText(node, path);
        if (StrUtil.isBlank(text)) {
            return null;
        }
        try {
            return Integer.valueOf(StrUtil.trim(text));
        } catch (NumberFormatException e) {
            throw PipelineYamlException.at(KEY_VALUE_TYPE, path + " = " + text, path, node.getStartMark());
        }
    }

    private static List<String> stringListOf(Node node, String path) {
        List<String> list = new ArrayList<>();
        if (isEmptyNode(node)) {
            return list;
        }
        if (!(node instanceof SequenceNode)) {
            throw PipelineYamlException.at(KEY_VALUE_TYPE, path, path, node.getStartMark());
        }
        int index = 0;
        for (Node item : ((SequenceNode) node).getValue()) {
            list.add(scalarText(item, path + "[" + index + "]"));
            index++;
        }
        return list;
    }

    private static Map<String, Object> nativeMap(Node node, String path) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (isEmptyNode(node)) {
            return result;
        }
        if (!(node instanceof MappingNode)) {
            throw PipelineYamlException.at(KEY_VALUE_TYPE, path, path, node.getStartMark());
        }
        Set<String> seen = new HashSet<>();
        for (NodeTuple tuple : ((MappingNode) node).getValue()) {
            String name = keyName(tuple, path);
            if (!seen.add(name)) {
                throw PipelineYamlException.at(KEY_DUPLICATE_KEY, name, path + "." + name, tuple.getKeyNode().getStartMark());
            }
            result.put(name, nativeValue(tuple.getValueNode(), path + "." + name));
        }
        return result;
    }

    private static Object nativeValue(Node node, String path) {
        checkTag(node, path);
        if (isEmptyNode(node)) {
            return null;
        }
        if (node instanceof MappingNode) {
            return nativeMap(node, path);
        }
        if (node instanceof SequenceNode) {
            List<Object> list = new ArrayList<>();
            int index = 0;
            for (Node item : ((SequenceNode) node).getValue()) {
                list.add(nativeValue(item, path + "[" + index + "]"));
                index++;
            }
            return list;
        }
        ScalarNode scalar = (ScalarNode) node;
        Tag tag = scalar.getTag();
        if (Tag.BOOL == tag) {
            return booleanOf(scalar, path);
        }
        if (Tag.INT == tag) {
            String text = StrUtil.trim(scalar.getValue());
            try {
                return Integer.valueOf(text);
            } catch (NumberFormatException e) {
                throw PipelineYamlException.at(KEY_VALUE_TYPE, path + " = " + text, path, node.getStartMark());
            }
        }
        if (Tag.FLOAT == tag) {
            String text = StrUtil.trim(scalar.getValue());
            try {
                return Double.valueOf(text);
            } catch (NumberFormatException e) {
                throw PipelineYamlException.at(KEY_VALUE_TYPE, path + " = " + text, path, node.getStartMark());
            }
        }
        return scalar.getValue();
    }

    private static boolean isEmptyNode(Node node) {
        return node == null || Tag.NULL == node.getTag();
    }

    private static void requireSequence(Node node, String path) {
        if (!(node instanceof SequenceNode)) {
            throw PipelineYamlException.at(KEY_VALUE_TYPE, path, path, node.getStartMark());
        }
    }

    /**
     * 只允许标准 tag：自定义 tag 意味着「按类型名反射构造对象」，配置输入不该有这种能力
     */
    private static void checkTag(Node node, String path) {
        if (node == null) {
            return;
        }
        Tag tag = node.getTag();
        if (tag == null) {
            return;
        }
        if (Tag.STR == tag || Tag.INT == tag || Tag.BOOL == tag || Tag.FLOAT == tag || Tag.NULL == tag
            || Tag.SEQ == tag || Tag.MAP == tag || Tag.TIMESTAMP == tag || Tag.MERGE == tag || Tag.BINARY == tag) {
            return;
        }
        throw PipelineYamlException.at(KEY_TAG, tag.getValue(), path, node.getStartMark());
    }

    private static String keyName(NodeTuple tuple, String path) {
        Node keyNode = tuple.getKeyNode();
        if (!(keyNode instanceof ScalarNode)) {
            throw PipelineYamlException.at(KEY_VALUE_TYPE, path, path, keyNode.getStartMark());
        }
        return StrUtil.trim(((ScalarNode) keyNode).getValue());
    }

    private static PipelineYamlException unknownKey(String path, String name, String allowed, Node keyNode) {
        return PipelineYamlException.at(KEY_UNKNOWN_KEY, name + " -> " + allowed, path, keyNode.getStartMark());
    }

    private static <T> T toBean(Map<String, Object> map, Class<T> clazz) {
        // 用同一套 JSON 反序列化落地：类型转换与运行期读同一份 JSON 时完全一致
        return JSON.parseObject(JSON.toJSONString(map), clazz);
    }
    /**
     * 生成 YAML 文本（实现在 {@link PipelineYamlWriter}：读与写分开，各自可独立演进与测试）
     *
     * @param document 配置内容
     * @param title    首行注释（通常是流水线名称，可为空）
     * @return YAML 文本
     */
    public static String dump(PipelineYamlDocument document, String title) {
        return PipelineYamlWriter.dump(document, title);
    }
}
