package com.codingassistant.runner;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 配置绑定与校验。
 *
 * 键名统一带 runner 前缀：这里同时锁住"绑定根命名空间会踩到环境变量"这个坑——
 * Linux 容器里的 LANGUAGE=en_US:en 曾经被当成语言表去绑定，导致启动直接失败。
 */
class RunnerSettingsTest {

    @EnableConfigurationProperties(RunnerSettings.class)
    static class TestConfiguration {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfiguration.class)
            .withPropertyValues(
                    "runner.language.python.image=python:3.13-alpine",
                    "runner.language.python.command=printf %s \"$RUNNER_SOURCE\" | python -",
                    "runner.language.python.aliases=py",
                    "runner.language.java.image=eclipse-temurin:21-jdk-alpine",
                    "runner.language.java.file={className}.java",
                    "runner.language.java.command=javac -encoding UTF-8 -d {workDir} {source}"
                            + " && java -cp {workDir} {mainClass}");

    @Test
    void 绑定限制语言表与策略() {
        runner.withPropertyValues(
                        "runner.limit.executionTimeoutSeconds=5",
                        "runner.limit.maxOutputBytes=2048",
                        "runner.limit.maxConcurrent=3",
                        "runner.limit.cpuCores=1.5",
                        "runner.limit.memoryMb=128",
                        "runner.limit.pids=32",
                        "runner.limit.tmpfsSizeMb=16",
                        "runner.limit.runtime=runsc",
                        "runner.image.policy=pull",
                        "runner.poll.refreshSeconds=60",
                        "runner.poll.retrySeconds=5",
                        "runner.poll.maxRetries=2",
                        "runner.poll.silentSeconds=90",
                        "runner.cache.path=/tmp/runner-config.json",
                        "runner.server.baseUrl=http://server:8080")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    RunnerSettings settings = context.getBean(RunnerSettings.class);

                    // 秒 → 毫秒的换算发生在访问器里。
                    assertThat(settings.limits().executionTimeoutMillis()).isEqualTo(5_000L);
                    assertThat(settings.limits().maxOutputBytes()).isEqualTo(2048);
                    assertThat(settings.limits().maxConcurrent()).isEqualTo(3);
                    assertThat(settings.limits().cpuCores()).isEqualTo(1.5);
                    assertThat(settings.limits().memoryMb()).isEqualTo(128L);
                    assertThat(settings.limits().pids()).isEqualTo(32L);
                    assertThat(settings.limits().tmpfsSizeMb()).isEqualTo(16L);
                    assertThat(settings.limits().runtime()).isEqualTo("runsc");
                    assertThat(settings.imagePolicy()).isEqualTo(RunnerSettings.ImagePolicy.PULL);
                    assertThat(settings.refreshMillis()).isEqualTo(60_000L);
                    assertThat(settings.retryMillis()).isEqualTo(5_000L);
                    assertThat(settings.maxRetries()).isEqualTo(2);
                    assertThat(settings.silentMillis()).isEqualTo(90_000L);
                    assertThat(settings.cachePath()).isEqualTo(Path.of("/tmp/runner-config.json"));
                    assertThat(settings.serverBaseUrl()).isEqualTo("http://server:8080");

                    // 语言按字母序，别名逗号分隔后拆成列表。
                    assertThat(settings.local().languageIds()).containsExactly("java", "python");
                    assertThat(settings.local().language("PY").orElseThrow().id()).isEqualTo("python");
                    assertThat(settings.local().language("java").orElseThrow().file()).isEqualTo("{className}.java");
                    assertThat(settings.local().images()).containsExactly(
                            "eclipse-temurin:21-jdk-alpine", "python:3.13-alpine");
                });
    }

    @Test
    void 环境变量与语言表同名也不会影响绑定() {
        // LANGUAGE=en_US:en 是 Linux 容器的标准 locale 变量；带前缀绑定后必须完全无关。
        runner.withPropertyValues("LANGUAGE=en_US:en", "LANG=zh_CN.UTF-8", "CONFIG=/etc/runner.properties")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(RunnerSettings.class).local().languageIds())
                            .containsExactly("java", "python");
                });
    }

    @Test
    void 键缺失时使用默认值() {
        runner.run(context -> {
            RunnerSettings settings = context.getBean(RunnerSettings.class);

            assertThat(settings.limits().executionTimeoutMillis()).isEqualTo(12_000L);
            assertThat(settings.limits().maxOutputBytes()).isEqualTo(1_000_000);
            assertThat(settings.limits().maxConcurrent()).isEqualTo(2);
            assertThat(settings.limits().memoryMb()).isEqualTo(256L);
            assertThat(settings.limits().runtime()).isEmpty();
            assertThat(settings.imagePolicy()).isEqualTo(RunnerSettings.ImagePolicy.CHECK);
            assertThat(settings.refreshMillis()).isEqualTo(300_000L);
            assertThat(settings.retryMillis()).isEqualTo(10_000L);
            assertThat(settings.maxRetries()).isEqualTo(3);
            assertThat(settings.silentMillis()).isEqualTo(60_000L);
            assertThat(settings.serverBaseUrl()).isEmpty();
            assertThat(settings.cachePath()).isNull();
            assertThat(settings.local().origin()).isEqualTo("local");
        });
    }

    @Test
    void 超出范围的限制在启动时报错并指明字段() {
        runner.withPropertyValues("runner.limit.maxConcurrent=9999").run(context -> {
            assertThat(context).hasFailed();
            assertThat(messages(context.getStartupFailure()))
                    .contains("runner.limit.maxConcurrent 超出允许范围");
        });
    }

    @Test
    void 未知镜像策略被拒绝() {
        runner.withPropertyValues("runner.image.policy=sometimes").run(context -> {
            assertThat(context).hasFailed();
            assertThat(messages(context.getStartupFailure()))
                    .contains("runner.image.policy 只能是 none / check / pull");
        });
    }

    @Test
    void 缺少语言表时拒绝启动() {
        new ApplicationContextRunner()
                .withUserConfiguration(TestConfiguration.class)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(messages(context.getStartupFailure())).contains("至少需要配置一种语言");
                });
    }

    @Test
    void 语言缺少镜像或命令被拒绝() {
        runner.withPropertyValues("runner.language.go.command=go run {source}").run(context -> {
            assertThat(context).hasFailed();
            assertThat(messages(context.getStartupFailure()))
                    .contains("runner.language.go.image 未配置");
        });
    }

    @Test
    void 语言文件名不允许路径成分() {
        runner.withPropertyValues(
                        "runner.language.evil.image=image",
                        "runner.language.evil.file=../evil.java",
                        "runner.language.evil.command=javac {source}")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(messages(context.getStartupFailure())).contains("只能是文件名");
                });
    }

    @Test
    void 别名被规范化且可用于查找() {
        runner.withPropertyValues("runner.language.node.image=node:22-alpine",
                        "runner.language.node.command=node -",
                        "runner.language.node.aliases= JS , Node ,, ")
                .run(context -> {
                    RunnerSettings settings = context.getBean(RunnerSettings.class);
                    LanguageSpec node = settings.local().language("node").orElseThrow();

                    assertThat(node.aliases()).containsExactly("js", "node");
                    assertThat(settings.local().language("js").orElseThrow().id()).isEqualTo("node");
                    assertThat(settings.local().language(null)).isEmpty();
                    assertThat(settings.local().language("cobol")).isEmpty();
                });
    }

    @Test
    void 语言表顺序稳定() {
        runner.withPropertyValues("runner.language.zzz.image=i", "runner.language.zzz.command=c",
                        "runner.language.aaa.image=i", "runner.language.aaa.command=c")
                .run(context -> assertThat(context.getBean(RunnerSettings.class).local().languageIds())
                        .containsExactly("aaa", "java", "python", "zzz"));

        runner.withPropertyValues("runner.language.zzz.image=i", "runner.language.zzz.command=c")
                .run(context -> assertThat(context.getBean(RunnerSettings.class).local().languageIds())
                        .isEqualTo(List.of("java", "python", "zzz")));
    }
    /** 把异常链上每一层的消息拼起来：Spring 的包装层深浅不一，直接判断根因容易写错。 */
    private static String messages(Throwable throwable) {
        StringBuilder text = new StringBuilder();
        for (Throwable current = throwable; current != null; current = current.getCause()) {
            text.append(current.getMessage()).append(" | ");
        }
        return text.toString();
    }
}