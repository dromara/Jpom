/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.whitelist;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import org.dromara.jpom.func.whitelist.model.WhitelistGrantModel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 通道授权条目构造（纯函数，便于单测覆盖）。
 * <p>
 * 历史 SSH/FTP 授权存在记录字段里，迁移时统一转成授权条目：目录去掉结尾斜杠后入库，命令按逗号拆分，
 * 转换规则集中在这里，避免「迁移」和「新增」两条路径各写一套规范化。
 * </p>
 *
 * @author jpom
 * @since 2.11.18
 */
public final class WhitelistChannelMigration {

    private WhitelistChannelMigration() {
    }

    /**
     * 构造一组授权条目
     *
     * @param workspaceId 归属工作空间（GLOBAL 表示资产级默认值）
     * @param scopeId     作用域 id（通道资产 id）
     * @param usage       用途
     * @param itemType    条目类型
     * @param values      值
     * @param source      来源
     * @param user        操作人
     * @return 条目
     */
    public static List<WhitelistGrantModel> entries(String workspaceId, String scopeId, String usage, String itemType,
                                                    Collection<String> values, String source, String user) {
        List<WhitelistGrantModel> list = new ArrayList<>();
        if (CollUtil.isEmpty(values) || StrUtil.hasEmpty(workspaceId, scopeId, usage)) {
            return list;
        }
        for (String raw : values) {
            String value = normalize(itemType, raw);
            if (StrUtil.isEmpty(value)) {
                continue;
            }
            WhitelistGrantModel model = new WhitelistGrantModel();
            model.setId(IdUtil.fastSimpleUUID());
            model.setWorkspaceId(workspaceId);
            model.setScopeType(WhitelistConst.SCOPE_ASSET);
            model.setScopeId(scopeId);
            model.setUsage(usage);
            model.setItemType(itemType);
            model.setValue(value);
            model.setMode(WhitelistConst.MODE_ADD);
            model.setEnabled(1);
            model.setSource(source);
            model.setCreateUser(user);
            list.add(model);
        }
        return list;
    }

    /**
     * 历史「禁止命令」字符串拆成条目值
     *
     * @param notAllowedCommand 逗号分隔的命令片段
     * @return 值列表
     */
    public static List<String> splitCommands(String notAllowedCommand) {
        if (StrUtil.isEmpty(notAllowedCommand)) {
            return new ArrayList<>();
        }
        return CollUtil.newArrayList(StrUtil.splitTrim(notAllowedCommand, StrUtil.COMMA));
    }

    /**
     * 值规范化：路径去结尾斜杠，其余仅去空白
     *
     * @param itemType 类型
     * @param raw      原始值
     * @return 规范化值
     */
    public static String normalize(String itemType, String raw) {
        if (StrUtil.isEmpty(raw)) {
            return StrUtil.EMPTY;
        }
        String value = StrUtil.trim(raw);
        if (WhitelistConst.ITEM_PATH.equals(itemType)) {
            String normalized = FileUtil.normalize(value);
            // 根目录不是合法授权目录（与授权管理的路径校验保持一致）
            normalized = StrUtil.removeSuffix(normalized, StrUtil.SLASH);
            return StrUtil.isEmpty(normalized) ? StrUtil.EMPTY : normalized;
        }
        return value;
    }
}
