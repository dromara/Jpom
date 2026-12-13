/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.common.update;

import java.io.File;
import java.io.IOException;

/**
 * 升级包读取器：把一种载体格式的包解析成统一的 {@link AgentPackageInfo}
 *
 * <p>变点是「载体格式」和「元信息来源」：zip/jar 容器的元信息来自容器内 {@code go-agent/agent.json}
 * 与 {@code META-INF/MANIFEST.MF}，tar.gz 发布包的元信息来自可执行文件尾部 trailer。两者对上层是
 * 同一件事，因此收敛成这一个接口——业务流程只调 {@link AgentPackageResolver#inspectPackage(File)}，
 * 不在业务里按扩展名/引擎分叉。新增载体＝新增实现类＋在 {@link AgentPackageResolver} 注册一行。</p>
 *
 * @author jpom
 * @since 2.11.16.3
 */
interface AgentPackageReader {

    /**
     * 本读取器支持的载体格式（同时也是注册键）
     *
     * @return 载体格式
     */
    AgentPackageFormat format();

    /**
     * 解析升级包
     *
     * @param file 升级包文件
     * @return 包信息
     * @throws IOException 包不合法（格式损坏、缺少元信息等），调用方按「包损坏」提示
     */
    AgentPackageInfo read(File file) throws IOException;
}
