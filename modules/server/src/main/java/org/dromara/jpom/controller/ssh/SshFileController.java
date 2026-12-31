/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.controller.ssh;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.func.assets.controller.BaseSshFileController;
import org.dromara.jpom.func.assets.model.MachineSshModel;
import org.dromara.jpom.func.whitelist.WhitelistChannelMigration;
import org.dromara.jpom.func.whitelist.WhitelistConst;
import org.dromara.jpom.func.whitelist.service.WhitelistChannelService;
import org.dromara.jpom.model.data.SshModel;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.util.FileUtils;
import org.springframework.util.Assert;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.annotation.Resource;
import java.util.List;
import java.util.function.BiFunction;

/**
 * ssh 文件管理
 *
 * @author bwcx_jzy
 * @since 2019/8/10
 */
@RestController
@RequestMapping("node/ssh")
@Feature(cls = ClassFeature.SSH_FILE)
@Slf4j
public class SshFileController extends BaseSshFileController {

    @Resource
    private WhitelistChannelService whitelistChannelService;

    @Override
    protected <T> T checkConfigPath(String id, BiFunction<MachineSshModel, ItemConfig, T> function) {
        SshModel sshModel = sshService.getByKey(id, getRequest());
        Assert.notNull(sshModel, I18nMessageUtil.get("i18n.no_corresponding_ssh.aa68"));
        MachineSshModel machineSshModel = machineSshServer.getByKey(sshModel.getMachineSshId(), false);
        return function.apply(machineSshModel, this.itemConfig(sshModel));
    }

    @Override
    protected <T> T checkConfigPathChildren(String id, String path, String children, BiFunction<MachineSshModel, ItemConfig, T> function) {
        FileUtils.checkSlip(path);
        FileUtils.checkRelativePath(children);

        SshModel sshModel = sshService.getByKey(id, getRequest());
        Assert.notNull(sshModel, I18nMessageUtil.get("i18n.no_corresponding_ssh.aa68"));
        ItemConfig itemConfig = this.itemConfig(sshModel);
        String normalize = WhitelistChannelMigration.normalize(WhitelistConst.ITEM_PATH, StrUtil.SLASH + path);
        boolean find = CollUtil.emptyIfNull(itemConfig.fileDirs()).stream()
            .anyMatch(dir -> StrUtil.equals(WhitelistChannelMigration.normalize(WhitelistConst.ITEM_PATH, dir), normalize));
        //
        Assert.state(find, I18nMessageUtil.get("i18n.cannot_operate_current_directory.aa3d"));
        MachineSshModel machineSshModel = machineSshServer.getByKey(sshModel.getMachineSshId(), false);
        return function.apply(machineSshModel, itemConfig);
    }

    /**
     * 通道授权取自授权条目（历史字段只在迁移未完成时兜底）
     *
     * @param sshModel 空间通道记录
     * @return 授权配置
     */
    private ItemConfig itemConfig(SshModel sshModel) {
        return new ItemConfig() {
            @Override
            public List<String> allowEditSuffix() {
                return whitelistChannelService.sshSuffix(sshModel.getWorkspaceId(), sshModel.getMachineSshId(), sshModel::allowEditSuffix);
            }

            @Override
            public List<String> fileDirs() {
                return whitelistChannelService.sshDirs(sshModel.getWorkspaceId(), sshModel.getMachineSshId(), sshModel::fileDirs);
            }
        };
    }
}
