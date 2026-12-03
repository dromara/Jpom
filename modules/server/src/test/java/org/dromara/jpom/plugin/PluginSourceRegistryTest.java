/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.plugin;

import cn.hutool.core.io.IoUtil;
import cn.hutool.core.util.ReUtil;
import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.build.DockerYmlDsl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 校验插件元数据（sources.json）与安装脚本（install.sh）一致、版本目录可解析
 * <p>
 * 这两份文件分别被「服务端校验/版本查询」和「容器内下载」使用，必须保持同一批镜像源，
 * 否则会出现「校验说可用、构建时下不动」的错位。
 *
 * @author bwcx_jzy
 * @since 2026/12/3
 */
public class PluginSourceRegistryTest {

    private static final String USES_PATH = "config_default/docker/uses/%s/";

    @Test
    public void testAllPluginDeclaredSourceExistsInInstallScript() {
        for (String plugin : PluginSourceRegistry.PLUGIN_NAMES) {
            PluginSourceModel model = PluginSourceRegistry.get(plugin);
            Assertions.assertNotNull(model, "plugin source config missing: " + plugin);
            Assertions.assertFalse(model.getDownloadSources().isEmpty(), "plugin has no download source: " + plugin);
            Assertions.assertFalse(model.getVersionCatalogs().isEmpty(), "plugin has no version catalog: " + plugin);
            Assertions.assertNotNull(model.getDefaultVersion(), "plugin has no default version: " + plugin);

            String script = this.readResource(String.format(USES_PATH, plugin) + "install.sh");
            Assertions.assertNotNull(script, "install.sh missing: " + plugin);
            for (PluginSourceModel.DownloadSource source : model.getDownloadSources()) {
                String host = this.host(source.getUrl());
                Assertions.assertNotNull(host, "download source url invalid: " + source.getUrl());
                Assertions.assertTrue(script.contains(host),
                    String.format("plugin %s install.sh does not use mirror host %s", plugin, host));
            }
        }
    }

    @Test
    public void testInstallScriptMirrorsAreDeclared() {
        for (String plugin : PluginSourceRegistry.PLUGIN_NAMES) {
            PluginSourceModel model = PluginSourceRegistry.get(plugin);
            String script = this.readResource(String.format(USES_PATH, plugin) + "install.sh");
            Assertions.assertNotNull(script);
            Set<String> declared = new HashSet<>();
            for (PluginSourceModel.DownloadSource source : model.getDownloadSources()) {
                declared.add(this.host(source.getUrl()));
            }
            for (PluginSourceModel.VersionCatalog catalog : model.getVersionCatalogs()) {
                declared.add(this.host(catalog.getUrl()));
            }
            // 注释行不参与校验（里面可能写许可证地址或说明性镜像链接），只校验真正执行的命令
            Set<String> ignored = new HashSet<>(Collections.singletonList("license.coscl.org.cn"));
            List<String> hosts = ReUtil.findAll("https?://([A-Za-z0-9.\\-]+)", effectiveLines(script), 1);
            for (String host : hosts) {
                if (ignored.contains(host)) {
                    continue;
                }
                Assertions.assertTrue(declared.contains(host),
                    String.format("plugin %s install.sh uses undeclared host %s", plugin, host));
            }
        }
    }

    @Test
    public void testRenderUrls() {
        PluginSourceModel maven = PluginSourceRegistry.get("maven");
        Assertions.assertNotNull(maven);
        List<Map<String, String>> urls = PluginSourceRegistry.renderUrls(maven, "3.9.16", "x64");
        Assertions.assertEquals(maven.getDownloadSources().size(), urls.size());
        Assertions.assertTrue(urls.get(0).get("url").contains("3.9.16"));
        boolean hasArchive = urls.stream().anyMatch(item -> "archive".equals(item.get("kind")));
        Assertions.assertTrue(hasArchive, "maven should keep an archive source for old versions");

        PluginSourceModel node = PluginSourceRegistry.get("node");
        Assertions.assertNotNull(node);
        List<Map<String, String>> nodeUrls = PluginSourceRegistry.renderUrls(node, "20.11.0", "x64");
        Assertions.assertTrue(nodeUrls.get(0).get("url").endsWith("node-v20.11.0-linux-x64.tar.gz"));
    }

    /**
     * 版本号会替换进下载地址，非法字符（路径穿越、查询片段）不得渲染
     */
    @Test
    public void testRenderUrlRejectsUnsafeVersion() {
        PluginSourceModel.DownloadSource source = new PluginSourceModel.DownloadSource();
        source.setUrl("https://mirrors.example.invalid/${version}/x.tar.gz");
        Assertions.assertNull(PluginSourceRegistry.renderUrl(source, "../../etc/passwd", "x64"));
        Assertions.assertNull(PluginSourceRegistry.renderUrl(source, "1.0?x=1", "x64"));
        Assertions.assertNull(PluginSourceRegistry.renderUrl(source, " 17", "x64"));
        Assertions.assertNotNull(PluginSourceRegistry.renderUrl(source, "17", "x64"));
    }

    @Test
    public void testRenderUrlsSkipUnresolvedPlaceholder() {
        PluginSourceModel.DownloadSource source = new PluginSourceModel.DownloadSource();
        source.setUrl("https://example.com/${version}/${fileName}");
        Assertions.assertNull(PluginSourceRegistry.renderUrl(source, "1.0.0", "x64"));
    }

    @Test
    public void testParseHtmlCatalog() {
        PluginSourceModel.VersionCatalog catalog = new PluginSourceModel.VersionCatalog();
        catalog.setType("html-regex");
        catalog.setPattern("(\\d+\\.\\d+\\.\\d+)/");
        String html = "<a href=\"3.10.2/\">3.10.2/</a><a href=\"3.9.16/\">3.9.16/</a><a href=\"3.9.16/\">3.9.16/</a>";
        List<String> versions = PluginVersionCatalogReader.parse(catalog, html);
        Assertions.assertEquals(2, versions.size(), "duplicated version should be removed");
        Assertions.assertEquals("3.10.2", versions.get(0), "version should be sorted desc");
    }

    @Test
    public void testParseJsonCatalogWithPrefixAndFilter() {
        PluginSourceModel.VersionCatalog catalog = new PluginSourceModel.VersionCatalog();
        catalog.setType("json-path");
        catalog.setPath("$[*].version");
        catalog.setFilterRegex("^v\\d+\\.\\d+\\.\\d+$");
        catalog.setStripPrefix("v");
        String body = "[{\"version\":\"v20.11.0\"},{\"version\":\"v9.0.0-rc.1\"},{\"version\":\"v18.20.4\"}]";
        List<String> versions = PluginVersionCatalogReader.parse(catalog, body);
        Assertions.assertEquals(2, versions.size());
        Assertions.assertTrue(versions.contains("20.11.0"));
        Assertions.assertFalse(versions.contains("9.0.0-rc.1"), "rc version should be filtered");
    }

    @Test
    public void testParseJsonCatalogObjectField() {
        PluginSourceModel.VersionCatalog catalog = new PluginSourceModel.VersionCatalog();
        catalog.setType("json-path");
        catalog.setPath("$.available_releases[*]");
        catalog.setFilterRegex("^\\d+$");
        String body = "{\"available_releases\":[8,11,17,21,25]}";
        List<String> versions = PluginVersionCatalogReader.parse(catalog, body);
        Assertions.assertEquals(5, versions.size());
    }

    @Test
    public void testProbeSummaryContainsStatus() {
        PluginDownloadProbe.ProbeItem item = new PluginDownloadProbe.ProbeItem();
        item.setName("Tuna");
        item.setStatus(404);
        String summary = PluginDownloadProbe.summary(Collections.singletonList(item));
        Assertions.assertTrue(summary.contains("Tuna"));
        Assertions.assertTrue(summary.contains("404"));
        Assertions.assertFalse(PluginDownloadProbe.anyAvailable(Collections.singletonList(item)));
    }

    /**
     * sources.json 声明的下载源顺序必须与 install.sh 的尝试顺序一致
     * <p>
     * 只比集合不够：顺序不同会出现「服务端探测说先试 A、容器里实际先试 B」的错位，本用例比较出现顺序。
     */
    @Test
    public void testInstallScriptSourceOrderMatchesDeclaration() {
        for (String plugin : PluginSourceRegistry.PLUGIN_NAMES) {
            PluginSourceModel model = PluginSourceRegistry.get(plugin);
            Assertions.assertNotNull(model, "plugin source config missing: " + plugin);
            String script = this.readResource(String.format(USES_PATH, plugin) + "install.sh");
            Assertions.assertNotNull(script, "install.sh missing: " + plugin);
            List<String> actual = new ArrayList<>();
            for (String host : ReUtil.findAll("https?://([A-Za-z0-9.\\-]+)", effectiveLines(script), 1)) {
                if (!actual.contains(host)) {
                    actual.add(host);
                }
            }
            List<String> declared = new ArrayList<>();
            for (PluginSourceModel.DownloadSource source : model.getDownloadSources()) {
                String host = this.host(source.getUrl());
                Assertions.assertNotNull(host, "download source url invalid: " + source.getUrl());
                if (!declared.contains(host)) {
                    declared.add(host);
                }
            }
            Assertions.assertEquals(declared, actual,
                String.format("plugin %s install.sh source order differs from sources.json", plugin));
        }
    }

    /**
     * java 的清单类源必须排在最前并标记 kind=manifest（install.sh 就是先取清单再下载）
     */
    @Test
    public void testJavaManifestSourceDeclaredFirst() {
        PluginSourceModel java = PluginSourceRegistry.get("java");
        Assertions.assertNotNull(java);
        PluginSourceModel.DownloadSource first = java.getDownloadSources().get(0);
        Assertions.assertEquals("manifest", first.getKind(), "java 首个下载源应是清单类源");
        Assertions.assertTrue(first.getUrl().contains("download_link"), "清单源地址应指向下载清单");
        Assertions.assertNotNull(first.getDescription(), "清单源应说明其用途");
    }

    /**
     * 版本目录列出的版本必须按 sources.json 的 supportedVersions 收敛
     */
    @Test
    public void testSupportedVersionsFilteredFromCatalog() {
        PluginSourceModel java = PluginSourceRegistry.get("java");
        Assertions.assertNotNull(java);
        Assertions.assertFalse(java.getSupportedVersions().isEmpty(), "java 应声明受支持版本");
        PluginSourceModel.VersionCatalog catalog = java.getVersionCatalogs().get(0);
        String body = "{\"available_releases\":[25,24,23,22,21,20,19,18,17,16,11,8]}";
        List<String> parsed = PluginVersionCatalogReader.parse(catalog, body);
        List<String> versions = PluginSourceRegistry.filterSupported(java, parsed);
        Assertions.assertEquals(Arrays.asList("25", "21", "18", "17", "11", "8"), versions,
            "支持的版本应保留且按目录排序");
        for (String version : versions) {
            Assertions.assertTrue(java.getSupportedVersions().contains(version));
        }
        for (String unsupported : Arrays.asList("27", "26", "24", "23", "22", "20", "19", "16")) {
            Assertions.assertFalse(versions.contains(unsupported), "不受支持的版本不应出现：" + unsupported);
            Assertions.assertFalse(PluginSourceRegistry.supportsVersion(java, unsupported));
        }
    }

    /**
     * install.sh 的候选版本必须都在 sources.json 的 supportedVersions 内（双向一致）
     */
    @Test
    public void testJavaInstallScriptCandidatesAreSupported() {
        PluginSourceModel java = PluginSourceRegistry.get("java");
        Assertions.assertNotNull(java);
        String script = this.readResource(String.format(USES_PATH, "java") + "install.sh");
        Assertions.assertNotNull(script);
        String candidates = ReUtil.get("SUPPORTED_VERSIONS=\"([^\"]*)\"", script, 1);
        Assertions.assertNotNull(candidates, "java install.sh 应声明 SUPPORTED_VERSIONS");
        Set<String> declared = new HashSet<>(StrUtil.splitTrim(candidates, ' '));
        Assertions.assertFalse(declared.isEmpty());
        Assertions.assertEquals(new HashSet<>(java.getSupportedVersions()), declared,
            "install.sh 候选版本与 sources.json supportedVersions 不一致");
    }

    /**
     * 白名单外的 java 版本必须在保存时就被拒绝（不再出现「弹窗能复制、保存被拒」之外的另一种错位：探测前先拒）
     */
    @Test
    public void testDockerYmlRejectsUnsupportedJavaVersionWithoutProbe() {
        DockerYmlDsl dsl = new DockerYmlDsl();
        dsl.setRunsOn("ubuntu-latest");
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("uses", "java");
        step.put("version", 22);
        step.put("run", "java -version");
        dsl.setSteps(new ArrayList<>(Collections.singletonList(step)));
        IllegalArgumentException exception = Assertions.assertThrows(IllegalArgumentException.class,
            () -> dsl.check(null, null, "DEFAULT", null));
        Assertions.assertTrue(exception.getMessage().contains("plugin_version_not_supported"),
            "应给出不受支持版本的提示：" + exception.getMessage());
    }

    /**
     * 非法下载源地址必须被拒绝：只允许 https 且不能指向本机/内网/链路本地/非常规端口，也不能带 userinfo
     */
    @Test
    public void testRejectUnsafeSourceUrl() {
        List<String> rejected = Arrays.asList(
            "http://mirrors.example.invalid/apache/x.tar.gz",
            "https://127.0.0.1/x.tar.gz",
            "https://192.0.2.10/x.tar.gz",
            "https://169.254.169.254/latest/meta-data/",
            "https://somebody@mirrors.example.invalid/x.tar.gz",
            "https://mirrors.example.invalid:8080/x.tar.gz",
            "https://localhost/x.tar.gz",
            "https://[::1]/x.tar.gz",
            "file:///etc/passwd"
        );
        for (String url : rejected) {
            Assertions.assertNotNull(PluginSourceUrlGuard.check(url), "应拒绝该地址：" + url);
        }
        Assertions.assertNull(PluginSourceUrlGuard.check("https://mirrors.example.invalid/apache/x.tar.gz"),
            "普通 https 地址应放行");
        Assertions.assertNull(PluginSourceUrlGuard.check("https://mirrors.tuna.tsinghua.edu.cn/apache/maven/maven-3/${version}/binaries/apache-maven-${version}-bin.tar.gz"),
            "真实镜像地址应放行");
    }

    /**
     * 非法源的探测结果必须保留 id/name/url，且不发起请求（明确被拒绝）
     */
    @Test
    public void testProbeRejectsUnsafeSourceAndKeepsMetadata() {
        PluginSourceModel model = new PluginSourceModel();
        model.setPlugin("java");
        PluginSourceModel.DownloadSource source = new PluginSourceModel.DownloadSource();
        source.setId("unsafe");
        source.setName("Unsafe Mirror");
        source.setKind("mirror");
        source.setUrl("https://127.0.0.1/${version}/jdk.tar.gz");
        model.setDownloadSources(new ArrayList<>(Collections.singletonList(source)));
        List<PluginDownloadProbe.ProbeItem> items = PluginDownloadProbe.probe(model, "17", "x64", 1000);
        Assertions.assertEquals(1, items.size());
        PluginDownloadProbe.ProbeItem item = items.get(0);
        Assertions.assertFalse(item.isAvailable());
        Assertions.assertEquals("unsafe", item.getId());
        Assertions.assertEquals("Unsafe Mirror", item.getName());
        Assertions.assertTrue(item.getUrl().contains("127.0.0.1"));
        Assertions.assertTrue(item.getStatus() < 0);
        Assertions.assertNotNull(item.getMessage());
    }

    /**
     * 加载配置时非法源/目录被丢弃，合法项保留（不参与探测与保存校验）
     */
    @Test
    public void testCheckDropsInvalidSource() {
        PluginSourceModel model = new PluginSourceModel();
        model.setPlugin("demo");
        PluginSourceModel.DownloadSource valid = new PluginSourceModel.DownloadSource();
        valid.setId("ok");
        valid.setUrl("https://mirrors.example.invalid/${version}/x.tar.gz");
        PluginSourceModel.DownloadSource invalid = new PluginSourceModel.DownloadSource();
        invalid.setId("bad");
        invalid.setUrl("http://169.254.169.254/latest/meta-data/");
        model.setDownloadSources(new ArrayList<>(Arrays.asList(valid, invalid)));

        PluginSourceModel.VersionCatalog catalog = new PluginSourceModel.VersionCatalog();
        catalog.setId("bad-catalog");
        catalog.setType("html-regex");
        catalog.setPattern("(\\d+\\.\\d+\\.\\d+)");
        catalog.setUrl("https://192.0.2.11/index/");
        model.setVersionCatalogs(new ArrayList<>(Collections.singletonList(catalog)));

        PluginSourceModel checked = PluginSourceRegistry.check(model, "demo");
        Assertions.assertNotNull(checked);
        Assertions.assertEquals(1, checked.getDownloadSources().size());
        Assertions.assertEquals("ok", checked.getDownloadSources().get(0).getId());
        Assertions.assertTrue(checked.getVersionCatalogs().isEmpty(), "非法版本目录应被丢弃");
        Assertions.assertNotNull(checked.getSupportedVersions(), "未声明支持版本时不应为 null");
    }

    /**
     * 去掉 shell 注释行，只保留真正会执行的命令文本
     *
     * @param script 脚本内容
     * @return 有效行
     */
    private static String effectiveLines(String script) {
        StringBuilder builder = new StringBuilder();
        for (String line : script.split("\n")) {
            String trim = line.trim();
            if (StrUtil.isEmpty(trim) || trim.startsWith("#")) {
                continue;
            }
            builder.append(line).append('\n');
        }
        return builder.toString();
    }

    private String host(String url) {
        if (StrUtil.isEmpty(url)) {
            return null;
        }
        String host = ReUtil.get("^https?://([A-Za-z0-9.\\-]+)", url, 1);
        if (StrUtil.isEmpty(host)) {
            return null;
        }
        int index = host.indexOf(':');
        return index > 0 ? host.substring(0, index) : host;
    }

    private String readResource(String path) {
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        if (classLoader == null) {
            classLoader = PluginSourceRegistryTest.class.getClassLoader();
        }
        try (InputStream stream = classLoader.getResourceAsStream(path)) {
            if (stream == null) {
                return null;
            }
            return IoUtil.read(stream, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }
}
