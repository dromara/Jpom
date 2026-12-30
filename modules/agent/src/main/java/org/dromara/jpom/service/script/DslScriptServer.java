/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.service.script;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Opt;
import cn.hutool.core.lang.Tuple;
import cn.hutool.core.map.MapUtil;
import cn.hutool.core.net.url.UrlQuery;
import cn.hutool.core.util.CharsetUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson2.JSONObject;
import org.dromara.jpom.JpomApplication;
import org.dromara.jpom.common.Const;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.common.i18n.I18nThreadUtil;
import org.dromara.jpom.exception.IllegalArgument2Exception;
import org.dromara.jpom.model.EnvironmentMapBuilder;
import org.dromara.jpom.model.data.DslYmlDto;
import org.dromara.jpom.model.data.NodeProjectInfoModel;
import org.dromara.jpom.model.data.NodeScriptModel;
import org.dromara.jpom.model.data.ScriptLibraryModel;
import org.dromara.jpom.script.DslScriptBuilder;
import org.dromara.jpom.service.manage.ProjectInfoService;
import org.dromara.jpom.service.system.AgentWorkspaceEnvVarService;
import org.dromara.jpom.socket.ConsoleCommandOp;
import org.dromara.jpom.system.ExtConfigBean;
import org.dromara.jpom.util.CommandUtil;
import org.dromara.jpom.util.FileUtils;
import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.charset.Charset;
import java.util.Map;
import java.util.concurrent.Future;

/**
 * @author bwcx_jzy
 * @since 23/12/30 030
 */
@Service
public class DslScriptServer {

    private final AgentWorkspaceEnvVarService agentWorkspaceEnvVarService;
    private final NodeScriptServer nodeScriptServer;
    private final JpomApplication jpomApplication;
    private final ProjectInfoService projectInfoService;
    private final ScriptLibraryService scriptLibraryService;

    public DslScriptServer(AgentWorkspaceEnvVarService agentWorkspaceEnvVarService,
                           NodeScriptServer nodeScriptServer,
                           JpomApplication jpomApplication,
                           ProjectInfoService projectInfoService,
                           ScriptLibraryService scriptLibraryService) {
        this.agentWorkspaceEnvVarService = agentWorkspaceEnvVarService;
        this.nodeScriptServer = nodeScriptServer;
        this.jpomApplication = jpomApplication;
        this.projectInfoService = projectInfoService;
        this.scriptLibraryService = scriptLibraryService;
    }

    /**
     * 异步执行
     *
     * @param dslYmlDto        dsl 配置
     * @param consoleCommandOp 操作
     */
    public void run(DslYmlDto dslYmlDto, ConsoleCommandOp consoleCommandOp, NodeProjectInfoModel nodeProjectInfoModel, NodeProjectInfoModel originalModel, boolean sync) throws Exception {
        String log = projectInfoService.resolveAbsoluteLog(nodeProjectInfoModel, originalModel);
        DslScriptBuilder builder = this.create(dslYmlDto, consoleCommandOp, nodeProjectInfoModel, originalModel, log);
        Future<?> execute = I18nThreadUtil.execAsync(builder);
        if (sync) {
            execute.get();
        }
    }

    /**
     * 同步执行
     *
     * @param dslYmlDto        dsl 配置
     * @param consoleCommandOp 操作
     */
    public Tuple syncRun(DslYmlDto dslYmlDto, ConsoleCommandOp consoleCommandOp, NodeProjectInfoModel nodeProjectInfoModel, NodeProjectInfoModel originalModel) {
        try (DslScriptBuilder builder = this.create(dslYmlDto, consoleCommandOp, nodeProjectInfoModel, originalModel, null)) {
            return builder.syncExecute();
        }
    }

    /**
     * 解析流程脚本信息
     *
     * @param nodeProjectInfoModel 项目信息
     * @param dslYml               dsl 配置信息
     * @param op                   流程
     * @return data
     */
    public Tuple resolveProcessScript(NodeProjectInfoModel nodeProjectInfoModel, DslYmlDto dslYml, ConsoleCommandOp op) {
        DslYmlDto.BaseProcess baseProcess = dslYml.tryDslProcess(op.name());
        return this.resolveProcessScript(nodeProjectInfoModel, baseProcess, op.name());
    }

    /**
     * 解析流程脚本信息
     *
     * @param nodeProjectInfoModel 项目信息
     * @param scriptProcess        流程
     * @return data
     */
    private Tuple resolveProcessScript(NodeProjectInfoModel nodeProjectInfoModel, DslYmlDto.BaseProcess scriptProcess, String op) {
        JSONObject jsonObject = new JSONObject();
        jsonObject.put("status", false);
        if (scriptProcess == null) {
            String value = I18nMessageUtil.get("i18n.process_does_not_exist.4e39");
            jsonObject.put("msg", value);
            return new Tuple(jsonObject, null);
        }
        // 内联脚本：非空即用，优先于 scriptId（Go 插件端保持同一顺序，两端结果必须一致）
        String inlineScript = scriptProcess.getScript();
        if (StrUtil.isNotBlank(inlineScript)) {
            jsonObject.put("status", true);
            jsonObject.put("type", "inline");
            return new Tuple(jsonObject, inlineScript);
        }
        // 与 Go 插件端一致：先去掉两侧空白，再判断前缀与标记
        String scriptId = StrUtil.trim(scriptProcess.getScriptId());
        if (StrUtil.isEmpty(scriptId)) {
            // 点名是哪个流程没填，用户才知道该改 start/status/stop/restart 里的哪一个
            String value = StrUtil.format(I18nMessageUtil.get("i18n.dsl_process_script_id_required.a71c"), op);
            jsonObject.put("msg", value);
            return new Tuple(jsonObject, null);
        }
        if (StrUtil.startWithIgnoreCase(scriptId, "G@")) {
            // 判断是否引用脚本库：标记两侧的括号/引号来自「插入引用标记」或手写习惯，统一剥离
            String tag = normalizeScriptTag(scriptId);
            ScriptLibraryModel libraryModel = StrUtil.isEmpty(tag) ? null : scriptLibraryService.get(tag);
            if (libraryModel != null) {
                jsonObject.put("status", true);
                jsonObject.put("type", "library");
                jsonObject.put("scriptId", tag);
                return new Tuple(jsonObject, libraryModel);
            } else {
                String string = StrUtil.format(I18nMessageUtil.get("i18n.missing_script_library_message.be9a"), tag);
                jsonObject.put("msg", string);
                return new Tuple(jsonObject, null);
            }
        }
        //
        NodeScriptModel item = nodeScriptServer.getItem(scriptId);
        if (item != null) {
            // 脚本存在
            jsonObject.put("status", true);
            jsonObject.put("type", "script");
            jsonObject.put("scriptId", scriptId);
            return new Tuple(jsonObject, item);
        }
        File lib = projectInfoService.resolveLibFile(nodeProjectInfoModel);
        File scriptFile = FileUtil.file(lib, scriptId);
        if (FileUtil.isFile(scriptFile)) {
            // 文件存在
            jsonObject.put("status", true);
            jsonObject.put("type", "file");
            jsonObject.put("scriptId", scriptId);
            return new Tuple(jsonObject, scriptFile);
        }
        String value = I18nMessageUtil.get("i18n.script_template_not_exist.e05f") + scriptId;
        jsonObject.put("msg", value);
        return new Tuple(jsonObject, null);
    }

    /**
     * 归一化脚本库标记：去掉 G@ 前缀与两侧的括号/引号
     * <p>
     * 脚本库页面的「插入引用标记」给的是 {@code G@("tag")}，手写时也常带全角括号；
     * DSL 的 scriptId 只认标记本身，这里统一剥离。Java 与 Go 插件端必须使用同一组字符。
     *
     * @param scriptId 原始 scriptId
     * @return 标记；空表示没有有效标记
     */
    public static String normalizeScriptTag(String scriptId) {
        if (StrUtil.isEmpty(scriptId)) {
            return StrUtil.EMPTY;
        }
        // 先去掉两侧空白再判断前缀：Go 插件端同样先 TrimSpace，两端结果必须一致
        String value = StrUtil.trim(scriptId);
        String tag = StrUtil.startWithIgnoreCase(value, "G@") ? value.substring(2) : value;
        tag = StrUtil.trim(tag);
        String delimiters = "()[]{}<>\"'‘’“”（）［］【】";
        while (true) {
            String before = tag;
            if (StrUtil.isNotEmpty(tag) && delimiters.indexOf(tag.charAt(0)) >= 0) {
                tag = tag.substring(1);
            }
            if (StrUtil.isNotEmpty(tag) && delimiters.indexOf(tag.charAt(tag.length() - 1)) >= 0) {
                tag = tag.substring(0, tag.length() - 1);
            }
            tag = StrUtil.trim(tag);
            if (StrUtil.equals(tag, before)) {
                break;
            }
        }
        return tag;
    }
    /**
     * 构建 DSL 执行器
     *
     * @param dslYmlDto            脚本流程
     * @param nodeProjectInfoModel 项目
     * @param log                  日志路径
     * @param consoleCommandOp     具体操作
     */
    private DslScriptBuilder create(DslYmlDto dslYmlDto, ConsoleCommandOp consoleCommandOp, NodeProjectInfoModel nodeProjectInfoModel, NodeProjectInfoModel originalModel, String log) {
        DslYmlDto.BaseProcess scriptProcess = dslYmlDto.getDslProcess(consoleCommandOp.name());
        Tuple tuple = this.resolveProcessScript(originalModel, scriptProcess, consoleCommandOp.name());
        JSONObject jsonObject = tuple.get(0);
        // 判断状态
        boolean status = jsonObject.getBooleanValue("status");
        cn.hutool.core.lang.Assert.isTrue(status, () -> {
            String msg = jsonObject.getString("msg");
            return new IllegalArgument2Exception(msg);
        });
        String type = jsonObject.getString("type");
        EnvironmentMapBuilder environment = this.environment(nodeProjectInfoModel, scriptProcess);
        environment.put("PROJECT_LOG_FILE", log);
        DslYmlDto.Run run = dslYmlDto.getRun();
        String execPath = run.getExecPath();
        environment.put("JPOM_EXEC_PATH", execPath);
        File scriptFile;
        boolean autoDelete = false;
        if (StrUtil.equals(type, "file")) {
            // 项目文件
            scriptFile = tuple.get(1);
        } else if ("inline".equals(type)) {
            // 内联脚本：写临时脚本文件，沿用「bash <file>」执行通道
            scriptFile = this.initScriptFile((String) tuple.get(1));
            // 系统生成的脚本需要自动删除
            autoDelete = true;
        } else if ("library".equals(type)) {
            // 脚本库
            ScriptLibraryModel libraryModel = tuple.get(1);
            scriptFile = this.initScriptFile(libraryModel);
            // 系统生成的脚本需要自动删除
            autoDelete = true;
        } else {
            // 节点脚本
            NodeScriptModel item = tuple.get(1);
            scriptFile = this.initScriptFile(item);
            // 系统生成的脚本需要自动删除
            autoDelete = true;
        }
        Charset charset = projectInfoService.resolveLogCharset(nodeProjectInfoModel, originalModel);
        DslScriptBuilder builder = new DslScriptBuilder(consoleCommandOp.name(), environment, scriptProcess.getScriptArgs(), log, charset);
        builder.setScriptFile(scriptFile);
        builder.setAutoDelete(autoDelete);
        return builder;
    }

    /**
     * 创建脚本文件
     *
     * @param scriptModel 脚本对象
     * @return file
     */
    private File initScriptFile(NodeScriptModel scriptModel) {
        return nodeScriptServer.toExecuteFile(scriptModel);
    }

    /**
     * 创建脚本文件
     *
     * @param scriptModel 脚本对象
     * @return file
     */
    private File initScriptFile(ScriptLibraryModel scriptModel) {
        return this.initScriptFile(scriptModel.getScript());
    }

    /**
     * 把脚本正文写入运行缓存目录（脚本库/内联脚本共用同一写入点）
     *
     * @param context 脚本正文
     * @return 临时脚本文件（执行方负责删除）
     */
    private File initScriptFile(String context) {
        String dataPath = jpomApplication.getDataPath();
        File scriptFile = FileUtil.file(dataPath, Const.SCRIPT_RUN_CACHE_DIRECTORY, StrUtil.format("{}.{}", IdUtil.fastSimpleUUID(), CommandUtil.SUFFIX));
        // 替换内容
        FileUtils.writeScript(context, scriptFile, ExtConfigBean.getConsoleLogCharset());
        return scriptFile;
    }

    private EnvironmentMapBuilder environment(NodeProjectInfoModel nodeProjectInfoModel, DslYmlDto.BaseProcess scriptProcess) {
        //
        EnvironmentMapBuilder environmentMapBuilder = agentWorkspaceEnvVarService.getEnv(nodeProjectInfoModel.getWorkspaceId());
        // 项目配置的环境变量
        String dslEnv = nodeProjectInfoModel.getDslEnv();
        Opt.ofBlankAble(dslEnv)
            .map(s -> UrlQuery.of(s, CharsetUtil.CHARSET_UTF_8))
            .map(UrlQuery::getQueryMap)
            .map(map -> {
                Map<String, String> map1 = MapUtil.newHashMap();
                for (Map.Entry<CharSequence, CharSequence> entry : map.entrySet()) {
                    map1.put(StrUtil.toString(entry.getKey()), StrUtil.toString(entry.getValue()));
                }
                return map1;
            })
            .ifPresent(environmentMapBuilder::putStr);
        String lib = projectInfoService.resolveLibPath(nodeProjectInfoModel);
        //
        environmentMapBuilder
            .putStr(scriptProcess.getScriptEnv())
            .put("PROJECT_ID", nodeProjectInfoModel.getId())
            .put("PROJECT_NAME", nodeProjectInfoModel.getName())
            .put("PROJECT_PATH", lib);
        return environmentMapBuilder;
    }
}
