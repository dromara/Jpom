/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.ipregion;

import cn.keepbx.jpom.IJsonMessage;
import cn.keepbx.jpom.model.JsonMessage;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.permission.SystemPermission;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * IP 归属地数据库管理
 *
 * @author jpom
 * @since 2026-12-29
 */
@RestController
@RequestMapping(value = "/system/ip-region")
@Feature(cls = ClassFeature.SYSTEM_CONFIG)
@SystemPermission
@Slf4j
public class IpRegionController extends BaseServerController {

    private final IpRegionService ipRegionService;

    public IpRegionController(IpRegionService ipRegionService) {
        this.ipRegionService = ipRegionService;
    }

    /**
     * 数据库状态与配置
     */
    @RequestMapping(value = "status", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<JSONObject> status() {
        return JsonMessage.success("", ipRegionService.status());
    }

    /**
     * 保存自动更新配置
     */
    @PostMapping(value = "save-config", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EDIT)
    public IJsonMessage<String> saveConfig(Boolean autoUpdate, Integer updateIntervalDays, String v4Url, String v6Url) {
        ipRegionService.saveConfig(autoUpdate, updateIntervalDays, v4Url, v6Url);
        return JsonMessage.success(I18nMessageUtil.get("i18n.ip_region_config_saved.7c81"));
    }

    /**
     * 手动上传导入数据库
     */
    @PostMapping(value = "upload", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.UPLOAD)
    public IJsonMessage<String> upload(MultipartFile file, String version) {
        try {
            ipRegionService.importFile(file, version);
            return JsonMessage.success(I18nMessageUtil.get("i18n.ip_region_upload_success.7c70"));
        } catch (Exception e) {
            log.error("import ip region database failed", e);
            return new JsonMessage<>(400, e.getMessage());
        }
    }

    /**
     * 立即更新数据库
     */
    @PostMapping(value = "update-now", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EDIT)
    public IJsonMessage<String> updateNow() {
        boolean started = ipRegionService.updateNow();
        String msg = started ? I18nMessageUtil.get("i18n.ip_region_update_started.7c92")
            : I18nMessageUtil.get("i18n.ip_region_update_running.7ca3");
        return JsonMessage.success(msg);
    }

    /**
     * 测试查询 IP 归属地
     */
    @PostMapping(value = "lookup", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<JSONObject> lookup(String ip) {
        JSONObject json = new JSONObject();
        json.put("ip", ip);
        json.put("region", ipRegionService.search(ip));
        return JsonMessage.success("", json);
    }
}
