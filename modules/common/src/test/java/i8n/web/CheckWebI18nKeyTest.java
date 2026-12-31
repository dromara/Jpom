/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package i8n.web;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.CharsetUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSONObject;
import lombok.Lombok;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @author bwcx_jzy
 * @since 2024/6/18
 */
@Deprecated
@Disabled("i18n 工具链已弃用（2026-11-18）：前端 i18n key 校验脚本，随工具链一并停用")
public class CheckWebI18nKeyTest {

    private File rootFile;

    @BeforeEach
    public void beforeTest() {
        File file = new File("");
        String rootPath = file.getAbsolutePath();
        rootFile = new File(rootPath).getParentFile().getParentFile();
        rootFile = FileUtil.file(rootFile, "web-vue");
    }

    @Test
    public void test() {
        JSONObject zhCn = DiffWebI18nTest.loadJson(rootFile, "zh_cn");
        for (Map.Entry<String, Object> entry : zhCn.entrySet()) {
            Object value = entry.getValue();
            if (value.toString().length() == 1) {
                System.out.println(StrUtil.format("错误的值：{}={}", entry.getKey(), value));
            }
        }
    }

    @Test
    public void test2() {
        Set<String> keys = new HashSet<>();
        DiffWebI18nTest.walkFile(rootFile, file1 -> {
            try {
                keys.addAll(matchFile(file1, DiffWebI18nTest.pattern));
            } catch (Exception e) {
                throw Lombok.sneakyThrow(e);
            }
        });
        JSONObject zhCn = DiffWebI18nTest.loadJson(rootFile, "zh_cn");
        JSONObject zhCn2 = DiffWebI18nTest.loadJson(rootFile, "zh_cn2");
        for (String key : keys) {
            if (zhCn.containsKey(key)) {
                continue;
            }
            if (zhCn2.containsKey(key)) {
                zhCn.put(key, zhCn2.get(key));
                continue;
            }
            System.err.println(StrUtil.format("缺少：{}", key));
        }
        //File file1 = FileUtil.file(rootFile, "/src/i18n/locales/zh_cn.json");
        //FileUtil.writeString(JSONArray.toJSONString(zhCn, JSONWriter.Feature.PrettyFormat), file1, CharsetUtil.UTF_8);
    }

    private Set<String> matchFile(File file, Pattern pattern) throws Exception {
        Charset charset = CharsetUtil.CHARSET_UTF_8;
        Set<String> keys = new HashSet<>();
        try (BufferedReader reader = Files.newBufferedReader(file.toPath(), charset)) {
            String line;
            while ((line = reader.readLine()) != null) {
                Matcher matcher = pattern.matcher(line);
                while (matcher.find()) {
                    String key = matcher.group(1);
                    int start = matcher.start(1);
                    String subPre = StrUtil.subPre(line, start);
                    if (StrUtil.endWithAny(subPre, "split('", "import('", "emit('", "onSubmit('", "mount('", "reject('", "component('", "recoverNet('", "executionRequest('", "commit('")) {
                        // 特殊方法
                        continue;
                    }
                    keys.add(key);
                }
            }
        }
        return keys;
    }

}
