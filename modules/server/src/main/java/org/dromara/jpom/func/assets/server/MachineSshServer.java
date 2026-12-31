/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.func.assets.server;

import cn.hutool.core.collection.CollStreamUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.comparator.CompareUtil;
import cn.hutool.core.convert.Convert;
import cn.hutool.core.date.DateTime;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.date.SystemClock;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.io.IoUtil;
import cn.hutool.core.lang.Opt;
import cn.hutool.core.map.CaseInsensitiveMap;
import cn.hutool.core.util.*;
import cn.hutool.cron.task.Task;
import cn.hutool.db.Entity;
import cn.hutool.extra.ssh.JschUtil;
import cn.keepbx.jpom.Type;
import cn.keepbx.jpom.event.IAsyncLoad;
import com.alibaba.fastjson2.JSONObject;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import lombok.Lombok;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.JpomApplication;
import org.dromara.jpom.common.Const;
import org.dromara.jpom.common.ILoadEvent;
import org.dromara.jpom.common.ServerConst;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.common.update.AgentEngine;
import org.dromara.jpom.configuration.AssetsConfig;
import org.dromara.jpom.cron.CronUtils;
import org.dromara.jpom.dialect.DialectUtil;
import org.dromara.jpom.func.assets.AssetsExecutorPoolService;
import org.dromara.jpom.func.assets.model.MachineSshModel;
import org.dromara.jpom.func.system.service.ClusterInfoService;
import org.dromara.jpom.model.data.SshModel;
import org.dromara.jpom.plugin.IWorkspaceEnvPlugin;
import org.dromara.jpom.plugin.PluginFactory;
import org.dromara.jpom.plugins.ISshInfo;
import org.dromara.jpom.plugins.JschUtils;
import org.dromara.jpom.service.connect.ConnectFailureGuard;
import org.dromara.jpom.service.h2db.BaseDbService;
import org.dromara.jpom.service.node.ssh.SshService;
import org.dromara.jpom.system.ExtConfigBean;
import org.dromara.jpom.util.StringUtil;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import jakarta.annotation.Resource;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * @author bwcx_jzy
 * @since 2023/2/25
 */
@Service
@Slf4j
public class MachineSshServer extends BaseDbService<MachineSshModel> implements ILoadEvent, IAsyncLoad, Task {
    private static final String CRON_ID = "ssh-monitor";
    /**
     * 连接失败收敛守卫的 key 前缀
     */
    private static final String GUARD_KEY_PREFIX = "ssh-asset:";
    /**
     * 监控暂停状态（管理员手工禁用监控为 2）
     */
    private static final int STATUS_PAUSED = 3;
    /**
     * 「立即重试」的最小间隔（毫秒）
     * <p>
     * 连点会串行发起多次 SSH 登录，凭据仍错误时等于人为制造登录失败风暴（还可能触发目标机的
     * fail2ban / sshd MaxStartups 限制），因此同一资产在该间隔内只允许一次重试。
     */
    private static final long RETRY_MIN_INTERVAL_MILLIS = 5000L;
    @Resource
    @Lazy
    private SshService sshService;
    @Resource
    private ConnectFailureGuard connectFailureGuard;

    /**
     * 「立即重试」的最近一次触发时间，key 为资产 ID
     */
    private final Map<String, Long> retryAttemptAtMap = new ConcurrentHashMap<>();

    private final JpomApplication jpomApplication;
    private final ClusterInfoService clusterInfoService;
    private final AssetsConfig assetsConfig;
    private final AssetsExecutorPoolService assetsExecutorPoolService;

    public MachineSshServer(JpomApplication jpomApplication,
                            ClusterInfoService clusterInfoService,
                            AssetsConfig assetsConfig,
                            AssetsExecutorPoolService assetsExecutorPoolService) {
        this.jpomApplication = jpomApplication;
        this.clusterInfoService = clusterInfoService;
        this.assetsConfig = assetsConfig;
        this.assetsExecutorPoolService = assetsExecutorPoolService;
    }

    @Override
    protected void fillInsert(MachineSshModel machineSshModel) {
        super.fillInsert(machineSshModel);
        machineSshModel.setGroupName(StrUtil.emptyToDefault(machineSshModel.getGroupName(), Const.DEFAULT_GROUP_NAME.get()));
        machineSshModel.setStatus(ObjectUtil.defaultIfNull(machineSshModel.getStatus(), 0));
    }

    @Override
    protected void fillSelectResult(MachineSshModel data) {
        if (data == null) {
            return;
        }
        if (!StrUtil.startWithIgnoreCase(data.getPassword(), ServerConst.REF_WORKSPACE_ENV)) {
            // 隐藏密码字段
            data.setPassword(null);
        }
        //data.setPassword(null);
        data.setPrivateKey(null);
    }

    @Override
    public void afterPropertiesSet(ApplicationContext applicationContext) throws Exception {
        long count = this.count();
        if (count != 0) {
            log.debug(I18nMessageUtil.get("i18n.ssh_data_repair_not_needed.203f"), count);
            return;
        }
        // 迁移旧数据
        List<SshModel> list = sshService.list(false);
        if (CollUtil.isEmpty(list)) {
            log.debug(I18nMessageUtil.get("i18n.no_ssh_info_no_need_to_fix_machine_data.0946"));
            return;
        }
        Map<String, List<SshModel>> sshMap = CollStreamUtil.groupByKey(list, sshModel -> StrUtil.format("{} {} {} {}", sshModel.getHost(), sshModel.getPort(), sshModel.getUser(), sshModel.getConnectType()));
        List<MachineSshModel> machineSshModels = new ArrayList<>(sshMap.size());
        for (Map.Entry<String, List<SshModel>> entry : sshMap.entrySet()) {
            List<SshModel> value = entry.getValue();
            // 排序，最近更新过优先
            value.sort((o1, o2) -> CompareUtil.compare(o2.getModifyTimeMillis(), o1.getModifyTimeMillis()));
            SshModel first = CollUtil.getFirst(value);
            if (value.size() > 1) {
                log.warn(I18nMessageUtil.get("i18n.multiple_ssh_addresses_found.b3f7"), entry.getKey(), first.getName());
            }
            machineSshModels.add(this.sshInfoToMachineSsh(first));
        }
        this.insert(machineSshModels);
        log.info(I18nMessageUtil.get("i18n.machines_ssh_data_fixed.1387"), machineSshModels.size());
        // 更新 ssh 的机器id
        for (MachineSshModel value : machineSshModels) {
            Entity entity = Entity.create();
            entity.set("machineSshId", value.getId());
            Entity where = Entity.create();
            where.set("host", value.getHost());
            where.set("port", value.getPort());
            // 关键词，如果不加 ` 会查询不出结果
            where.set(DialectUtil.wrapField("user"), value.getUser());
            where.set("connectType", value.getConnectType());
            int update = sshService.update(entity, where);
            Assert.state(update > 0, I18nMessageUtil.get("i18n.update_ssh_machine_id_failed.bd24") + value.getName());
        }
    }

    private MachineSshModel sshInfoToMachineSsh(SshModel sshModel) {
        MachineSshModel machineSshModel = new MachineSshModel();
        machineSshModel.setName(sshModel.getName());
        machineSshModel.setGroupName(sshModel.getGroup());
        machineSshModel.setHost(sshModel.getHost());
        machineSshModel.setPort(sshModel.getPort());
        machineSshModel.setUser(sshModel.getUser());
        machineSshModel.setCharset(sshModel.getCharset());
        machineSshModel.setTimeout(sshModel.getTimeout());
        machineSshModel.setPrivateKey(sshModel.getPrivateKey());
        machineSshModel.setPassword(sshModel.getPassword());
        machineSshModel.setConnectType(sshModel.getConnectType());
        machineSshModel.setCreateTimeMillis(sshModel.getCreateTimeMillis());
        machineSshModel.setModifyTimeMillis(sshModel.getModifyTimeMillis());
        machineSshModel.setModifyUser(sshModel.getModifyUser());
        return machineSshModel;
    }

    @Override
    public int getOrder() {
        return HIGHEST_PRECEDENCE + 1;
    }

    @Override
    public void startLoad() {
        String monitorCron = this.sshConfig().getMonitorCron();
        String cron = Opt.ofBlankAble(monitorCron).orElse("0 0/1 * * * ?");
        CronUtils.add(CRON_ID, cron, () -> MachineSshServer.this);
    }

    @Override
    public void execute() {
        Entity entity = new Entity();
        if (clusterInfoService.isMultiServer()) {
            List<String> linkGroups = clusterInfoService.currentLinkGroups();
            if (CollUtil.isEmpty(linkGroups)) {
                // 未绑定分组时退化为监控全部分组，不能整轮跳过
                log.warn(I18nMessageUtil.get("i18n.cluster_not_bound_group_monitor_all_assets.b885"));
            } else {
                entity.set("groupName", linkGroups);
            }
        }
        List<MachineSshModel> list = this.listByEntity(entity, false);
        if (CollUtil.isEmpty(list)) {
            return;
        }
        this.checkList(list);
    }

    private void checkList(List<MachineSshModel> monitorModels) {
        monitorModels.forEach(monitorModel -> assetsExecutorPoolService.execute(() -> this.updateMonitor(monitorModel)));
    }

    /**
     * 执行监控 ssh
     *
     * @param machineSshModel 资产 ssh
     */
    private void updateMonitor(MachineSshModel machineSshModel) {
        List<String> monitorGroupName = this.sshConfig().getDisableMonitorGroupName();
        if (CollUtil.containsAny(monitorGroupName, CollUtil.newArrayList(machineSshModel.getGroupName(), "*"))) {
            // 禁用监控
            if (machineSshModel.getStatus() != null && machineSshModel.getStatus() == 2) {
                // 不需要更新
                return;
            }
            this.updateStatus(machineSshModel.id(), 2, this.disableMonitorMessage(machineSshModel));
            return;
        }
        String guardKey = this.guardKey(machineSshModel.getId());
        if (!connectFailureGuard.allowAttempt(guardKey)) {
            // 连续失败后正在退避或已停止自动重试，本轮不建立连接（避免继续产生登录失败）
            this.updatePausedStatus(machineSshModel, connectFailureGuard.state(guardKey));
            return;
        }
        Session session = null;
        try {
            InputStream sshExecTemplateInputStream = ExtConfigBean.getConfigResourceInputStream("/ssh/monitor-script.sh");
            String sshExecTemplate = IoUtil.readUtf8(sshExecTemplateInputStream);
            Map<String, String> map = new HashMap<>(10);
            map.put("JPOM_AGENT_PID_TAG", Type.Agent.getTag());
            sshExecTemplate = StringUtil.formatStrByMap(sshExecTemplate, map);
            Charset charset = machineSshModel.charset();
            //
            session = this.getSessionByModelNoFill(machineSshModel);
            int timeout = machineSshModel.timeout();
            List<String> listStr = new ArrayList<>();
            List<String> error = new ArrayList<>();
            JschUtils.execCallbackLine(session, charset, timeout, sshExecTemplate, StrUtil.EMPTY, listStr::add, error::add);
            // 连接与命令执行都成功，说明凭据有效，清空失败计数（后续解析异常不算连接失败）
            connectFailureGuard.recordSuccess(guardKey);
            this.updateMonitorInfo(machineSshModel, listStr, error);
        } catch (Exception e) {
            String message = e.getMessage();
            if (StrUtil.containsIgnoreCase(message, "timeout")) {
                log.error(I18nMessageUtil.get("i18n.monitor_ssh_timeout.59fd"), machineSshModel.getName(), message);
            } else {
                log.error(I18nMessageUtil.get("i18n.monitor_ssh_exception.e9ce"), machineSshModel.getName(), e);
            }
            if (!ConnectFailureGuard.isCredentialFailure(e)) {
                // 主机不可达、连接/命令执行超时、脚本输出异常都不是凭据问题：只记录与更新状态，
                // 不进入退避计数，避免目标机重启或网络抖动把资产在几分钟内推到「停止自动监控」
                this.updateStatus(machineSshModel.getId(), 0, message);
                return;
            }
            ConnectFailureGuard.FailureState state = connectFailureGuard.recordFailure(guardKey, message);
            if (state != null && state.paused()) {
                // 暂停/停止只改状态与提示：资产上一次探测到的 java/docker/OS 信息仍然有效，不能清空
                this.updateStatusOnly(machineSshModel.getId(), STATUS_PAUSED, this.guardMessage(machineSshModel.getName(), state));
            } else {
                this.updateStatus(machineSshModel.getId(), 0, message);
            }
        } finally {
            JschUtil.close(session);
        }
    }

    /**
     * SSH 资产配置（按需读取，避免构造期缓存到尚未完成绑定的空配置）
     *
     * @return 配置
     */
    private AssetsConfig.SshConfig sshConfig() {
        return this.assetsConfig.getSsh();
    }

    /**
     * 连接目标标识
     *
     * @param id 资产 ID
     * @return 守卫 key
     */
    private String guardKey(String id) {
        return GUARD_KEY_PREFIX + id;
    }

    /**
     * 处于退避/停止状态时更新资产状态，停止后不再每分钟写库
     *
     * @param machineSshModel 资产
     * @param state           守卫状态
     */
    private void updatePausedStatus(MachineSshModel machineSshModel, ConnectFailureGuard.FailureState state) {
        if (state == null) {
            return;
        }
        if (state.isStopped() && Integer.valueOf(STATUS_PAUSED).equals(machineSshModel.getStatus())) {
            // 已停止且状态已落库，不再重复写
            return;
        }
        this.updateStatusOnly(machineSshModel.getId(), STATUS_PAUSED, this.guardMessage(machineSshModel.getName(), state));
    }

    /**
     * 失败收敛提示文案
     *
     * @param name  资产名称
     * @param state 守卫状态
     * @return 提示
     */
    private String guardMessage(String name, ConnectFailureGuard.FailureState state) {
        // 暂停/停止后不再建连，界面提示必须自带失败次数、剩余等待与最后错误，否则用户看不到原因
        String lastError = Opt.ofBlankAble(state.getLastError())
            .orElseGet(() -> I18nMessageUtil.get("i18n.ssh_monitor_no_error_detail.7c6f"));
        if (state.isStopped()) {
            return StrUtil.format(I18nMessageUtil.get("i18n.monitor_ssh_retry_stopped_detail.7c2b"), name, state.getFailCount(), lastError);
        }
        return StrUtil.format(I18nMessageUtil.get("i18n.monitor_ssh_retry_paused_detail.7c1b"), name, state.getFailCount(), state.remainingSeconds(), lastError);
    }

    /**
     * 分组命中「禁用监控」名单时的提示
     *
     * @param machineSshModel 资产
     * @return 提示（含命中原因，便于用户判断是该改分组还是改配置）
     */
    private String disableMonitorMessage(MachineSshModel machineSshModel) {
        String groupName = StrUtil.emptyToDefault(machineSshModel.getGroupName(), StrUtil.DASHED);
        return StrUtil.format(I18nMessageUtil.get("i18n.ssh_monitor_group_disabled.7c4d"), machineSshModel.getName(), groupName);
    }

    /**
     * 立即重试监控（人工修复入口）：清空失败计数并同步执行一次监控
     *
     * @param id 资产 ID
     * @return 重试后的资产状态
     */
    public MachineSshModel retryMonitor(String id) {
        MachineSshModel machineSshModel = this.getByKey(id, false);
        Assert.notNull(machineSshModel, I18nMessageUtil.get("i18n.ssh_not_exist.2e40"));
        this.assertRetryInterval(id);
        connectFailureGuard.reset(this.guardKey(id));
        this.updateMonitor(machineSshModel);
        // 重新读取（脱敏后的）结果
        return this.getByKey(id);
    }

    /**
     * 「立即重试」频率限制：同一资产 {@link #RETRY_MIN_INTERVAL_MILLIS} 内只允许触发一次
     * <p>
     * 判断与占用在同一个原子操作里完成，连点或多标签页并发只有一个请求能真正发起登录，
     * 其余的当场返回提示，避免凭据仍旧错误时把目标机 sshd 打满。
     *
     * @param id 资产 ID
     */
    private void assertRetryInterval(String id) {
        long now = System.currentTimeMillis();
        long[] waitMillis = new long[1];
        this.retryAttemptAtMap.compute(id, (key, lastAttemptAt) -> {
            if (lastAttemptAt != null) {
                long elapsed = now - lastAttemptAt;
                if (elapsed >= 0 && elapsed < RETRY_MIN_INTERVAL_MILLIS) {
                    waitMillis[0] = RETRY_MIN_INTERVAL_MILLIS - elapsed;
                    return lastAttemptAt;
                }
            }
            return now;
        });
        Assert.state(waitMillis[0] <= 0, () -> StrUtil.format(
            I18nMessageUtil.get("i18n.retry_monitor_too_frequent.7c3c"),
            (waitMillis[0] + 999) / 1000));
    }

    /**
     * 清空失败计数：修改密码/密钥等连接配置后调用，让下一次监控按原频率重试
     *
     * @param id 资产 ID
     */
    public void resetMonitorGuard(String id) {
        if (StrUtil.isNotEmpty(id)) {
            connectFailureGuard.reset(this.guardKey(id));
        }
    }

    /**
     * 解析监控执行结果
     *
     * @param machineSshModel 监控的ssh
     * @param listStr         结果信息
     * @param errorList       错误信息
     */
    private void updateMonitorInfo(MachineSshModel machineSshModel, List<String> listStr, List<String> errorList) {
        String error = CollUtil.join(errorList, StrUtil.LF);
        if (StrUtil.isNotEmpty(error)) {
            log.error(I18nMessageUtil.get("i18n.ssh_monitor_execution_error.2d3c"), machineSshModel.getName(), error);
        }
        if (log.isDebugEnabled()) {
            log.debug(I18nMessageUtil.get("i18n.ssh_monitor_info_result.a660"), machineSshModel.getName(), CollUtil.join(listStr, StrUtil.LF), error);
        }
        if (CollUtil.isEmpty(listStr)) {
            this.updateStatus(machineSshModel.getId(), 1, I18nMessageUtil.get("i18n.empty_execution_result.9fe8") + error);
            return;
        }
        Map<String, List<String>> map = new CaseInsensitiveMap<>(listStr.size());
        for (String strItem : listStr) {
            String key = StrUtil.subBefore(strItem, StrUtil.COLON, false);
            List<String> list = map.computeIfAbsent(key, s2 -> new ArrayList<>());
            list.add(StrUtil.subAfter(strItem, StrUtil.COLON, false));
        }
        MachineSshModel update = new MachineSshModel();
        update.setId(machineSshModel.getId());
        update.setStatus(1);
        update.setOsName(this.getFirstValue(map, "os name"));
        update.setOsVersion(this.getFirstValue(map, "os version"));
        update.setOsLoadAverage(CollUtil.join(map.get("load average"), StrUtil.COMMA));
        String uptime = this.getFirstValue(map, "uptime");
        if (StrUtil.isNotEmpty(uptime)) {
            try {
                // 可能有时区问题
                DateTime dateTime = DateUtil.parse(uptime);
                update.setOsSystemUptime((SystemClock.now() - dateTime.getTime()));
            } catch (Exception e) {
                error = error + I18nMessageUtil.get("i18n.parse_system_start_time_error.112c") + e.getMessage();
                update.setOsSystemUptime(0L);
            }
        }
        update.setOsCpuCores(Convert.toInt(this.getFirstValue(map, "cpu core"), 0));
        update.setHostName(this.getFirstValue(map, "hostname"));
        update.setOsCpuIdentifierName(this.getFirstValue(map, "model name"));
        // kb
        Long memoryTotal = Convert.toLong(this.getFirstValue(map, "memory total"), 0L);
        Long memoryUsed = Convert.toLong(this.getFirstValue(map, "memory used"), 0L);
        update.setOsMoneyTotal(memoryTotal * 1024);
        error = Opt.ofBlankAble(error).map(s -> I18nMessageUtil.get("i18n.error_info.99ed") + s).orElse(StrUtil.EMPTY);
        update.setStatusMsg(I18nMessageUtil.get("i18n.execution_succeeded.f56c") + error);
        update.setOsOccupyCpu(Convert.toDouble(this.getFirstValue(map, "cpu usage"), -0D));
        if (memoryTotal > 0) {
            update.setOsOccupyMemory(NumberUtil.div(memoryUsed, memoryTotal, 2).doubleValue());
        } else {
            update.setOsOccupyMemory(-0D);
        }
        List<String> list = map.get("disk info");
        update.setOsMaxOccupyDisk(-0D);
        update.setOsMaxOccupyDiskName(StrUtil.EMPTY);
        if (CollUtil.isNotEmpty(list)) {
            long total = 0;
            for (String s : list) {
                List<String> trim = StrUtil.splitTrim(s, StrUtil.COLON);
                long total1 = Convert.toLong(CollUtil.get(trim, 1), 0L);
                total += total1;
                long used = Convert.toLong(CollUtil.get(trim, 2), 0L);
                // 计算最大的硬盘占用
                if (total1 > 0) {
                    Double osMaxOccupyDisk = update.getOsMaxOccupyDisk();
                    osMaxOccupyDisk = ObjectUtil.defaultIfNull(osMaxOccupyDisk, 0D);
                    double occupyDisk = NumberUtil.div(used, total1, 2);
                    if (occupyDisk > osMaxOccupyDisk) {
                        update.setOsMaxOccupyDisk(occupyDisk);
                        update.setOsMaxOccupyDiskName(CollUtil.getFirst(trim));
                    }
                }
            }
            update.setOsFileStoreTotal(total * 1024);
        }
        update.setJavaVersion(this.getFirstValue(map, "java version"));
        Integer agentPid = Convert.toInt(this.getFirstValue(map, "jpom agent pid"));
        update.setJpomAgentPid(agentPid);
        // 插件端进程可能是 Java 也可能是 Go 实现：脚本同时上报引擎列表，未探测到进程时置空（界面显示未安装）
        update.setJpomEngine(AgentEngine.normalizeDetected(this.getFirstValue(map, "jpom agent engine"), agentPid));
        //
        String dockerPath = this.getFirstValue(map, "docker path");
        String dockerVersion = this.getFirstValue(map, "docker version");
        if (StrUtil.isAllNotEmpty(dockerVersion, dockerPath)) {
            JSONObject jsonObject = new JSONObject();
            jsonObject.put("version", dockerVersion);
            jsonObject.put("path", dockerPath);
            update.setDockerInfo(jsonObject.toString());
        } else {
            update.setDockerInfo(StrUtil.EMPTY);
        }
        this.updateById(update);
    }

    private String getFirstValue(Map<String, List<String>> map, String name) {
        List<String> list = map.get(name);
        String first = CollUtil.getFirst(list);
        // 内存获取可能最后存在 ：
        return StrUtil.removeSuffix(first, StrUtil.COLON);
    }

    /**
     * 更新 ssh状态，并清空监控探测结果
     * <p>
     * 只用于「无法连接」：连不上时上一次的 java 版本、插件端进程、docker、OS 占用都已不可信，
     * 保留反而会误导。暂停/停止/禁用监控请用 {@link #updateStatusOnly(String, int, String)}。
     *
     * @param id     ID
     * @param status 状态值
     * @param msg    错误消息
     */
    private void updateStatus(String id, int status, String msg) {
        MachineSshModel machineSshModel = new MachineSshModel();
        machineSshModel.setId(id);
        machineSshModel.setStatus(status);
        machineSshModel.setStatusMsg(msg);
        //
        machineSshModel.setOsLoadAverage("-");
        machineSshModel.setOsOccupyCpu(-1D);
        machineSshModel.setOsMaxOccupyDisk(-1D);
        machineSshModel.setOsOccupyMemory(-1D);
        machineSshModel.setDockerInfo("");
        machineSshModel.setJavaVersion("");
        machineSshModel.setJpomAgentPid(0);
        machineSshModel.setJpomEngine(StrUtil.EMPTY);
        super.updateById(machineSshModel);
    }

    /**
     * 只更新状态与提示，保留上一次监控到的资产信息
     * <p>
     * 用于「监控已暂停 / 已禁用监控」：此时只是停止建立连接，java 版本、插件端进程、docker、OS
     * 等信息仍是最后一次探测结果，清空会让列表显示成「no java / docker 未安装」，把暂停误读成环境坏了。
     *
     * @param id     ID
     * @param status 状态值
     * @param msg    提示消息
     */
    private void updateStatusOnly(String id, int status, String msg) {
        MachineSshModel machineSshModel = new MachineSshModel();
        machineSshModel.setId(id);
        machineSshModel.setStatus(status);
        machineSshModel.setStatusMsg(msg);
        super.updateById(machineSshModel);
    }

    /**
     * 获取 ssh 回话
     * GLOBAL
     *
     * @param sshModel sshModel
     * @return session
     */
    public Session getSessionByModel(MachineSshModel sshModel) {
        MachineSshModel model = this.getByKey(sshModel.getId(), false);
        Optional.ofNullable(model).ifPresent(machineSshModel -> {
            sshModel.setPassword(StrUtil.emptyToDefault(sshModel.getPassword(), machineSshModel.getPassword()));
            sshModel.setPrivateKey(StrUtil.emptyToDefault(sshModel.getPrivateKey(), machineSshModel.getPrivateKey()));
        });
        return this.getSessionByModelNoFill(sshModel);
    }

    /**
     * 获取 ssh 回话
     * GLOBAL
     *
     * @param sshModel sshModel
     * @return session
     */
    public Session getSessionByModelNoFill(ISshInfo sshModel) {
        String workspaceId = ServerConst.WORKSPACE_GLOBAL;
        if (sshModel instanceof MachineSshModel) {
            SshModel sshModel1 = sshService.getByMachineSshId(((MachineSshModel) sshModel).getId());
            if (sshModel1 != null) {
                workspaceId = sshModel1.getWorkspaceId();
            }
        }
        Assert.notNull(sshModel, I18nMessageUtil.get("i18n.no_ssh_info.a8ec"));
        Session session = null;
        int timeout = sshModel.timeout();
        MachineSshModel.ConnectType connectType = sshModel.connectType();
        String user = sshModel.user();
        String password = sshModel.password();
        // 转化密码字段
        IWorkspaceEnvPlugin plugin = (IWorkspaceEnvPlugin) PluginFactory.getPlugin(IWorkspaceEnvPlugin.PLUGIN_NAME);
        try {
            user = plugin.convertRefEnvValue(workspaceId, user);
            password = plugin.convertRefEnvValue(workspaceId, password);
        } catch (Exception e) {
            throw Lombok.sneakyThrow(e);
        }
        if (connectType == MachineSshModel.ConnectType.PASS) {
            session = JschUtil.openSession(sshModel.host(), sshModel.port(), user, password, timeout);

        } else if (connectType == MachineSshModel.ConnectType.PUBKEY) {
            File rsaFile = null;
            String privateKey = sshModel.privateKey();
            byte[] passwordByte = StrUtil.isEmpty(password) ? null : StrUtil.bytes(password);
            //sshModel.password();
            if (StrUtil.startWith(privateKey, URLUtil.FILE_URL_PREFIX)) {
                String rsaPath = StrUtil.removePrefix(privateKey, URLUtil.FILE_URL_PREFIX);
                rsaFile = FileUtil.file(rsaPath);
            } else if (StrUtil.startWith(privateKey, JschUtils.HEADER)) {
                // 直接采用 private key content 登录，无需写入文件
                session = JschUtils.createSession(sshModel.host(),
                    sshModel.port(),
                    user,
                    StrUtil.trim(privateKey),
                    passwordByte);
            } else if (StrUtil.isEmpty(privateKey)) {
                File home = FileUtil.getUserHomeDir();
                Assert.notNull(home, I18nMessageUtil.get("i18n.user_directory_not_found.cfe3"));
                File identity = FileUtil.file(home, ".ssh", "identity");
                rsaFile = FileUtil.isFile(identity) ? identity : null;
                File idRsa = FileUtil.file(home, ".ssh", "id_rsa");
                rsaFile = FileUtil.isFile(idRsa) ? idRsa : rsaFile;
                File idDsa = FileUtil.file(home, ".ssh", "id_dsa");
                rsaFile = FileUtil.isFile(idDsa) ? idDsa : rsaFile;
                Assert.notNull(rsaFile, I18nMessageUtil.get("i18n.user_directory_not_found_private_key_info.6ce4"));
            } else {
                //这里的实现，用于把 private key 写入到一个临时文件中，此方式不太采取
                File tempPath = jpomApplication.getTempPath();
                String sshFile = StrUtil.emptyToDefault(sshModel.id(), IdUtil.fastSimpleUUID());
                rsaFile = FileUtil.file(tempPath, "ssh", sshFile);
                FileUtil.writeString(privateKey, rsaFile, CharsetUtil.UTF_8);
            }
            // 如果是私钥正文，则 session 已经初始化了
            if (session == null) {
                // 简要私钥文件是否存在
                Assert.state(FileUtil.isFile(rsaFile), I18nMessageUtil.get("i18n.private_key_file_not_found.4ad9") + FileUtil.getAbsolutePath(rsaFile));
                session = JschUtil.createSession(sshModel.host(),
                    sshModel.port(), user, FileUtil.getAbsolutePath(rsaFile), passwordByte);
            }
            try {
                session.setServerAliveInterval(timeout);
                session.setServerAliveCountMax(5);
            } catch (JSchException e) {
                log.warn(I18nMessageUtil.get("i18n.ssh_server_alive_interval_config_error.1f11"), e);
            }
            try {
                session.connect(timeout);
            } catch (JSchException e) {
                throw Lombok.sneakyThrow(e);
            }
        } else {
            throw new IllegalArgumentException(I18nMessageUtil.get("i18n.unsupported_mode.501d"));
        }

        return session;
    }
}
