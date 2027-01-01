/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.ai.tool;

import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 内置工具注册表：启动时收集全部 {@link AgentTool} 实现；新增工具只需增加一个实现类（装配点）
 *
 * @author jpom
 * @since 2.12.1.1
 */
@Service
public class ToolRegistry {

    private final List<AgentTool> tools;
    private final Map<String, AgentTool> toolMap;

    public ToolRegistry(List<AgentTool> tools) {
        this.tools = tools == null ? Collections.emptyList() : Collections.unmodifiableList(tools);
        Map<String, AgentTool> map = new LinkedHashMap<>();
        for (AgentTool tool : this.tools) {
            map.put(tool.name(), tool);
        }
        this.toolMap = Collections.unmodifiableMap(map);
    }

    public List<AgentTool> list() {
        return tools;
    }

    public AgentTool find(String name) {
        return toolMap.get(name);
    }
}