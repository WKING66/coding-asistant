package com.codingassistant.runner;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunnerConfigTest {

    private static final Map<String, String> TOKEN_ONLY = Map.of("RUNNER_TOKEN", "test-token");

    @Test
    void 打进jar的默认配置可以独立生效() {
        RunnerConfig config = RunnerConfig.load(null, TOKEN_ONLY);
        RunnerConfig.Snapshot local = config.local();

        assertEquals(9130, config.port());
        assertEquals(200000, config.maxRequestBytes());
        // 默认不连配置中心：只使用本地文件；拉取是兜底，节奏放宽到 5 分钟。
        assertEquals("", config.serverBaseUrl());
        assertEquals(300_000L, config.refreshMillis());
        assertEquals(10_000L, config.retryMillis());
        assertEquals(3, config.maxRetries());
        assertEquals(60_000L, config.silentMillis());
        // 缓存路径由 docker-compose 注入，jar 默认不落盘。
        assertNull(config.cachePath());
        assertEquals("local", local.origin());
        assertEquals(12_000L, local.limits().executionTimeoutMillis());
        assertEquals(1_000_000, local.limits().maxOutputBytes());
        assertEquals(2, local.limits().maxConcurrent());
        assertEquals(256, local.limits().memoryMb());
        assertEquals("", local.limits().runtime());
        assertEquals(RunnerConfig.ImagePolicy.CHECK, local.imagePolicy());
        assertEquals(List.of("java", "javascript", "python"), local.languageIds());
        // 语言按字母序，镜像顺序随之固定；去重后应当是三种。
        assertEquals(List.of("eclipse-temurin:21-jdk-alpine", "node:22-alpine", "python:3.13-alpine"),
                local.images());
    }

    @Test
    void 环境变量覆盖文件里的取值() {
        RunnerConfig config = RunnerConfig.load(null, Map.of(
                "RUNNER_TOKEN", "test-token",
                "RUNNER_EXECUTION_TIMEOUT_SECONDS", "30",
                "RUNNER_MAX_CONCURRENT", "5",
                "RUNNER_MEMORY_MB", "512",
                "RUNNER_SERVER_BASE_URL", "http://server:8080/",
                "RUNNER_CONFIG_REFRESH_SECONDS", "2",
                "RUNNER_CONFIG_RETRY_SECONDS", "5",
                "RUNNER_CONFIG_MAX_RETRIES", "4",
                "RUNNER_CONFIG_SILENT_SECONDS", "90",
                "RUNNER_CONFIG_CACHE", "/app/state/runner-config.json"));
        RunnerConfig.Snapshot local = config.local();

        assertEquals(30_000L, local.limits().executionTimeoutMillis());
        assertEquals(5, local.limits().maxConcurrent());
        assertEquals(512, local.limits().memoryMb());
        assertEquals("http://server:8080/", config.serverBaseUrl());
        assertEquals(2000L, config.refreshMillis());
        assertEquals(5000L, config.retryMillis());
        assertEquals(4, config.maxRetries());
        assertEquals(90_000L, config.silentMillis());
        assertEquals(Path.of("/app/state/runner-config.json"), config.cachePath());
    }

    @Test
    void 外部配置文件逐键覆盖并能新增语言(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("runner.properties");
        Files.writeString(file, """
                limit.executionTimeoutSeconds=3
                image.policy=pull
                language.go.image=golang:1.22-alpine
                language.go.file=main.go
                language.go.command=go run {source}
                language.go.aliases=golang
                """, StandardCharsets.UTF_8);

        RunnerConfig config = RunnerConfig.load(file, TOKEN_ONLY);
        RunnerConfig.Snapshot local = config.local();

        assertEquals(3_000L, local.limits().executionTimeoutMillis());
        assertEquals(RunnerConfig.ImagePolicy.PULL, local.imagePolicy());
        assertEquals("go", local.language("golang").orElseThrow().id());
        // 外部文件只覆盖写到的键，未覆盖的语言仍来自 jar 内配置。
        assertTrue(local.language("python").isPresent());
    }

    @Test
    void 缺少令牌时拒绝启动() {
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> RunnerConfig.load(null, Map.of()));

        assertTrue(error.getMessage().contains("RUNNER_TOKEN"), error.getMessage());
    }

    @Test
    void 别名与语言名都能匹配() {
        RunnerConfig.Snapshot local = RunnerConfig.load(null, TOKEN_ONLY).local();

        assertEquals("python", local.language("PY").orElseThrow().id());
        assertEquals("javascript", local.language("node").orElseThrow().id());
        assertEquals("javascript", local.language("js").orElseThrow().id());
        assertTrue(local.language("cobol").isEmpty());
        assertTrue(local.language(null).isEmpty());
    }

    @Test
    void 配置变化检测基于语言名与镜像() {
        RunnerConfig.Snapshot local = RunnerConfig.load(null, TOKEN_ONLY).local();

        assertEquals(Map.of("java", "eclipse-temurin:21-jdk-alpine",
                "javascript", "node:22-alpine",
                "python", "python:3.13-alpine"), local.languageImages());
        assertFalse(local.languageImages().isEmpty());
    }

    @Test
    void 非法取值给出可定位的错误(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("bad.properties");
        Files.writeString(file, "limit.maxConcurrent=0\n", StandardCharsets.UTF_8);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> RunnerConfig.load(file, TOKEN_ONLY));

        assertTrue(error.getMessage().contains("limit.maxConcurrent"), error.getMessage());
    }

    @Test
    void 未知的镜像策略被拒绝(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("bad.properties");
        Files.writeString(file, "image.policy=sometimes\n", StandardCharsets.UTF_8);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> RunnerConfig.load(file, TOKEN_ONLY));

        assertTrue(error.getMessage().contains("image.policy"), error.getMessage());
    }
}
