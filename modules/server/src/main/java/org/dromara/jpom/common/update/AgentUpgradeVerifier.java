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

import cn.hutool.core.util.StrUtil;
import cn.keepbx.jpom.model.JsonMessage;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.common.i18n.I18nMessageUtil;

/**
 * 在线升级结果判定：升级后请求节点 {@code /info}，版本等于目标版本才算成功
 *
 * <p>历史行为把「能重连上」当成升级成功：节点重启后版本没变（升级包没落地、插件端安装失败、
 * 只重启了旧进程）也会回「重启完成」，页面显示升级成功但实时版本还是旧的，用户以为已经修好。
 * WS 与 HTTP 两条升级通道都必须用同一个口径判定：目标版本来自选中的升级包，
 * 判定依据来自节点自己上报的 manifest.version。</p>
 *
 * <p>{@link #verify(JSONObject, String)} 是纯函数，不依赖 Spring 容器与网络，便于单测覆盖
 * 「版本一致 = 成功」「版本不一致 = 失败」两个分支。</p>
 *
 * @author jpom
 * @since 2.11.16.2
 */
public final class AgentUpgradeVerifier {

    /**
     * 升级后版本与目标版本不一致（参数：节点当前版本、目标版本）
     */
    public static final String VERSION_NOT_CHANGED_KEY = "i18n.upgrade_version_not_changed.3d18";

    private AgentUpgradeVerifier() {
    }

    /**
     * 按 {@code /info} 响应判定升级结果
     *
     * @param infoMessage     {@code /info} 的响应（可为空，空按「还没起来、继续等」处理）
     * @param expectedVersion 目标版本（升级包版本）
     * @return 判定结果
     */
    public static Outcome verify(JsonMessage<?> infoMessage, String expectedVersion) {
        if (infoMessage == null) {
            return Outcome.failed(null);
        }
        if (!infoMessage.success()) {
            return Outcome.failed(StrUtil.toStringOrNull(infoMessage.getMsg()));
        }
        Object data = infoMessage.getData();
        return verify(data == null ? null : JSONObject.from(data), expectedVersion);
    }

    /**
     * 按 {@code /info} 的 data 判定升级结果
     *
     * @param infoData        {@code /info} 响应的 data
     * @param expectedVersion 目标版本（升级包版本，允许带 v 前缀）
     * @return 判定结果
     */
    public static Outcome verify(JSONObject infoData, String expectedVersion) {
        String runningVersion = StrUtil.emptyToDefault(AgentPackageResolver.resolveVersion(infoData), StrUtil.EMPTY);
        String expected = AgentPackageResolver.normalizeVersion(expectedVersion);
        if (StrUtil.isBlank(expected)) {
            // 没有目标版本（升级包未带版本信息）时无法判定，按失败处理，避免把没升级的节点报成成功
            return Outcome.failed(StrUtil.format(I18nMessageUtil.get(VERSION_NOT_CHANGED_KEY),
                StrUtil.emptyToDefault(runningVersion, "--"), "--"));
        }
        if (StrUtil.equals(expected, AgentPackageResolver.normalizeVersion(runningVersion))) {
            return Outcome.success(runningVersion);
        }
        return Outcome.failed(StrUtil.format(I18nMessageUtil.get(VERSION_NOT_CHANGED_KEY),
            StrUtil.emptyToDefault(runningVersion, "--"), expected));
    }

    /**
     * 升级结果：成功时带节点当前版本，失败时带失败原因
     */
    public static final class Outcome {

        private final boolean success;
        private final String version;
        private final String message;

        private Outcome(boolean success, String version, String message) {
            this.success = success;
            this.version = version;
            this.message = message;
        }

        /**
         * 判定成功
         *
         * @param version 节点当前版本（已等于目标版本）
         * @return 结果
         */
        public static Outcome success(String version) {
            return new Outcome(true, version, StrUtil.EMPTY);
        }

        /**
         * 判定失败（节点还没起来、版本不一致等，调用方继续重试）
         *
         * @param message 失败原因
         * @return 结果
         */
        public static Outcome failed(String message) {
            return new Outcome(false, StrUtil.EMPTY, StrUtil.toStringOrNull(message));
        }

        /**
         * 是否升级成功
         *
         * @return true 成功
         */
        public boolean isSuccess() {
            return success;
        }

        /**
         * 节点当前版本
         *
         * @return 版本号，失败时为空串
         */
        public String getVersion() {
            return version;
        }

        /**
         * 失败原因
         *
         * @return 失败原因，成功时为空串
         */
        public String getMessage() {
            return message;
        }
    }
}
