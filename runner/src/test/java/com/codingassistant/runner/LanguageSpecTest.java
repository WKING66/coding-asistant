package com.codingassistant.runner;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LanguageSpecTest {

    private static final String WORK_DIR = ContainerSpec.WORK_DIR;

    @Test
    void 脚本语言的源码不进命令行() {
        LanguageSpec spec = new LanguageSpec("python", "python:3.13-alpine", "", List.of("py"),
                "printf %s \"$RUNNER_SOURCE\" | python -");

        LanguageSpec.Resolved resolved = spec.resolve("print(1)", WORK_DIR);

        assertNull(resolved.fileName());
        assertEquals(List.of("sh", "-c", "printf %s \"$RUNNER_SOURCE\" | python -"), resolved.command());
    }

    @Test
    void java先落盘再编译文件名用简单类名启动命令用全限定名() {
        LanguageSpec spec = new LanguageSpec("java", "eclipse-temurin:21-jdk-alpine", "{className}.java",
                List.of(), "printf %s \"$RUNNER_SOURCE\" > {source}"
                + " && javac -encoding UTF-8 -d {workDir} {source} && java -cp {workDir} {mainClass}");

        LanguageSpec.Resolved resolved = spec.resolve("""
                package demo;

                public final class Hello {
                    public static void main(String[] args) {
                        System.out.println("hi");
                    }
                }
                """, WORK_DIR);

        assertEquals("Hello.java", resolved.fileName());
        assertEquals(List.of("sh", "-c", "printf %s \"$RUNNER_SOURCE\" > /w/Hello.java"
                + " && javac -encoding UTF-8 -d /w /w/Hello.java && java -cp /w demo.Hello"), resolved.command());
    }

    @Test
    void 没有public类时使用第一个class() {
        assertEquals("Runner", LanguageSpec.deriveMainClass("class Runner { }").qualifiedName());
        assertEquals("Runner", LanguageSpec.deriveMainClass("class Runner { }").simpleName());
    }

    @Test
    void 推导不出类名时拒绝执行() {
        assertThrows(IllegalArgumentException.class,
                () -> LanguageSpec.deriveMainClass("System.out.println(1);"));
    }

    @Test
    void 命令模板不含类名占位符时不推导类名() {
        LanguageSpec spec = new LanguageSpec("python", "python:3.13-alpine", "", List.of(),
                "printf %s \"$RUNNER_SOURCE\" | python -");

        assertNull(spec.resolve("class Fake { }", WORK_DIR).fileName());
    }

    @Test
    void 命令用到源码路径但没配文件名时拒绝启动() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new LanguageSpec("java", "image", "", List.of(), "javac {source}"));

        assertTrue(error.getMessage().contains("language.java.file"), error.getMessage());
    }

    @Test
    void 文件名不允许路径成分() {
        assertThrows(IllegalArgumentException.class,
                () -> new LanguageSpec("java", "image", "../evil.java", List.of(), "javac {source}"));
        assertThrows(IllegalArgumentException.class,
                () -> new LanguageSpec("java", "image", "sub/Evil.java", List.of(), "javac {source}"));
    }

    @Test
    void 文件名不允许使用全限定类名占位符() {
        // public class Hello 必须写在 Hello.java 里，{mainClass} 会生成 demo.Hello.java 而编译失败。
        assertThrows(IllegalArgumentException.class,
                () -> new LanguageSpec("java", "image", "{mainClass}.java", List.of(), "javac {source}"));
    }

    @Test
    void 别名与语言名都能匹配() {
        LanguageSpec spec = new LanguageSpec("javascript", "node:22-alpine", "",
                List.of("js", "node"), "node -");

        assertTrue(spec.matches("javascript"));
        assertTrue(spec.matches("node"));
        assertFalse(spec.matches("java"));
    }

    @Test
    void 代码内容不会进入命令行() {
        String marker = UUID.randomUUID().toString();
        LanguageSpec spec = new LanguageSpec("python", "python:3.13-alpine", "", List.of(),
                "printf %s \"$RUNNER_SOURCE\" | python -");

        String commandLine = spec.resolve("print('" + marker + "')", WORK_DIR).command().get(2);

        assertFalse(commandLine.contains(marker));
    }
}
