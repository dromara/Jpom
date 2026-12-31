/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.controller.build;

import cn.hutool.core.util.StrUtil;
import cn.keepbx.jpom.IJsonMessage;
import cn.keepbx.jpom.model.JsonMessage;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.common.validator.ValidatorItem;
import org.dromara.jpom.common.validator.ValidatorRule;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.plugin.PluginDownloadProbe;
import org.dromara.jpom.plugin.PluginSourceRegistry;
import org.dromara.jpom.service.docker.DockerPluginVersionService;
import org.springframework.http.MediaType;
import org.springframework.util.Assert;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 容器构建依赖插件的可用版本查询
 * <p>
 * 让用户在配置 {@code uses: java/maven/...} 时就能看到「哪些版本现在真的能下载」，
 * 并可以按版本实时探测各个镜像源的可用性。
 *
 * @author bwcx_jzy
 * @since 2026/12/3
 */
@Slf4j
@RestController
@RequestMapping(value = "build/docker")
@Feature(cls = ClassFeature.BUILD)
public class DockerPluginVersionController {

    @Resource
    private DockerPluginVersionService dockerPluginVersionService;

    /**
     * 查询插件可用版本
     *
     * @param plugin  插件名，为空时返回全部插件
     * @param refresh 是否跳过缓存重新读取 sources.json（外部配置改写后使用）
     * @param request 请求
     * @return 版本信息
     */
    @GetMapping(value = "plugin-versions", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<List<Map<String, Object>>> pluginVersions(String plugin, Boolean refresh,
                                                                  HttpServletRequest request) {
        if (Boolean.TRUE.equals(refresh)) {
            // 元数据与版本缓存分别失效（元数据失效会同步通知版本缓存，重复清理是幂等的）
            PluginSourceRegistry.clear();
            this.dockerPluginVersionService.clearCache();
        }
        if (StrUtil.isEmpty(plugin)) {
            return JsonMessage.success(StrUtil.EMPTY, this.dockerPluginVersionService.versionInfoAll());
        }
        Map<String, Object> info = this.dockerPluginVersionService.versionInfo(plugin);
        Assert.notNull(info, I18nMessageUtil.get("i18n.unsupported_plugin_message.2889") + plugin);
        List<Map<String, Object>> list = new ArrayList<>();
        list.add(info);
        return JsonMessage.success(StrUtil.EMPTY, list);
    }

    /**
     * 探测某个版本在全部镜像源的可用性
     *
     * @param plugin  插件名
     * @param version 版本号
     * @param request 请求
     * @return 逐源探测结果
     */
    @GetMapping(value = "plugin-version-probe", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<List<Map<String, Object>>> pluginVersionProbe(
        @ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.plugin_name_required.c3f1") String plugin,
        @ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.plugin_version_required.c3f2") String version,
        HttpServletRequest request) {
        List<PluginDownloadProbe.ProbeItem> probeItems = this.dockerPluginVersionService.probe(plugin, version);
        List<Map<String, Object>> result = new ArrayList<>();
        for (PluginDownloadProbe.ProbeItem item : probeItems) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", item.getId());
            map.put("name", item.getName());
            map.put("kind", item.getKind());
            map.put("url", item.getUrl());
            map.put("status", item.getStatus());
            map.put("available", item.isAvailable());
            map.put("message", StrUtil.nullToEmpty(item.getMessage()));
            result.add(map);
        }
        return JsonMessage.success(StrUtil.EMPTY, result);
    }
}
