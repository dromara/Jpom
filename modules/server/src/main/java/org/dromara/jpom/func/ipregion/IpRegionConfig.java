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

import cn.keepbx.jpom.model.BaseJsonModel;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * IP 归属地数据库配置
 *
 * @author jpom
 * @since 2026-12-29
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class IpRegionConfig extends BaseJsonModel {

    public static final String ID = "IP_REGION_CONFIG";
    /**
     * 默认下载地址（ip2region 官方仓库，Apache-2.0）
     */
    public static final String DEFAULT_V4_URL = "https://raw.githubusercontent.com/lionsoul2014/ip2region/master/data/ip2region_v4.xdb";
    public static final String DEFAULT_V6_URL = "https://raw.githubusercontent.com/lionsoul2014/ip2region/master/data/ip2region_v6.xdb";

    /**
     * 是否自动更新
     */
    private Boolean autoUpdate = true;
    /**
     * 更新周期（天）
     */
    private Integer updateIntervalDays = 7;
    /**
     * IPv4 数据库下载地址，留空表示不自动下载 IPv4 库
     */
    private String v4Url = DEFAULT_V4_URL;
    /**
     * IPv6 数据库下载地址，留空表示不自动下载 IPv6 库
     */
    private String v6Url = DEFAULT_V6_URL;

    /**
     * 最近一次更新完成时间
     */
    private Long lastUpdateTime;
    /**
     * 最近一次更新是否成功
     */
    private Boolean lastUpdateSuccess;
    /**
     * 最近一次更新结果说明
     */
    private String lastUpdateMessage;
}