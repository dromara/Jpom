/*
 * Copyright (c) 2019 Of Him Code Technology Studio
 * Jpom is licensed under Mulan PSL v2.
 * You can use this software according to the terms and conditions of the Mulan PSL v2.
 * You may obtain a copy of Mulan PSL v2 at:
 * 			http://license.coscl.org.cn/MulanPSL2
 * THIS SOFTWARE IS PROVIDED ON AN "AS IS" BASIS, WITHOUT WARRANTIES OF ANY KIND, EITHER EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO NON-INFRINGEMENT, MERCHANTABILITY OR FIT FOR A PARTICULAR PURPOSE.
 * See the Mulan PSL v2 for more details.
 */
package org.dromara.jpom.util;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.exceptions.ExceptionUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.io.IoUtil;
import cn.hutool.core.io.LineHandler;
import cn.hutool.core.util.*;
import cn.hutool.system.OsInfo;
import cn.hutool.system.SystemUtil;
import lombok.Lombok;
import lombok.extern.slf4j.Slf4j;
import org.dromara.jpom.common.i18n.I18nMessageUtil;
import org.dromara.jpom.core.exec.ProcessKillResult;
import org.dromara.jpom.core.exec.ProcessTree;
import org.dromara.jpom.system.ExtConfigBean;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * 命令行工具
 *
 * @author bwcx_jzy
 * @since 2019/4/15
 */
@Slf4j
public class CommandUtil {
    /**
     * 系统命令
     */
    private static final List<String> COMMAND = new ArrayList<>();
    /**
     * 文件后缀
     */
    public static final String SUFFIX;

    public static final String SUFFIX_UNIX = "sh";
    public static final String SUFFIX_WINDOWS = "bat";
    /**
     * 执行前缀
     */
    private static final String EXECUTE_PREFIX;
    /**
     * 是否缓存执行结果
     */
    private static final ThreadLocal<Boolean> CACHE_COMMAND_RESULT_TAG = new ThreadLocal<>();
    /**
     * 缓存执行结果
     */
    private static final ThreadLocal<Map<String, String>> CACHE_COMMAND_RESULT = new ThreadLocal<>();

    static {
        OsInfo osInfo = SystemUtil.getOsInfo();
        if (osInfo.isLinux() || osInfo.isMac() || osInfo.isMacOsX() || osInfo.isIrix() || osInfo.isHpUx()) {
            //执行linux系统命令
            COMMAND.add("/bin/bash");
            COMMAND.add("-c");
        } else if (osInfo.isWindows()) {
            COMMAND.add("cmd");
            COMMAND.add("/c");
        } else {
            log.error(I18nMessageUtil.get("i18n.unsupported_system_type_with_placeholder.d5cc"), osInfo.getName());
        }
        //
        if (osInfo.isWindows()) {
            SUFFIX = SUFFIX_WINDOWS;
            EXECUTE_PREFIX = StrUtil.EMPTY;
        } else {
            SUFFIX = SUFFIX_UNIX;
            EXECUTE_PREFIX = "bash";
        }
    }

    /**
     * 填充执行命令的前缀
     *
     * @param command 命令
     */
    public static void paddingPrefix(List<String> command) {
        if (EXECUTE_PREFIX.isEmpty()) {
            return;
        }
        command.add(0, CommandUtil.EXECUTE_PREFIX);
    }

    public static String generateCommand(File file, String args) {
        String path = FileUtil.getAbsolutePath(file);
        return generateCommand(path, args);
    }

    public static String generateCommand(String file, String args) {
        return StrUtil.format("{} {} {}", CommandUtil.EXECUTE_PREFIX, file, args);
        //String command = CommandUtil.EXECUTE_PREFIX + StrUtil.SPACE + FileUtil.getAbsolutePath(scriptFile) + " restart upgrade";
    }

    /**
     * 开启缓存执行结果
     */
    public static void openCache() {
        CACHE_COMMAND_RESULT_TAG.set(true);
        CACHE_COMMAND_RESULT.set(new ConcurrentHashMap<>(16));
    }

    /**
     * 关闭缓存执行结果
     */
    public static void closeCache() {
        CACHE_COMMAND_RESULT_TAG.remove();
        CACHE_COMMAND_RESULT.remove();
    }

    /**
     * 获取执行命令的 前缀
     *
     * @return list
     */
    public static List<String> getCommand() {
        return ObjectUtil.clone(COMMAND);
    }

    /**
     * 执行命令
     *
     * @param command 命令
     * @return 结果
     */
    public static String execSystemCommand(String command) {
        Boolean cache = CACHE_COMMAND_RESULT_TAG.get();
        if (cache != null && cache) {
            // 开启缓存
            Map<String, String> cacheMap = CACHE_COMMAND_RESULT.get();
            return cacheMap.computeIfAbsent(command, key -> execSystemCommand(key, null));
        }
        // 直接执行
        return execSystemCommand(command, null);
    }

    /**
     * 在指定文件夹下执行命令
     *
     * @param command 命令
     * @param file    文件夹
     * @return msg
     */
    public static String execSystemCommand(String command, File file) {
        return execSystemCommand(command, file, null);
    }

    /**
     * 在指定文件夹下执行命令
     *
     * @param command 命令
     * @param file    文件夹
     * @return msg
     */
    public static String execSystemCommand(String command, File file, Map<String, String> map) {
        String newCommand = StrUtil.replace(command, StrUtil.CRLF, StrUtil.SPACE);
        newCommand = StrUtil.replace(newCommand, StrUtil.LF, StrUtil.SPACE);
        String result = "error";
        try {
            List<String> commands = getCommand();
            commands.add(newCommand);
            String[] cmd = commands.toArray(new String[]{});
            result = exec(cmd, file, map);
        } catch (Exception e) {
            if (ExceptionUtil.isCausedBy(e, InterruptedException.class)) {
                log.warn(I18nMessageUtil.get("i18n.execution_interrupted_message.2597"), command);
                result += I18nMessageUtil.get("i18n.execution_interrupted.1bb6");
            } else {
                log.error(I18nMessageUtil.get("i18n.command_execution_exception.4ccd"), e);
                result += e.getMessage();
            }
        }
        return result;
    }

    /**
     * 执行命令
     *
     * @param cmd 命令行
     * @return 结果
     * @throws IOException IO
     */
    private static String exec(String[] cmd, File file) throws IOException {
        return exec(cmd, file, null);
    }

    /**
     * 执行命令
     *
     * @param cmd 命令行
     * @return 结果
     * @throws IOException IO
     */
    private static String exec(String[] cmd, File file, Map<String, String> env) throws IOException {
        List<String> resultList = new ArrayList<>();
        boolean isLog;
        Charset charset;
        try {
            charset = ExtConfigBean.getConsoleLogCharset();
            isLog = true;
        } catch (Exception e) {
            // 不记录日志
            isLog = false;
            // 直接执行，使用默认编码格式
            charset = CharsetUtil.systemCharset();
        }
        int code = exec(file, env, charset, resultList::add, cmd);
        String result = String.join(StrUtil.LF, resultList);
        if (isLog) {
            log.debug("exec[{}] {} {} {}", code, charset.name(), Arrays.toString(cmd), result);
        }
        return result;
    }

    /**
     * 执行命令
     *
     * @param cmd         命令行
     * @param file        执行的目录
     * @param lineHandler 命令回调
     * @param env         环境变量
     * @throws IOException IO
     */
    public static int exec(File file, Map<String, String> env, LineHandler lineHandler, String... cmd) throws IOException {
        Charset charset;
        try {
            charset = ExtConfigBean.getConsoleLogCharset();
        } catch (Exception e) {
            // 直接执行，使用默认编码格式
            charset = CharsetUtil.systemCharset();
        }
        return exec(file, env, charset, lineHandler, cmd);
    }


    /**
     * 执行命令
     *
     * @param cmd         命令行
     * @param charset     编码格式
     * @param file        执行的目录
     * @param lineHandler 命令回调
     * @param env         环境变量
     * @throws IOException IO
     */
    public static int exec(File file, Map<String, String> env, Charset charset, LineHandler lineHandler, String... cmd) throws IOException {
        log.debug("exec file {} {}", ArrayUtil.join(cmd, StrUtil.SPACE), file == null ? StrUtil.EMPTY : file);
        ProcessBuilder processBuilder = new ProcessBuilder(cmd);
        Map<String, String> environment = processBuilder.directory(file).environment();
        // 环境变量
        Optional.ofNullable(env).ifPresent(environment::putAll);
        Process process = processBuilder.redirectErrorStream(true).start();
        Charset charset2 = ObjectUtil.defaultIfNull(charset, CharsetUtil.defaultCharset());
        InputStream in = null;
        try {
            in = process.getInputStream();
            IoUtil.readLines(in, charset2, lineHandler);
            // 等待结束
            return process.waitFor();
        } catch (InterruptedException e) {
            throw Lombok.sneakyThrow(e);
        } finally {
            IoUtil.close(in);
            RuntimeUtil.destroy(process);
        }
    }

    /**
     * 异步执行命令
     *
     * @param file    文件夹
     * @param command 命令
     * @throws IOException 异常
     */
    public static void asyncExeLocalCommand(String command, File file) throws Exception {
        asyncExeLocalCommand(command, file, null);
    }

    /**
     * 异步执行命令
     *
     * @param file    文件夹
     * @param env     环境变量
     * @param command 命令
     * @throws IOException 异常
     */
    public static void asyncExeLocalCommand(String command, File file, Map<String, String> env) throws Exception {
        asyncExeLocalCommand(command, file, env, false);
    }

    /**
     * 异步执行命令
     *
     * @param file        文件夹
     * @param env         环境变量
     * @param hopeUseSudo 是否期望填充 sudo
     * @param command     命令
     * @throws IOException 异常
     */
    public static void asyncExeLocalCommand(String command, File file, Map<String, String> env, boolean hopeUseSudo) throws Exception {
        String newCommand = StrUtil.replace(command, StrUtil.CRLF, StrUtil.SPACE);
        newCommand = StrUtil.replace(newCommand, StrUtil.LF, StrUtil.SPACE);
        boolean jpomCommandUseSudo = SystemUtil.getBoolean("JPOM_COMMAND_USE_SUDO", false);
        if (hopeUseSudo && jpomCommandUseSudo) {
            // 期望使用 sudo 并且配置了开启 sudo
            newCommand = StrUtil.addPrefixIfNot(newCommand, "sudo ");
        }
        //
        log.debug(newCommand);
        List<String> commands = getCommand();
        commands.add(newCommand);
        ProcessBuilder pb = new ProcessBuilder(commands);
        if (file != null) {
            pb.directory(file);
        }
        Map<String, String> environment = pb.environment();
        if (env != null) {
            environment.putAll(env);
        }
        pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
        pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
        pb.start();
    }


    /**
     * 判断是否包含删除命令
     *
     * @param script 命令行
     * @return true 包含
     */
    public static boolean checkContainsDel(String script) {
        // 判断删除
        String[] commands = StrUtil.splitToArray(script, StrUtil.LF);
        for (String commandItem : commands) {
            if (checkContainsDelItem(commandItem)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 递归删除文件或文件夹.
     * <p>
     * 使用 Java NIO 直接删除，不经过 Shell 拼接命令，避免路径中的引号/元字符被 Shell 解释；
     * 不跟随符号链接（删除链接本身）。只读或占用导致的删除失败会沿用原逻辑用 {@link FileUtil#del} 再尝试一次。
     *
     * @param file 文件或者文件夹
     * @return true 文件还存在
     */
    public static boolean systemFastDel(File file) {
        if (file == null) {
            return false;
        }
        Path path = file.toPath();
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        try {
            Files.walkFileTree(path, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path visitFile, BasicFileAttributes attrs) throws IOException {
                    deletePath(visitFile);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path visitFile, IOException exc) throws IOException {
                    // 读取属性失败（如无权限）时仍尝试直接删除
                    deletePath(visitFile);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                    if (exc != null) {
                        throw exc;
                    }
                    deletePath(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            log.warn("递归删除失败，尝试兜底删除：{}", path, e);
        }
        // 兜底：只读、被占用等场景再尝试一次
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            boolean del = FileUtil.del(file);
            if (!del) {
                FileUtil.del(file.toPath());
            }
        }
        return FileUtil.exist(file);
    }

    private static void deletePath(Path path) throws IOException {
        try {
            Files.deleteIfExists(path);
        } catch (AccessDeniedException e) {
            // Windows 只读文件：去掉只读属性后再删
            if (!path.toFile().setWritable(true)) {
                throw e;
            }
            Files.deleteIfExists(path);
        }
    }

    private static boolean checkContainsDelItem(String script) {
        String[] split = StrUtil.splitToArray(script, StrUtil.SPACE);
        if (SystemUtil.getOsInfo().isWindows()) {
            for (String s : split) {
                if (StrUtil.startWithAny(s, "rd", "del")) {
                    return true;
                }
                if (StrUtil.containsAnyIgnoreCase(s, " rd", " del")) {
                    return true;
                }
            }
        } else {
            for (String s : split) {
                if (StrUtil.startWithAny(s, "rm", "\\rm")) {
                    return true;
                }
                if (StrUtil.containsAnyIgnoreCase(s, " rm", " \\rm", "&rm", "&\\rm")) {
                    return true;
                }
            }
        }
        return false;
    }

    public static List<String> build(File scriptFile, String args) {
        List<String> command = StrUtil.splitTrim(args, StrUtil.SPACE);
        String script = FileUtil.getAbsolutePath(scriptFile);
        command.add(0, script);
        CommandUtil.paddingPrefix(command);
        return command;
    }

    /**
     * 执行脚本
     *
     * @param scriptFile 脚本文件
     * @param baseDir    基础路径
     * @param env        环境变量
     * @param args       参数
     * @param consumer   回调
     * @return 退出码
     * @throws IOException          io
     * @throws InterruptedException 异常
     */
    public static int execWaitFor(File scriptFile, File baseDir, Map<String, String> env, String args, BiConsumer<String, Process> consumer) throws IOException, InterruptedException {
        return execWaitFor(scriptFile, baseDir, env, args, consumer, null);
    }

    /**
     * 执行脚本（进程启动即回调，便于调用方立刻登记进程用于取消）
     * <p>
     * 直接依赖 {@code consumer} 拿进程有个坑：它只在有输出时触发，
     * {@code sleep 600} 这类无输出命令会永远拿不到进程句柄 → 取消时杀不掉。
     * </p>
     *
     * @param scriptFile 脚本文件
     * @param baseDir    基础路径
     * @param env        环境变量
     * @param args       参数
     * @param consumer   行回调
     * @param onStart    进程启动回调（可为 null）
     * @return 退出码
     * @throws IOException          io
     * @throws InterruptedException 异常
     */
    public static int execWaitFor(File scriptFile, File baseDir, Map<String, String> env, String args,
                                  BiConsumer<String, Process> consumer, Consumer<Process> onStart) throws IOException, InterruptedException {
        ProcessBuilder processBuilder = new ProcessBuilder();
        //
        List<String> command = build(scriptFile, args);
        // 让脚本单独成一个进程组：取消时才能把脚本下的孙进程（mvn/java/...）一起收掉，
        // 否则只 kill 直接子进程 shell，孙进程会被 init 收养继续运行（界面已取消、进程还在跑）。
        command = ProcessTree.wrapNewProcessGroup(command);
        log.debug(CollUtil.join(command, StrUtil.SPACE));
        processBuilder.redirectErrorStream(true);
        processBuilder.command(command);
        Optional.ofNullable(baseDir).ifPresent(processBuilder::directory);
        Map<String, String> environment = processBuilder.environment();
        environment.replaceAll((k, v) -> Optional.ofNullable(v).orElse(StrUtil.EMPTY));
        // 新增逻辑,将env和environment里value==null替换成空字符,防止putAll出现空指针报错
        if (env != null) {
            // 环境变量
            env.replaceAll((k, v) -> Optional.ofNullable(v).orElse(StrUtil.EMPTY));
            environment.putAll(env);
        }
        //
        Process process = processBuilder.start();
        if (onStart != null) {
            onStart.accept(process);
        }
        try (InputStream inputStream = process.getInputStream()) {
            IoUtil.readLines(inputStream, ExtConfigBean.getConsoleLogCharset(), (LineHandler) line -> consumer.accept(line, process));
        }
        return process.waitFor();
    }

    /**
     * 关闭 Process 实例及其全部子孙进程
     * <p>
     * 行为变化（2.11.16）：由「只 kill 直接子进程 + {@code while(true)} 自旋」改为委托
     * {@link ProcessTree} 按进程组/进程树终止，并且全程有界。原因：构建脚本
     * {@code sh build.sh} 下的 {@code mvn}/{@code java} 属于孙进程，只 destroy 父 shell 会让它们
     * 被 init 收养继续运行，界面却显示「已取消」；自旋在进程不可中断时还会卡住调用线程，
     * 导致其后的收尾代码（移除运行登记、关闭日志）永不执行。
     * </p>
     *
     * @param process Process
     */
    public static void kill(Process process) {
        if (process == null) {
            return;
        }
        ProcessKillResult result = ProcessTree.kill(process);
        if (result.isSuccess()) {
            log.debug(I18nMessageUtil.get("i18n.waiting_to_close_process.3634"), tryGetProcessId(process));
            return;
        }
        log.warn(I18nMessageUtil.get("i18n.process_tree_residual.d0c1"), result.getRemainingPids());
    }

    public static Object tryGetProcessId(Process process) {
        Object handle = ReflectUtil.getFieldValue(process, "handle");
        Object pid = ReflectUtil.getFieldValue(process, "pid");
        return Optional.ofNullable(handle).orElse(pid);
    }
}
