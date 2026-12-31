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

import org.dromara.jpom.model.data.MonitorModel;

import java.util.List;

/**
 * 监控检查器
 *
 * @author bwcx_jzy
 * @since 2026/12/31
 */
public interface MonitorChecker {

    /**
     * 监控类型
     *
     * @return 类型
     */
    MonitorModel.MonitorType type();

    /**
     * 校验监控目标配置
     *
     * @param model 监控模型
     * @throws IllegalArgumentException 配置不合法
     */
    void validate(MonitorModel model);

    /**
     * 执行检测
     *
     * @param model 监控模型
     * @return 检测结果（不抛异常，单目标失败返回 ok=false）
     */
    List<MonitorCheckResult> check(MonitorModel model);
}
