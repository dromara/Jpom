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
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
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
