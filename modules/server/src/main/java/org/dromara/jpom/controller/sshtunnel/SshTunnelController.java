/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.controller.sshtunnel;

import cn.hutool.core.util.StrUtil;
import cn.keepbx.jpom.IJsonMessage;
import cn.keepbx.jpom.model.JsonMessage;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.BaseServerController;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.common.validator.ValidatorItem;
import org.dromara.jpom.common.validator.ValidatorRule;
import org.dromara.jpom.model.PageResultDto;
import org.dromara.jpom.model.data.SshTunnelModel;
import org.dromara.jpom.model.sshtunnel.SshTunnelStatus;
import org.dromara.jpom.permission.ClassFeature;
import org.dromara.jpom.permission.Feature;
import org.dromara.jpom.permission.MethodFeature;
import org.dromara.jpom.service.sshtunnel.SshTunnelService;
import org.springframework.http.MediaType;
import org.springframework.util.Assert;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;

/**
 * SSH 隧道（端口转发）
 * <p>
 * 一切入口都先鉴权（{@code @Feature}）再按工作空间校验归属（service 层 {@code BaseWorkspaceService} 方法），
 * 不接受前端传入的 machineSshId（由服务端按 sshId 解析），避免越权绑定其它空间的 SSH 资产。
 *
 * @author bwcx_jzy
 * @since 2026/11/30
 */
@Slf4j
@RestController
@RequestMapping(value = "/node/ssh-tunnel")
@Feature(cls = ClassFeature.SSH_TUNNEL)
public class SshTunnelController extends BaseServerController {

    private final SshTunnelService sshTunnelService;

    public SshTunnelController(SshTunnelService sshTunnelService) {
        this.sshTunnelService = sshTunnelService;
    }

    /**
     * 隧道列表
     *
     * @param request 请求
     * @return 分页
     */
    @PostMapping(value = "list", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<PageResultDto<SshTunnelModel>> list(HttpServletRequest request) {
        PageResultDto<SshTunnelModel> page = sshTunnelService.listPage(request);
        sshTunnelService.fillSshName(page.getResult());
        return JsonMessage.success("", page);
    }

    /**
     * 隧道详情
     *
     * @param id      隧道 id
     * @param request 请求
     * @return 隧道
     */
    @PostMapping(value = "item", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<SshTunnelModel> item(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.ssh_tunnel_not_exist.f859") String id,
                                             HttpServletRequest request) {
        return JsonMessage.success("", sshTunnelService.getItem(id, request));
    }

    /**
     * 保存隧道（新增 / 编辑）
     *
     * @param model   隧道
     * @param request 请求
     * @return 操作结果
     */
    @PostMapping(value = "save", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EDIT)
    public IJsonMessage<String> save(SshTunnelModel model, HttpServletRequest request) {
        sshTunnelService.saveItem(model, request);
        return JsonMessage.success(I18nMessageUtil.get("i18n.operation_succeeded.3313"));
    }

    /**
     * 删除隧道
     *
     * @param id      隧道 id
     * @param request 请求
     * @return 操作结果
     */
    @PostMapping(value = "delete", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.DEL)
    public IJsonMessage<String> delete(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.ssh_tunnel_not_exist.f859") String id,
                                       HttpServletRequest request) {
        sshTunnelService.deleteItem(id, request);
        return JsonMessage.success(I18nMessageUtil.get("i18n.delete_success.0007"));
    }

    /**
     * 启动 / 停止 / 重启
     *
     * @param id      隧道 id
     * @param opt     操作（start / stop / restart）
     * @param request 请求
     * @return 操作后的状态
     */
    @PostMapping(value = "operate", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.EXECUTE)
    public IJsonMessage<JSONObject> operate(@ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.ssh_tunnel_not_exist.f859") String id,
                                            @ValidatorItem(value = ValidatorRule.NOT_BLANK, msg = "i18n.ssh_project_operate_unsupported.3d18") String opt,
                                            HttpServletRequest request) {
        JSONObject jsonObject = new JSONObject();
        try {
            SshTunnelModel model = sshTunnelService.operate(id, opt, request);
            jsonObject.put("status", model.getLastStatus());
            jsonObject.put("message", StrUtil.nullToEmpty(model.getLastStatusMsg()));
            jsonObject.put("listenPort", model.getListenPort());
            if (model.statusEnum() == SshTunnelStatus.ERROR) {
                return new JsonMessage<>(406, StrUtil.emptyToDefault(model.getLastStatusMsg(), I18nMessageUtil.get("i18n.ssh_tunnel_start_failed.ec75")), jsonObject);
            }
            return JsonMessage.success("", jsonObject);
        } catch (Exception e) {
            jsonObject.put("status", SshTunnelStatus.ERROR.name());
            jsonObject.put("message", StrUtil.nullToEmpty(e.getMessage()));
            return new JsonMessage<>(406, StrUtil.emptyToDefault(e.getMessage(), I18nMessageUtil.get("i18n.ssh_tunnel_start_failed.ec75")), jsonObject);
        }
    }

    /**
     * 实时状态（单条 id 或批量 ids）
     *
     * @param id      隧道 id
     * @param ids     隧道 id 列表（JSON 数组字符串）
     * @param request 请求
     * @return 状态集合
     */
    @PostMapping(value = "status", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<JSONObject> status(String id, String ids, HttpServletRequest request) {
        JSONObject result = new JSONObject();
        if (StrUtil.isNotEmpty(ids)) {
            JSONArray jsonArray = JSONArray.parseArray(ids);
            for (Object item : jsonArray) {
                this.fillStatus(result, item.toString(), request);
            }
            return JsonMessage.success("", result);
        }
        Assert.hasText(id, I18nMessageUtil.get("i18n.ssh_tunnel_not_exist.f859"));
        this.fillStatus(result, id, request);
        return JsonMessage.success("", result);
    }

    private void fillStatus(JSONObject result, String id, HttpServletRequest request) {
        SshTunnelModel model = sshTunnelService.getItem(id, request);
        JSONObject item = new JSONObject();
        item.put("status", model.getLastStatus());
        item.put("message", StrUtil.nullToEmpty(model.getLastStatusMsg()));
        result.put(id, item);
    }

    /**
     * 分组列表（下拉用）
     *
     * @param request 请求
     * @return 分组
     */
    @PostMapping(value = "list-group", produces = MediaType.APPLICATION_JSON_VALUE)
    @Feature(method = MethodFeature.LIST)
    public IJsonMessage<List<String>> listGroup(HttpServletRequest request) {
        return JsonMessage.success("", sshTunnelService.listGroup(request));
    }
}
