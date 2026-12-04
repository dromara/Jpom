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
import org.dromara.jpom.pipeline.hook.PipelineHookDef;
import org.dromara.jpom.pipeline.model.PipelineOptions;
import org.dromara.jpom.pipeline.model.PipelineSource;
import org.dromara.jpom.pipeline.model.PipelineStageDef;
import org.dromara.jpom.pipeline.model.PipelineStageType;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 流水线 YAML 生成（{@link PipelineYamlCodec} 的写出半边）
 * <p>
 * 键顺序与 {@link PipelineYamlSchema} 一致，输出面向人和 Review：阶段在前、脚本用字面量块、
 * 没配置的项不写出来（避免一屏默认值）。不带锚点/别名与隐式类型，导出的文件在其它工具里也读得对。
 * </p>
 *
 * @author jpom
 * @since 2.11.16
 */
public final class PipelineYamlWriter {

    private static final String KEY_TYPE_NAME = "type";

    private PipelineYamlWriter() {
    }

    /**
     * 生成 YAML 文本
     *
     * @param document 配置内容
     * @param title    首行注释（通常是流水线名称，可为空）
     * @return YAML 文本
     */
    public static String dump(PipelineYamlDocument document, String title) {
        PipelineYamlDocument doc = document == null ? new PipelineYamlDocument() : document;
        Map<String, Object> root = new LinkedHashMap<>();
        root.put(PipelineYamlSchema.KEY_VERSION, doc.getVersion() == null ? PipelineYamlCodec.CURRENT_VERSION : doc.getVersion());
        root.put(PipelineYamlSchema.KEY_SOURCES, dumpSources(doc.getSources()));
        root.put(PipelineYamlSchema.KEY_STAGES, dumpStages(doc.getStages()));
        Map<String, Object> options = dumpOptions(doc.getOptions());
        if (!options.isEmpty()) {
            root.put(PipelineYamlSchema.KEY_OPTIONS, options);
        }
        List<Object> hooks = dumpHooks(doc.getHooks());
        if (!hooks.isEmpty()) {
            root.put(PipelineYamlSchema.KEY_HOOKS, hooks);
        }
        Writer writer = new Writer();
        if (StrUtil.isNotBlank(title)) {
            writer.line("# " + StrUtil.trim(title).replace("\r", " ").replace("\n", " "));
        }
        writer.writeRoot(root);
        return writer.toString();
    }

    private static List<Object> dumpSources(List<PipelineSource> sources) {
        List<Object> list = new ArrayList<>();
        if (CollUtil.isEmpty(sources)) {
            return list;
        }
        for (PipelineSource source : sources) {
            Map<String, Object> map = new LinkedHashMap<>();
            putText(map, "id", source.getId());
            putText(map, "repoId", source.getRepoId());
            putText(map, "ref", source.getRef());
            putText(map, "mount", source.getMount());
            if (source.getCloneDepth() != null && source.getCloneDepth() > 0) {
                map.put("cloneDepth", source.getCloneDepth());
            }
            list.add(map);
        }
        return list;
    }

    private static List<Object> dumpStages(List<PipelineStageDef> stages) {
        List<Object> list = new ArrayList<>();
        if (CollUtil.isEmpty(stages)) {
            return list;
        }
        for (PipelineStageDef stage : stages) {
            PipelineStageType type = stage.getType();
            Map<String, Object> map = new LinkedHashMap<>();
            putText(map, "id", stage.getId());
            putText(map, "name", stage.getName());
            map.put(KEY_TYPE_NAME, type == null ? null : type.name().toLowerCase(Locale.ROOT));
            if (Boolean.FALSE.equals(stage.getEnabled())) {
                map.put("enabled", Boolean.FALSE);
            }
            if (Boolean.FALSE.equals(stage.getFailFast())) {
                map.put("failFast", Boolean.FALSE);
            }
            Map<String, Object> config = stage.getConfig() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(stage.getConfig());
            for (PipelineYamlSchema.Key spec : PipelineYamlSchema.stageConfigKeys(type)) {
                if (!config.containsKey(spec.name())) {
                    continue;
                }
                Object value = config.remove(spec.name());
                if (PipelineStageType.RELEASE == type && "failFast".equals(spec.name())) {
                    // 与阶段策略同一个开关，已按公共键写出，不再重复
                    continue;
                }
                if (PipelineYamlSchema.KEY_TARGETS.equals(spec.name())) {
                    Object targets = dumpTargets(value);
                    if (!blankValue(targets)) {
                        map.put(spec.name(), targets);
                    }
                    continue;
                }
                if (!blankValue(value)) {
                    map.put(spec.name(), value);
                }
            }
            config.values().removeIf(PipelineYamlWriter::blankValue);
            if (!config.isEmpty()) {
                // 平铺键没覆盖到的配置原样保留：导出不能丢字段，否则「导出一遍再导入」就是静默改配置
                map.put(PipelineYamlSchema.KEY_CONFIG, config);
            }
            list.add(map);
        }
        return list;
    }

    private static List<Object> dumpTargets(Object raw) {
        List<Object> list = new ArrayList<>();
        if (!(raw instanceof List)) {
            return list;
        }
        Map<String, PipelineYamlSchema.Key> lookup = PipelineYamlSchema.lookup(PipelineYamlSchema.TARGET_KEYS);
        for (Object item : (List<?>) raw) {
            if (!(item instanceof Map)) {
                continue;
            }
            Map<?, ?> target = (Map<?, ?>) item;
            Map<String, Object> map = new LinkedHashMap<>();
            if (target.get("method") != null) {
                map.put("method", target.get("method"));
            }
            putText(map, "id", target.get("id"));
            putText(map, "from", target.get("from"));
            Map<String, Object> extra = new LinkedHashMap<>();
            Object extraRaw = target.get("extra");
            if (extraRaw instanceof Map) {
                for (Map.Entry<?, ?> entry : ((Map<?, ?>) extraRaw).entrySet()) {
                    String name = String.valueOf(entry.getKey());
                    PipelineYamlSchema.Key spec = lookup.get(name);
                    if (spec == null) {
                        extra.put(name, entry.getValue());
                    } else {
                        map.put(spec.name(), entry.getValue());
                    }
                }
            }
            // 目标自身的其余字段（历史数据里可能被平铺在目标上）一并保留
            for (Map.Entry<?, ?> entry : target.entrySet()) {
                String name = String.valueOf(entry.getKey());
                if ("extra".equals(name) || PipelineYamlSchema.TARGET_BASE_KEYS.contains(name) || map.containsKey(name)) {
                    continue;
                }
                map.put(name, entry.getValue());
            }
            if (!extra.isEmpty()) {
                map.put("extra", extra);
            }
            list.add(map);
        }
        return list;
    }

    private static List<Object> dumpHooks(List<PipelineHookDef> hooks) {
        List<Object> list = new ArrayList<>();
        if (CollUtil.isEmpty(hooks)) {
            return list;
        }
        for (PipelineHookDef hook : hooks) {
            if (hook == null) {
                continue;
            }
            Map<String, Object> map = new LinkedHashMap<>();
            putText(map, "type", hook.getType());
            if (Boolean.FALSE.equals(hook.getEnabled())) {
                map.put("enabled", Boolean.FALSE);
            }
            if (CollUtil.isNotEmpty(hook.getEvents())) {
                map.put("events", new ArrayList<>(hook.getEvents()));
            }
            putText(map, "scriptId", hook.getScriptId());
            putText(map, "url", hook.getUrl());
            if (StrUtil.isNotBlank(hook.getMethod()) && !"POST".equalsIgnoreCase(hook.getMethod())) {
                map.put("method", hook.getMethod());
            }
            if (StrUtil.isNotBlank(hook.getBodyType()) && !"json".equalsIgnoreCase(hook.getBodyType())) {
                map.put("bodyType", hook.getBodyType());
            }
            putText(map, "headers", hook.getHeaders());
            list.add(map);
        }
        return list;
    }

    private static Map<String, Object> dumpOptions(PipelineOptions options) {
        Map<String, Object> map = new LinkedHashMap<>();
        if (options == null) {
            return map;
        }
        putText(map, "autoBuildCron", options.getAutoBuildCron());
        putBool(map, "checkRepositoryDiff", options.getCheckRepositoryDiff());
        putText(map, "diffIncludePath", options.getDiffIncludePath());
        putText(map, "diffExcludePath", options.getDiffExcludePath());
        putBool(map, "cacheBuild", options.getCacheBuild());
        putBool(map, "saveBuildFile", options.getSaveBuildFile());
        putNumber(map, "resultKeepDay", options.getResultKeepDay());
        putNumber(map, "resultKeepCount", options.getResultKeepCount());
        putNumber(map, "maxHistoryCount", options.getMaxHistoryCount());
        return map;
    }

    private static void putText(Map<String, Object> map, String key, Object value) {
        if (value == null) {
            return;
        }
        String text = String.valueOf(value);
        if (StrUtil.isBlank(text)) {
            return;
        }
        map.put(key, text);
    }

    private static void putBool(Map<String, Object> map, String key, Boolean value) {
        if (value != null) {
            map.put(key, value);
        }
    }

    private static void putNumber(Map<String, Object> map, String key, Integer value) {
        if (value != null) {
            map.put(key, value);
        }
    }

    private static boolean blankValue(Object value) {
        if (value == null) {
            return true;
        }
        if (value instanceof String) {
            return StrUtil.isBlank((String) value);
        }
        if (value instanceof Collection) {
            return ((Collection<?>) value).isEmpty();
        }
        if (value instanceof Map) {
            return ((Map<?, ?>) value).isEmpty();
        }
        return false;
    }

    /**
     * 极简 YAML 输出：只覆盖本模块用到的那部分语法（映射 / 列表 / 标量 / 字面量块）
     * <p>
     * 不用通用 dumper 的两个理由：①要按「人能读」的顺序与样式输出（阶段在前、脚本用 {@code |} 块）；
     * ②避免 dumper 自己引入锚点/别名与隐式类型，让导出的文件在别的工具里也读得对。
     * </p>
     */
    private static final class Writer {

        private final StringBuilder out = new StringBuilder(2048);

        void line(String text) {
            out.append(text).append('\n');
        }

        void writeRoot(Map<String, Object> root) {
            writeEntries(root, 0, false);
        }

        private void writeEntries(Map<String, Object> map, int indent, boolean firstInline) {
            boolean first = true;
            for (Map.Entry<String, Object> entry : map.entrySet()) {
                if (first && firstInline) {
                    out.append(' ');
                } else {
                    pad(indent);
                }
                out.append(entry.getKey()).append(':');
                writeValue(entry.getValue(), indent);
                first = false;
            }
        }

        private void writeValue(Object value, int indent) {
            if (value instanceof Map) {
                Map<?, ?> map = (Map<?, ?>) value;
                if (map.isEmpty()) {
                    out.append(" {}\n");
                    return;
                }
                out.append('\n');
                writeEntries(toStringMap(map), indent + 2, false);
                return;
            }
            if (value instanceof List) {
                List<?> list = (List<?>) value;
                if (list.isEmpty()) {
                    out.append(" []\n");
                    return;
                }
                out.append('\n');
                writeList(list, indent + 2);
                return;
            }
            if (value instanceof String && ((String) value).indexOf('\n') >= 0) {
                writeBlock((String) value, indent);
                return;
            }
            out.append(' ').append(scalar(value)).append('\n');
        }

        private void writeList(List<?> list, int indent) {
            for (Object item : list) {
                pad(indent);
                out.append('-');
                if (item instanceof Map && !((Map<?, ?>) item).isEmpty()) {
                    writeEntries(toStringMap((Map<?, ?>) item), indent + 2, true);
                    continue;
                }
                if (item instanceof List && !((List<?>) item).isEmpty()) {
                    out.append('\n');
                    writeList((List<?>) item, indent + 2);
                    continue;
                }
                out.append(' ').append(scalar(item)).append('\n');
            }
        }

        private void writeBlock(String text, int indent) {
            boolean endsWithNewline = text.endsWith("\n");
            out.append(endsWithNewline ? " |" : " |-");
            String body = endsWithNewline ? text.substring(0, text.length() - 1) : text;
            String[] lines = body.split("\n", -1);
            for (String item : lines) {
                out.append('\n');
                if (!item.isEmpty()) {
                    pad(indent + 2);
                    out.append(item);
                }
            }
            out.append('\n');
        }

        private void pad(int indent) {
            for (int i = 0; i < indent; i++) {
                out.append(' ');
            }
        }

        private static Map<String, Object> toStringMap(Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                result.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            return result;
        }

        private static String scalar(Object value) {
            if (value == null) {
                return "null";
            }
            if (value instanceof Boolean || value instanceof Number) {
                return String.valueOf(value);
            }
            String text = String.valueOf(value);
            if (needsQuote(text)) {
                return quote(text);
            }
            return text;
        }

        private static boolean needsQuote(String text) {
            if (text.isEmpty() || !text.equals(StrUtil.trim(text))) {
                return true;
            }
            if ("-?:,[]{}#&*!|>'\"%@\u0060".indexOf(text.charAt(0)) >= 0) {
                return true;
            }
            if (text.indexOf(": ") >= 0 || text.indexOf(" #") >= 0 || text.indexOf('\t') >= 0) {
                return true;
            }
            if (text.endsWith(":")) {
                return true;
            }
            String lower = text.toLowerCase(Locale.ROOT);
            if (StrUtil.equalsAny(lower, "true", "false", "yes", "no", "on", "off", "y", "n", "null", "~")) {
                return true;
            }
            return NumberUtil.isNumber(text);
        }

        private static String quote(String text) {
            boolean hasControl = false;
            for (int i = 0; i < text.length(); i++) {
                if (text.charAt(i) < 0x20) {
                    hasControl = true;
                    break;
                }
            }
            if (!hasControl) {
                return "'" + text.replace("'", "''") + "'";
            }
            StringBuilder sb = new StringBuilder("\"");
            for (int i = 0; i < text.length(); i++) {
                char item = text.charAt(i);
                switch (item) {
                    case '\n':
                        sb.append("\\n");
                        break;
                    case '\r':
                        sb.append("\\r");
                        break;
                    case '\t':
                        sb.append("\\t");
                        break;
                    case '"':
                        sb.append("\\\"");
                        break;
                    case '\\':
                        sb.append("\\\\");
                        break;
                    default:
                        sb.append(item);
                        break;
                }
            }
            return sb.append('"').toString();
        }

        @Override
        public String toString() {
            return out.toString();
        }
    }
}
