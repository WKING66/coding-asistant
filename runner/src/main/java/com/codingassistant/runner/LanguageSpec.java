package com.codingassistant.runner;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 一种可运行语言的配置：镜像、源码文件名、命令模板和别名。
 *
 * 源码由运行器放进容器的 RUNNER_SOURCE 环境变量，模板里用 "$RUNNER_SOURCE" 取用，
 * 因此源码不经过命令行参数。需要先落盘的语言（Java 的文件名必须匹配 public 类名）
 * 在模板里把它写进可写的 tmpfs 工作目录再编译。
 *
 * 占位符：
 * <ul>
 *   <li>{@code {source}} —— 工作目录内的源码完整路径，例如 /w/Hello.java</li>
 *   <li>{@code {file}} —— 源码文件名，例如 Hello.java</li>
 *   <li>{@code {workDir}} —— 容器内工作目录</li>
 *   <li>{@code {className}} —— 从源码推导的简单类名，例如 Hello</li>
 *   <li>{@code {mainClass}} —— 从源码推导的全限定类名，例如 demo.Hello</li>
 * </ul>
 * 文件名只能用 {@code {className}}：public class Hello 必须写在 Hello.java 里，
 * 带包名的名字做文件名会直接编译失败，因此在构造时就拒绝，而不是等运行时报错。
 *
 * 推导结果被正则限制为 Java 标识符，因此拼接进 shell 命令不构成注入。
 */
public record LanguageSpec(String id, String image, String file, List<String> aliases, String command) {

    private static final String CLASS_NAME = "{className}";
    private static final String MAIN_CLASS = "{mainClass}";
    private static final String WORK_DIR = "{workDir}";
    private static final String FILE = "{file}";
    private static final String SOURCE = "{source}";

    private static final Pattern PUBLIC_CLASS =
            Pattern.compile("\\bpublic\\s+(?:final\\s+)?class\\s+([A-Za-z_$][\\w$]*)");
    private static final Pattern ANY_CLASS =
            Pattern.compile("\\bclass\\s+([A-Za-z_$][\\w$]*)");
    private static final Pattern PACKAGE =
            Pattern.compile("(?m)^\\s*package\\s+([A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)*)\\s*;");

    public LanguageSpec {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("语言 id 不能为空");
        }
        if (image == null || image.isBlank()) {
            throw new IllegalArgumentException("language." + id + ".image 不能为空");
        }
        if (command == null || command.isBlank()) {
            throw new IllegalArgumentException("language." + id + ".command 不能为空");
        }
        file = file == null ? "" : file.trim();
        if (!file.isEmpty()) {
            // 文件名会成为容器工作目录里的文件，禁止任何路径成分。
            if (file.contains("/") || file.contains("\\") || file.contains("..")) {
                throw new IllegalArgumentException("language." + id + ".file 只能是文件名：" + file);
            }
            if (file.contains(MAIN_CLASS)) {
                throw new IllegalArgumentException("language." + id + ".file 只能用 " + CLASS_NAME
                        + "（简单类名），不能用 " + MAIN_CLASS + "（全限定名）：" + file);
            }
        } else if (command.contains(SOURCE) || command.contains(FILE)) {
            throw new IllegalArgumentException("language." + id + ".command 用到 " + SOURCE + " 或 " + FILE
                    + "，必须同时配置 language." + id + ".file");
        }
        aliases = aliases == null ? List.of() : List.copyOf(aliases);
    }

    public boolean matches(String alias) {
        return id.equals(alias) || aliases.contains(alias);
    }

    /** 按源码解析出实际文件名（无文件语言为 null）与容器内命令。 */
    public Resolved resolve(String code, String workDir) {
        boolean needsClass = file.contains(CLASS_NAME)
                || command.contains(CLASS_NAME)
                || command.contains(MAIN_CLASS);
        MainClass mainClass = needsClass ? deriveMainClass(code) : null;
        String className = mainClass == null ? "" : mainClass.simpleName();
        String qualifiedName = mainClass == null ? "" : mainClass.qualifiedName();

        String fileName = file.isEmpty() ? null : render(file, className, qualifiedName, workDir, null);
        String commandLine = render(command, className, qualifiedName, workDir, fileName);
        return new Resolved(fileName, List.of("sh", "-c", commandLine));
    }

    private static String render(String template, String className, String qualifiedName,
                                 String workDir, String fileName) {
        String rendered = template
                .replace(CLASS_NAME, className)
                .replace(MAIN_CLASS, qualifiedName)
                .replace(WORK_DIR, workDir);
        if (fileName != null) {
            rendered = rendered.replace(SOURCE, workDir + "/" + fileName).replace(FILE, fileName);
        }
        return rendered;
    }

    /**
     * 从源码推导主类，只提取标识符。源码本身永远不进入命令行。
     */
    static MainClass deriveMainClass(String code) {
        String simpleName = firstGroup(PUBLIC_CLASS, code);
        if (simpleName == null) {
            simpleName = firstGroup(ANY_CLASS, code);
        }
        if (simpleName == null) {
            throw new IllegalArgumentException("Java 代码未找到可运行类");
        }
        String packageName = firstGroup(PACKAGE, code);
        return new MainClass(simpleName, packageName == null ? simpleName : packageName + "." + simpleName);
    }

    private static String firstGroup(Pattern pattern, String code) {
        Matcher matcher = pattern.matcher(code);
        return matcher.find() ? matcher.group(1) : null;
    }

    /** 推导出的主类：简单名用于文件名，全限定名用于启动命令。 */
    public record MainClass(String simpleName, String qualifiedName) {
    }

    /** 解析结果：写入容器的文件名（无文件语言为 null），以及容器内执行的完整命令。 */
    public record Resolved(String fileName, List<String> command) {
    }
}
