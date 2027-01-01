/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.common;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.web.filter.CharacterEncodingFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

/**
 * 响应编码兜底配置（服务端与插件端共用，组件扫描自动生效）。
 * <p>
 * 背景：拦截器与部分控制器直接手写 JSON 提示（登录失效、权限拦截、构建记录不存在等），
 * contentType 未带 charset 时容器默认按 ISO-8859-1 输出，中文会变成问号。
 * 安装包的启动脚本使用 {@code -Dspring.config.location} 指定安装目录配置文件，
 * classpath 里的 application.yml 不参与加载；老安装实例的 conf/application.yml 没有
 * {@code server.servlet.encoding} 配置块，因此需要在代码里兜底。
 * <p>
 * 兜底规则（用户显式配置优先，保持既有行为不变）：
 * <ul>
 *     <li>未显式配置 {@code server.servlet.encoding.force} 时，默认开启响应 UTF-8；</li>
 *     <li>请求编码默认不强制覆盖：与自动配置一致，只在请求未声明编码时补齐，
 *     客户端显式声明了 charset 的请求保持原样；</li>
 *     <li>显式配置了 charset/force/force-request/force-response 时按配置执行；</li>
 *     <li>该 bean 会让 Spring Boot 的 HttpEncodingAutoConfiguration 自动退让，
 *     全局只注册一个编码过滤器，并使用最高优先级（与自动配置的顺序一致）。</li>
 * </ul>
 *
 * @author jpom
 * @since 2026/11/18
 */
@Configuration
public class EncodingConfiguration {

    /** Spring Boot 4 起编码配置前缀由 server.servlet.encoding 迁到 spring.servlet.encoding（旧键 level=error，写在配置里会启动报错）。 */
    static final String CHARSET_KEY = "spring.servlet.encoding.charset";
    static final String FORCE_KEY = "spring.servlet.encoding.force";
    static final String FORCE_REQUEST_KEY = "spring.servlet.encoding.force-request";
    static final String FORCE_RESPONSE_KEY = "spring.servlet.encoding.force-response";
    static final String ENABLED_KEY = "spring.servlet.encoding.enabled";
    /** 旧配置键（Boot 2.7 时代安装实例的 conf/application.yml 仍可能带它） */
    static final String LEGACY_PREFIX = "server.servlet.encoding.";

    @Bean
    public CharacterEncodingFilter characterEncodingFilter(Environment environment) {
        if (!isEnabled(environment)) {
            // 显式关闭编码过滤器：返回空实现，同时让 Spring Boot 的编码自动配置退让
            return new DisabledCharacterEncodingFilter();
        }
        return createFilter(environment);
    }

    /** 新键优先，其次兼容旧键，缺省开启。 */
    static boolean isEnabled(Environment environment) {
        String enabled = resolve(environment, ENABLED_KEY, LEGACY_PREFIX + "enabled");
        return enabled == null || Boolean.parseBoolean(enabled);
    }

    /** 读取属性：新键优先，缺失时回退旧键。 */
    private static String resolve(Environment environment, String key, String legacyKey) {
        String value = environment.getProperty(key);
        if (value != null) {
            return value;
        }
        return environment.getProperty(legacyKey);
    }

    /** 显式关闭（enabled=false）时使用的空过滤器：不改变请求/响应编码，也不注册为编码过滤器行为。 */
    static class DisabledCharacterEncodingFilter extends CharacterEncodingFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
            filterChain.doFilter(request, response);
        }
    }

    /**
     * 按环境配置创建编码过滤器（包级可见，便于单测直接覆盖行为）。
     *
     * @param environment 环境配置
     * @return 编码过滤器
     */
    static CharacterEncodingFilter createFilter(Environment environment) {
        String charset = resolveOrDefault(environment, CHARSET_KEY, "UTF-8");
        String forceValue = resolve(environment, FORCE_KEY, LEGACY_PREFIX + "force");
        boolean forceSpecified = forceValue != null;
        boolean force = Boolean.parseBoolean(forceValue);
        String forceRequestValue = resolve(environment, FORCE_REQUEST_KEY, LEGACY_PREFIX + "force-request");
        boolean forceRequest = forceRequestValue == null ? force : Boolean.parseBoolean(forceRequestValue);
        String forceResponseValue = resolve(environment, FORCE_RESPONSE_KEY, LEGACY_PREFIX + "force-response");
        boolean forceResponse = forceResponseValue == null ? (forceSpecified ? force : true) : Boolean.parseBoolean(forceResponseValue);
        return new OrderedCharacterEncodingFilter(charset, forceRequest, forceResponse);
    }

    private static String resolveOrDefault(Environment environment, String key, String defaultValue) {
        String value = resolve(environment, key, LEGACY_PREFIX + key.substring(key.lastIndexOf('.') + 1));
        return value == null ? defaultValue : value;
    }

    /**
     * 与 Spring Boot 自动配置一致的顺序（最高优先级），避免被其它过滤器提前写出响应。
     */
    static class OrderedCharacterEncodingFilter extends CharacterEncodingFilter implements Ordered {

        OrderedCharacterEncodingFilter(String charset, boolean forceRequest, boolean forceResponse) {
            super(charset);
            this.setForceRequestEncoding(forceRequest);
            this.setForceResponseEncoding(forceResponse);
        }

        @Override
        public int getOrder() {
            return Ordered.HIGHEST_PRECEDENCE;
        }
    }
}
