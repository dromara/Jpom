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

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.io.StreamProgress;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpUtil;
import cn.keepbx.jpom.event.IAsyncLoad;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.JpomApplication;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.service.system.SystemParametersServer;
import org.lionsoul.ip2region.service.Config;
import org.lionsoul.ip2region.service.ConfigBuilder;
import org.lionsoul.ip2region.service.Ip2Region;
import org.lionsoul.ip2region.xdb.Header;
import org.lionsoul.ip2region.xdb.Searcher;
import org.lionsoul.ip2region.xdb.Version;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * IP 归属地服务（离线库 ip2region，支持 IPv4/IPv6、自动更新与手动导入）
 *
 * @author jpom
 * @since 2026-12-29
 */
@Service
@Slf4j
public class IpRegionService implements IAsyncLoad {

    private static final String DIR_NAME = "ipregion";
    private static final String V4_FILE = "ip2region_v4.xdb";
    private static final String V6_FILE = "ip2region_v6.xdb";
    private static final long MAX_FILE_SIZE = 200L * 1024 * 1024;
    private static final int SEARCHERS = 4;

    private final SystemParametersServer systemParametersServer;
    private final AtomicBoolean updating = new AtomicBoolean(false);
    private final Object loadLock = new Object();
    private volatile Ip2Region ip2Region;

    public IpRegionService(SystemParametersServer systemParametersServer) {
        this.systemParametersServer = systemParametersServer;
    }

    @Override
    public void startLoad() {
        this.reload();
        ScheduledExecutorService scheduler = JpomApplication.getScheduledExecutorService();
        scheduler.scheduleWithFixedDelay(this::checkUpdate, 1, 60, TimeUnit.MINUTES);
    }

    /**
     * 数据目录，测试可覆盖
     */
    protected File dataDir() {
        return FileUtil.file(JpomApplication.getInstance().getDataPath(), DIR_NAME);
    }

    public File v4File() {
        return FileUtil.file(this.dataDir(), V4_FILE);
    }

    public File v6File() {
        return FileUtil.file(this.dataDir(), V6_FILE);
    }

    public IpRegionConfig config() {
        return systemParametersServer.getConfigDefNewInstance(IpRegionConfig.ID, IpRegionConfig.class);
    }

    /**
     * 保存配置
     */
    public IpRegionConfig saveConfig(Boolean autoUpdate, Integer updateIntervalDays, String v4Url, String v6Url) {
        IpRegionConfig config = this.config();
        if (autoUpdate != null) {
            config.setAutoUpdate(autoUpdate);
        }
        if (updateIntervalDays != null) {
            Assert.isTrue(updateIntervalDays >= 1 && updateIntervalDays <= 365,
                I18nMessageUtil.get("i18n.ip_region_interval_invalid.7cc5"));
            config.setUpdateIntervalDays(updateIntervalDays);
        }
        config.setV4Url(this.checkUrl(v4Url));
        config.setV6Url(this.checkUrl(v6Url));
        systemParametersServer.upsert(IpRegionConfig.ID, config, "IP归属地数据库配置");
        return config;
    }

    private String checkUrl(String url) {
        String trim = StrUtil.trim(url);
        if (StrUtil.isBlank(trim)) {
            return StrUtil.EMPTY;
        }
        String lower = trim.toLowerCase();
        Assert.state(lower.startsWith("http://") || lower.startsWith("https://"),
            I18nMessageUtil.get("i18n.ip_region_url_invalid.7c6f"));
        return trim;
    }

    /**
     * 加载/重载数据库文件
     */
    public void reload() {
        synchronized (loadLock) {
            Ip2Region created = null;
            try {
                Config v4 = this.fileConfig(this.v4File(), true);
                Config v6 = this.fileConfig(this.v6File(), false);
                if (v4 != null || v6 != null) {
                    created = Ip2Region.create(v4, v6);
                }
            } catch (Exception e) {
                log.error(I18nMessageUtil.get("i18n.ip_region_load_failed.7c1a"), e);
                return;
            }
            Ip2Region old = this.ip2Region;
            this.ip2Region = created;
            if (old != null) {
                try {
                    old.close(0);
                } catch (Exception e) {
                    log.debug("close old ip2region failed", e);
                }
            }
        }
    }

    private Config fileConfig(File file, boolean v4) throws Exception {
        if (!file.exists() || file.length() <= 0) {
            return null;
        }
        ConfigBuilder builder = Config.custom()
            .setCachePolicy(Config.VIndexCache)
            .setSearchers(SEARCHERS)
            .setXdbPath(file.getAbsolutePath());
        return v4 ? builder.asV4() : builder.asV6();
    }

    /**
     * 查询 IP 归属地，查询不到或未加载数据库返回空字符串
     */
    public String search(String ip) {
        if (StrUtil.isBlank(ip)) {
            return StrUtil.EMPTY;
        }
        String trim = ip.trim();
        String special = specialRegion(trim);
        if (special != null) {
            return special;
        }
        Ip2Region service = this.ip2Region;
        if (service == null) {
            return StrUtil.EMPTY;
        }
        try {
            String region = formatRegion(service.search(trim));
            if ("Reserved".equals(region)) {
                return "保留地址";
            }
            return region;
        } catch (Exception e) {
            log.debug("ip region search failed: {}", ip, e);
            return StrUtil.EMPTY;
        }
    }

    /**
     * 内网/本机/保留地址直接给出可读标签，不依赖归属地数据库
     */
    static String specialRegion(String ip) {
        if (!isIpLiteral(ip)) {
            return null;
        }
        try {
            InetAddress address = InetAddress.getByName(ip);
            if (address.isLoopbackAddress()) {
                return "本机地址";
            }
            if (address.isSiteLocalAddress() || address.isLinkLocalAddress()) {
                return "内网地址";
            }
            byte[] bytes = address.getAddress();
            if (bytes.length == 16 && (bytes[0] & 0xFE) == 0xFC) {
                // fc00::/7 唯一本地地址
                return "内网地址";
            }
            if (address.isAnyLocalAddress()) {
                return "保留地址";
            }
            if (address.isMulticastAddress()) {
                return "组播地址";
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isIpLiteral(String ip) {
        if (StrUtil.isBlank(ip)) {
            return false;
        }
        for (int i = 0; i < ip.length(); i++) {
            char c = ip.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F') || c == '.' || c == ':';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /**
     * 将 ip2region 的 region 字符串格式化为可读文本
     */
    static String formatRegion(String region) {
        if (StrUtil.isBlank(region)) {
            return StrUtil.EMPTY;
        }
        String[] parts = StrUtil.splitToArray(region, '|');
        List<String> list = new ArrayList<>();
        for (int i = 0; i < Math.min(parts.length, 4); i++) {
            String part = StrUtil.trim(parts[i]);
            if (StrUtil.isBlank(part) || "0".equals(part)) {
                continue;
            }
            if (!list.isEmpty() && list.get(list.size() - 1).equals(part)) {
                continue;
            }
            list.add(part);
        }
        return String.join(" ", list);
    }

    /**
     * 校验 xdb 文件格式与 IP 版本
     */
    private void verify(File file, boolean v4) throws Exception {
        Assert.state(file.exists() && file.length() > 0,
            I18nMessageUtil.get("i18n.ip_region_file_invalid.7c4d"));
        Searcher.verifyFromFile(file.getAbsolutePath());
        Header header = Searcher.loadHeaderFromFile(file.getAbsolutePath());
        int expected = v4 ? Version.IPv4VersionNo : Version.IPv6VersionNo;
        Assert.state(header.ipVersion == expected,
            I18nMessageUtil.get("i18n.ip_region_version_invalid.7c5e"));
    }

    private boolean isV4(String version) {
        String v = StrUtil.trim(version);
        if (StrUtil.equalsAnyIgnoreCase(v, "v4", "4", "ipv4")) {
            return true;
        }
        if (StrUtil.equalsAnyIgnoreCase(v, "v6", "6", "ipv6")) {
            return false;
        }
        throw new IllegalArgumentException(I18nMessageUtil.get("i18n.ip_region_version_invalid.7c5e"));
    }

    /**
     * 手动上传导入数据库文件
     */
    public void importFile(MultipartFile file, String version) throws IOException {
        Assert.notNull(file, I18nMessageUtil.get("i18n.ip_region_upload_empty.7cd6"));
        Assert.state(file.getSize() > 0, I18nMessageUtil.get("i18n.ip_region_upload_empty.7cd6"));
        boolean v4 = this.isV4(version);
        File dir = this.dataDir();
        FileUtil.mkdir(dir);
        File temp = FileUtil.file(dir, "upload_" + IdUtil.fastSimpleUUID() + ".tmp");
        try {
            file.transferTo(temp);
            Assert.state(temp.length() <= MAX_FILE_SIZE, I18nMessageUtil.get("i18n.ip_region_file_invalid.7c4d"));
            this.verify(temp, v4);
        } catch (Exception e) {
            FileUtil.del(temp);
            if (e instanceof IllegalArgumentException || e instanceof IllegalStateException) {
                throw (RuntimeException) e;
            }
            if (e instanceof IOException) {
                throw (IOException) e;
            }
            throw new IllegalArgumentException(I18nMessageUtil.get("i18n.ip_region_file_invalid.7c4d"), e);
        }
        this.replace(temp, v4 ? this.v4File() : this.v6File());
        this.reload();
    }

    private void replace(File temp, File target) {
        if (target.exists()) {
            File backup = FileUtil.file(target.getParentFile(), target.getName() + ".bak");
            FileUtil.copy(target, backup, true);
        }
        FileUtil.move(temp, target, true);
    }

    /**
     * 立即更新（异步）
     *
     * @return false 表示已在更新中
     */
    public boolean updateNow() {
        if (!this.updating.compareAndSet(false, true)) {
            return false;
        }
        try {
            ScheduledExecutorService scheduler = JpomApplication.getScheduledExecutorService();
            scheduler.execute(() -> {
                try {
                    this.doUpdate();
                } catch (Exception e) {
                    log.error(I18nMessageUtil.get("i18n.ip_region_update_failed.7c2b"), e);
                    this.recordUpdateResult(false, I18nMessageUtil.get("i18n.ip_region_update_failed.7c2b"));
                } finally {
                    this.updating.set(false);
                }
            });
            return true;
        } catch (Exception e) {
            this.updating.set(false);
            throw e;
        }
    }

    private void doUpdate() {
        IpRegionConfig config = this.config();
        if (StrUtil.isBlank(config.getV4Url()) && StrUtil.isBlank(config.getV6Url())) {
            this.recordUpdateResult(false, I18nMessageUtil.get("i18n.ip_region_url_not_configured.7d02"));
            return;
        }
        boolean changed = false;
        List<String> errors = new ArrayList<>();
        if (StrUtil.isNotBlank(config.getV4Url())) {
            try {
                changed |= this.downloadAndReplace(config.getV4Url(), this.v4File(), true);
            } catch (Exception e) {
                log.error(I18nMessageUtil.get("i18n.ip_region_download_failed.7c3c") + " {}", config.getV4Url(), e);
                errors.add(I18nMessageUtil.get("i18n.ip_region_download_failed.7c3c"));
            }
        }
        if (StrUtil.isNotBlank(config.getV6Url())) {
            try {
                changed |= this.downloadAndReplace(config.getV6Url(), this.v6File(), false);
            } catch (Exception e) {
                log.error(I18nMessageUtil.get("i18n.ip_region_download_failed.7c3c") + " {}", config.getV6Url(), e);
                errors.add(I18nMessageUtil.get("i18n.ip_region_download_failed.7c3c"));
            }
        }
        if (changed) {
            this.reload();
        }
        if (errors.isEmpty()) {
            this.recordUpdateResult(true, I18nMessageUtil.get("i18n.ip_region_update_success.7d01"));
        } else {
            this.recordUpdateResult(false, String.join("; ", errors));
        }
    }

    private void recordUpdateResult(boolean success, String message) {
        try {
            IpRegionConfig config = this.config();
            config.setLastUpdateTime(System.currentTimeMillis());
            config.setLastUpdateSuccess(success);
            config.setLastUpdateMessage(message);
            systemParametersServer.upsert(IpRegionConfig.ID, config, "IP归属地数据库配置");
        } catch (Exception e) {
            log.error("record ip region update result failed", e);
        }
    }

    private boolean downloadAndReplace(String url, File target, boolean v4) {
        if (StrUtil.isBlank(url)) {
            return false;
        }
        File dir = this.dataDir();
        FileUtil.mkdir(dir);
        File temp = FileUtil.file(dir, target.getName() + ".download");
        try {
            FileUtil.del(temp);
            HttpUtil.downloadFileFromUrl(url, temp, 120000, new StreamProgress() {
                @Override
                public void start() {
                }

                @Override
                public void progress(long total, long progressSize) {
                }

                @Override
                public void finish() {
                }
            });
            Assert.state(temp.exists() && temp.length() <= MAX_FILE_SIZE,
                I18nMessageUtil.get("i18n.ip_region_file_invalid.7c4d"));
            this.verify(temp, v4);
            this.replace(temp, target);
            log.info("ip region database updated: {}", target.getName());
            return true;
        } catch (Exception e) {
            FileUtil.del(temp);
            throw new IllegalStateException(I18nMessageUtil.get("i18n.ip_region_download_failed.7c3c"), e);
        }
    }

    private void checkUpdate() {
        try {
            IpRegionConfig config = this.config();
            if (!Boolean.TRUE.equals(config.getAutoUpdate())) {
                return;
            }
            if (this.updating.get()) {
                return;
            }
            if (!this.updateDue(config)) {
                return;
            }
            this.updateNow();
        } catch (Exception e) {
            log.error(I18nMessageUtil.get("i18n.ip_region_update_failed.7c2b"), e);
        }
    }

    private boolean updateDue(IpRegionConfig config) {
        long interval = Math.max(1, config.getUpdateIntervalDays() == null ? 7 : config.getUpdateIntervalDays());
        long intervalMillis = TimeUnit.DAYS.toMillis(interval);
        if (StrUtil.isNotBlank(config.getV4Url())) {
            if (this.overdue(this.v4File(), intervalMillis)) {
                return true;
            }
        }
        if (StrUtil.isNotBlank(config.getV6Url())) {
            if (this.overdue(this.v6File(), intervalMillis)) {
                return true;
            }
        }
        return false;
    }

    private boolean overdue(File file, long intervalMillis) {
        if (!file.exists() || file.length() <= 0) {
            return true;
        }
        return System.currentTimeMillis() - file.lastModified() > intervalMillis;
    }

    /**
     * 数据库状态
     */
    public JSONObject status() {
        IpRegionConfig config = this.config();
        JSONObject json = new JSONObject();
        json.put("autoUpdate", config.getAutoUpdate());
        json.put("updateIntervalDays", config.getUpdateIntervalDays());
        json.put("v4Url", config.getV4Url());
        json.put("v6Url", config.getV6Url());
        json.put("updating", this.updating.get());
        json.put("loaded", this.ip2Region != null);
        json.put("v4", this.fileInfo(this.v4File(), true));
        json.put("v6", this.fileInfo(this.v6File(), false));
        json.put("lastUpdateTime", config.getLastUpdateTime());
        json.put("lastUpdateSuccess", config.getLastUpdateSuccess());
        json.put("lastUpdateMessage", config.getLastUpdateMessage());
        return json;
    }

    private JSONObject fileInfo(File file, boolean v4) {
        JSONObject info = new JSONObject();
        boolean exists = file.exists() && file.length() > 0;
        info.put("exists", exists);
        if (!exists) {
            return info;
        }
        info.put("size", file.length());
        info.put("lastModified", file.lastModified());
        try {
            Header header = Searcher.loadHeaderFromFile(file.getAbsolutePath());
            int expected = v4 ? Version.IPv4VersionNo : Version.IPv6VersionNo;
            info.put("valid", header.ipVersion == expected);
        } catch (Exception e) {
            info.put("valid", false);
        }
        return info;
    }
}