/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.monitor;

import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.model.data.MonitorModel;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 监控检查器注册表
 *
 * @author bwcx_jzy
 * @since 2026/12/31
 */
@Component
public class MonitorCheckerRegistry {

    private final Map<MonitorModel.MonitorType, MonitorChecker> checkerMap;

    public MonitorCheckerRegistry(List<MonitorChecker> checkers) {
        Map<MonitorModel.MonitorType, MonitorChecker> map = new EnumMap<>(MonitorModel.MonitorType.class);
        if (checkers != null) {
            for (MonitorChecker checker : checkers) {
                MonitorModel.MonitorType type = checker.type();
                MonitorChecker old = map.put(type, checker);
                if (old != null) {
                    throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_checker_duplicate.0c25"), type));
                }
            }
        }
        this.checkerMap = Collections.unmodifiableMap(map);
    }

    /**
     * 获取检查器
     *
     * @param type 监控类型
     * @return 检查器
     */
    public MonitorChecker get(MonitorModel.MonitorType type) {
        MonitorChecker checker = this.checkerMap.get(type);
        if (checker == null) {
            throw new IllegalArgumentException(StrUtil.format(I18nMessageUtil.get("i18n.monitor_checker_not_supported.aadb"), type));
        }
        return checker;
    }
}
