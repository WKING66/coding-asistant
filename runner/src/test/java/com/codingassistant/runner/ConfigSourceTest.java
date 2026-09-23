package com.codingassistant.runner;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 推拉模型：推送立即生效、旧修订号被忽略、缓存落盘与重启加载、拉取兜底、非法内容整包拒绝。
 *
 * 这里直接构造 RunnerSettings（不启 Spring 上下文），配置文件本身的加载与绑定由
 * {@link RunnerHttpContractTest} 用真实上下文覆盖。
 */
class ConfigSourceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private static String payload(long revision) {
        // 不能直接用 formatted：命令模板里的 printf %s 会被当成格式符。
        return """
                {"limits":{"executionTimeoutSeconds":5,"maxOutputBytes":2048,"maxConcurrent":3,"cpuCores":1.0,
                "memoryMb":128,"pids":32,"tmpfsSizeMb":16,"runtime":""},"imagePolicy":"none",
                "languages":[{"id":"python","image":"python:3.13-alpine","file":"","command":"printf %s \\"$RUNNER_SOURCE\\" | python -","aliases":["py"]}],
                "revision":__REVISION__}
                """.replace("__REVISION__", Long.toString(revision));
    }

    private static String envelope(long revision) {
        return "{\"code\":0,\"message\":\"ok\",\"data\":" + payload(revision) + "}";
    }

    /** 压到秒级的拉取节奏，避免测试等 5 分钟。 */
    private static RunnerSettings settings(String baseUrl, Path cachePath) {
        RunnerSettings settings = new RunnerSettings();
        settings.getServer().setBaseUrl(baseUrl == null ? "" : baseUrl);
        settings.getPoll().setRefreshSeconds(1);
        settings.getPoll().setRetrySeconds(1);
        settings.getPoll().setMaxRetries(1);
        settings.getPoll().setSilentSeconds(1);
        if (cachePath != null) {
            settings.getCache().setPath(cachePath.toString());
        }
        RunnerSettings.Language python = new RunnerSettings.Language();
        python.setImage("python:3.13-alpine");
        python.setCommand("printf %s \"$RUNNER_SOURCE\" | python -");
        python.setAliases(List.of("py"));
        settings.getLanguage().put("python", python);
        return settings;
    }

    private static ConfigSource source(RunnerSettings settings, Consumer<RunnerSettings.Snapshot> callback) {
        return new ConfigSource(settings, "test-token", MAPPER, callback);
    }

    @Test
    void 解析服务端配置并转成运行器快照() {
        ConfigSource.Applied applied = ConfigSource.parse(payload(7), MAPPER);
        RunnerSettings.Snapshot snapshot = applied.snapshot();

        assertThat(applied.revision()).isEqualTo(7L);
        assertThat(snapshot.origin()).isEqualTo("server");
        assertThat(snapshot.limits().executionTimeoutMillis()).isEqualTo(5_000L);
        assertThat(snapshot.limits().maxOutputBytes()).isEqualTo(2048);
        assertThat(snapshot.limits().maxConcurrent()).isEqualTo(3);
        assertThat(snapshot.limits().memoryMb()).isEqualTo(128L);
        assertThat(snapshot.imagePolicy()).isEqualTo(RunnerSettings.ImagePolicy.NONE);
        assertThat(snapshot.languageIds()).containsExactly("python");
        assertThat(snapshot.language("py").orElseThrow().id()).isEqualTo("python");
    }

    @Test
    void 超出范围或非法的内容整包拒绝() {
        assertThatThrownBy(() -> ConfigSource.parse(
                payload(1).replace("\"maxConcurrent\":3", "\"maxConcurrent\":999"), MAPPER))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ConfigSource.parse(
                payload(1).replace("\"imagePolicy\":\"none\"", "\"imagePolicy\":\"whatever\""), MAPPER))
                .isInstanceOf(IllegalArgumentException.class);
        // 文件名带路径成分：由 LanguageSpec 在构造时拒绝。
        assertThatThrownBy(() -> ConfigSource.parse(
                payload(1).replace("\"file\":\"\"", "\"file\":\"../evil.py\""), MAPPER))
                .isInstanceOf(IllegalArgumentException.class);
        // 语言名与别名重复。
        assertThatThrownBy(() -> ConfigSource.parse(
                payload(1).replace("\"aliases\":[\"py\"]", "\"aliases\":[\"python\"]"), MAPPER))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 推送立即生效且不比当前新的修订号被忽略() {
        ConfigSource source = source(settings(null, null), snapshot -> {
        });

        assertThat(source.applyFromPush(payload(5))).isTrue();
        assertThat(source.revision()).isEqualTo(5L);
        assertThat(source.snapshot().origin()).isEqualTo("server");
        assertThat(source.snapshot().languageIds()).containsExactly("python");

        // 同一份配置重复推送：忽略，不重复触发镜像准备。
        assertThat(source.applyFromPush(payload(5))).isFalse();
        // 更旧的版本：忽略，避免乱序把新配置改回旧值。
        assertThat(source.applyFromPush(payload(3))).isFalse();
        assertThat(source.revision()).isEqualTo(5L);

        assertThat(source.applyFromPush(payload(9))).isTrue();
        assertThat(source.revision()).isEqualTo(9L);
    }

    @Test
    void 推送非法内容时抛异常且不改变当前配置() {
        ConfigSource source = source(settings(null, null), snapshot -> {
        });
        assertThat(source.applyFromPush(payload(5))).isTrue();

        // 非法内容由调用方转成 400；当前配置必须保持不变。
        assertThatThrownBy(() -> source.applyFromPush("{ 不是 JSON")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> source.applyFromPush(
                payload(6).replace("\"maxConcurrent\":3", "\"maxConcurrent\":0")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> source.applyFromPush(
                "{\"limits\":{},\"imagePolicy\":\"none\",\"languages\":[],\"revision\":6}"))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(source.revision()).isEqualTo(5L);
        assertThat(source.snapshot().limits().maxConcurrent()).isEqualTo(3);
    }

    @Test
    void 未配置服务端地址时只使用本地配置() {
        ConfigSource source = source(settings(null, null), snapshot -> {
        });

        assertThat(source.remoteEnabled()).isFalse();
        assertThat(source.current().origin()).isEqualTo("local");
        assertThat(source.revision()).isZero();
        assertThat(source.current().languageIds()).containsExactly("python");
    }

    @Test
    void 服务端不可达时继续使用本地配置() {
        // 127.0.0.1:1 上不会有服务在监听。
        ConfigSource source = source(settings("http://127.0.0.1:1", null), snapshot -> {
        });

        assertThat(source.remoteEnabled()).isTrue();
        assertThat(source.current().origin()).isEqualTo("local");
        assertThat(source.current().languageIds()).containsExactly("python");
    }

    @Test
    void 启用缓存时重启后先加载缓存的配置(@TempDir Path directory) {
        Path cache = directory.resolve("state").resolve("runner-config.json");
        RunnerSettings settings = settings(null, cache);

        ConfigSource first = source(settings, snapshot -> {
        });
        assertThat(first.applyFromPush(payload(42))).isTrue();
        assertThat(cache.toFile()).isFile();
        assertThat(first.revision()).isEqualTo(42L);

        // 模拟重启：新建实例，此时还没连过服务端，但应当已经拿到缓存里的配置。
        ConfigSource restarted = source(settings, snapshot -> {
        });
        assertThat(restarted.snapshot().origin()).isEqualTo("cache");
        assertThat(restarted.revision()).isEqualTo(42L);
        assertThat(restarted.snapshot().languageIds()).containsExactly("python");
        assertThat(restarted.snapshot().limits().maxConcurrent()).isEqualTo(3);
    }

    @Test
    void 缓存内容损坏时回退本地配置(@TempDir Path directory) throws IOException {
        Path cache = directory.resolve("runner-config.json");
        Files.writeString(cache, "{ 坏掉的缓存", StandardCharsets.UTF_8);

        ConfigSource source = source(settings(null, cache), snapshot -> {
        });

        assertThat(source.snapshot().origin()).isEqualTo("local");
        assertThat(source.snapshot().languageIds()).containsExactly("python");
    }

    @Test
    void 拉取失败按重试与静默节奏推进() throws IOException, InterruptedException {
        AtomicInteger attempts = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/internal/runner-config", exchange -> {
            attempts.incrementAndGet();
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
        });
        server.start();
        try {
            // 重试上限设为 2：首次失败 + 2 次重试，第 4 次开始进入静默期。
            RunnerSettings settings = settings("http://127.0.0.1:" + server.getAddress().getPort(), null);
            settings.getPoll().setMaxRetries(2);
            ConfigSource source = source(settings, snapshot -> {
            });

            source.current();
            assertThat(attempts.get()).isEqualTo(1);
            source.current();
            assertThat(attempts.get()).as("重试窗口内不应重复发请求").isEqualTo(1);

            Thread.sleep(1_100);
            source.current();
            assertThat(attempts.get()).as("第一次重试").isEqualTo(2);

            Thread.sleep(1_100);
            source.current();
            assertThat(attempts.get()).as("第二次重试").isEqualTo(3);

            Thread.sleep(1_100);
            source.current();
            assertThat(attempts.get()).as("重试用尽后按静默间隔再试一次").isEqualTo(4);

            source.current();
            assertThat(attempts.get()).as("静默期内不应重复发请求").isEqualTo(4);

            // 全程失败：一直沿用本地配置，不崩溃。
            assertThat(source.snapshot().origin()).isEqualTo("local");
            assertThat(source.revision()).isZero();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void 恢复后回到正常拉取节奏() throws IOException, InterruptedException {
        AtomicInteger attempts = new AtomicInteger();
        AtomicReference<Boolean> healthy = new AtomicReference<>(false);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/internal/runner-config", exchange -> {
            attempts.incrementAndGet();
            if (!healthy.get()) {
                exchange.sendResponseHeaders(503, -1);
                exchange.close();
                return;
            }
            byte[] body = envelope(3).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            ConfigSource source = source(settings("http://127.0.0.1:" + server.getAddress().getPort(), null),
                    snapshot -> {
                    });

            source.current();
            assertThat(attempts.get()).isEqualTo(1);
            assertThat(source.snapshot().origin()).isEqualTo("local");

            // 服务端恢复后，下一次尝试应当成功并切回服务端配置。
            healthy.set(true);
            Thread.sleep(1_100);
            source.current();
            assertThat(source.snapshot().origin()).isEqualTo("server");
            assertThat(source.revision()).isEqualTo(3L);
            assertThat(source.snapshot().languageIds()).containsExactly("python");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void 拉取成功后在刷新周期内生效并能再次刷新() throws IOException, InterruptedException {
        AtomicReference<String> response = new AtomicReference<>(envelope(1));
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/internal/runner-config", exchange -> {
            byte[] body = response.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        AtomicReference<RunnerSettings.Snapshot> prepared = new AtomicReference<>();
        try {
            ConfigSource source = source(settings("http://127.0.0.1:" + server.getAddress().getPort(), null),
                    prepared::set);

            RunnerSettings.Snapshot first = source.current();
            assertThat(first.origin()).isEqualTo("server");
            assertThat(first.languageIds()).containsExactly("python");
            assertThat(source.revision()).isEqualTo(1L);
            // 本地配置与下发的语言集合相同（都是 python），镜像没变化就不应触发准备回调。
            assertThat(prepared.get()).isNull();

            // 服务端换成另一种语言，刷新周期过后应当生效，并触发镜像准备回调。
            response.set(envelope(2).replace("\"id\":\"python\"", "\"id\":\"javascript\""));
            Thread.sleep(1_100);
            assertThat(source.current().languageIds()).containsExactly("javascript");
            assertThat(source.revision()).isEqualTo(2L);
            assertThat(prepared.get().languageIds()).containsExactly("javascript");

            // 服务端开始返回非法内容：保留上一次成功的配置，不回退也不崩溃。
            response.set(envelope(3).replace("\"maxConcurrent\":3", "\"maxConcurrent\":0"));
            Thread.sleep(1_100);
            assertThat(source.current().origin()).isEqualTo("server");
            assertThat(source.current().languageIds()).containsExactly("javascript");
            assertThat(source.revision()).isEqualTo(2L);

            // 业务错误码（例如令牌不对）同样保留原配置。
            response.set("{\"code\":1403,\"message\":\"运行器令牌无效\"}");
            Thread.sleep(1_100);
            assertThat(source.revision()).isEqualTo(2L);
        } finally {
            server.stop(0);
        }
    }
}