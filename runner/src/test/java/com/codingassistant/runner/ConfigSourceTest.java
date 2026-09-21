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
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 推拉模型：推送立即生效、旧修订号被忽略、缓存落盘与重启加载、拉取兜底、非法内容整包拒绝。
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

    private static RunnerConfig configFor(String baseUrl, Map<String, String> extra) {
        Map<String, String> env = new HashMap<>();
        env.put("RUNNER_TOKEN", "test-token");
        if (baseUrl != null) {
            env.put("RUNNER_SERVER_BASE_URL", baseUrl);
        }
        // 把拉取节奏压到秒级，测试不必等 5 分钟。
        env.put("RUNNER_CONFIG_REFRESH_SECONDS", "1");
        env.put("RUNNER_CONFIG_RETRY_SECONDS", "1");
        env.put("RUNNER_CONFIG_MAX_RETRIES", "1");
        env.put("RUNNER_CONFIG_SILENT_SECONDS", "1");
        env.putAll(extra);
        return RunnerConfig.load(null, env);
    }

    @Test
    void 解析服务端配置并转成运行器快照() throws Exception {
        ConfigSource.Applied applied = ConfigSource.parse(payload(7), MAPPER);
        RunnerConfig.Snapshot snapshot = applied.snapshot();

        assertEquals(7L, applied.revision());
        assertEquals("server", snapshot.origin());
        assertEquals(5_000L, snapshot.limits().executionTimeoutMillis());
        assertEquals(2048, snapshot.limits().maxOutputBytes());
        assertEquals(3, snapshot.limits().maxConcurrent());
        assertEquals(128, snapshot.limits().memoryMb());
        assertEquals(RunnerConfig.ImagePolicy.NONE, snapshot.imagePolicy());
        assertEquals(List.of("python"), snapshot.languageIds());
        assertEquals("python", snapshot.language("py").orElseThrow().id());
    }

    @Test
    void 超出范围或非法的内容整包拒绝() {
        assertThrows(IllegalArgumentException.class,
                () -> ConfigSource.parse(payload(1).replace("\"maxConcurrent\":3", "\"maxConcurrent\":999"), MAPPER));
        assertThrows(IllegalArgumentException.class,
                () -> ConfigSource.parse(payload(1).replace("\"imagePolicy\":\"none\"", "\"imagePolicy\":\"whatever\""), MAPPER));
        // 文件名带路径成分：由 LanguageSpec 在构造时拒绝。
        assertThrows(IllegalArgumentException.class,
                () -> ConfigSource.parse(payload(1).replace("\"file\":\"\"", "\"file\":\"../evil.py\""), MAPPER));
        // 语言名与别名重复。
        assertThrows(IllegalArgumentException.class,
                () -> ConfigSource.parse(payload(1).replace("\"aliases\":[\"py\"]", "\"aliases\":[\"python\"]"), MAPPER));
    }

    @Test
    void 推送立即生效且不比当前新的修订号被忽略() {
        ConfigSource source = new ConfigSource(configFor(null, Map.of()), snapshot -> {
        });

        assertTrue(source.applyFromPush(payload(5)));
        assertEquals(5L, source.revision());
        assertEquals("server", source.snapshot().origin());
        assertEquals(List.of("python"), source.snapshot().languageIds());

        // 同一份配置重复推送：忽略，不重复触发镜像准备。
        assertFalse(source.applyFromPush(payload(5)));
        // 更旧的版本：忽略，避免乱序把新配置改回旧值。
        assertFalse(source.applyFromPush(payload(3)));
        assertEquals(5L, source.revision());

        assertTrue(source.applyFromPush(payload(9)));
        assertEquals(9L, source.revision());
    }

    @Test
    void 推送非法内容时抛异常且不改变当前配置() {
        ConfigSource source = new ConfigSource(configFor(null, Map.of()), snapshot -> {
        });
        assertTrue(source.applyFromPush(payload(5)));

        // 非法内容由调用方转成 400；当前配置必须保持不变。
        assertThrows(IllegalArgumentException.class, () -> source.applyFromPush("{ 不是 JSON"));
        assertThrows(IllegalArgumentException.class,
                () -> source.applyFromPush(payload(6).replace("\"maxConcurrent\":3", "\"maxConcurrent\":0")));
        assertThrows(IllegalArgumentException.class,
                () -> source.applyFromPush("{\"limits\":{},\"imagePolicy\":\"none\",\"languages\":[],\"revision\":6}"));

        assertEquals(5L, source.revision());
        assertEquals(3, source.snapshot().limits().maxConcurrent());
    }

    @Test
    void 未配置服务端地址时只使用本地文件(@TempDir Path directory) {
        RunnerConfig config = RunnerConfig.load(null, Map.of("RUNNER_TOKEN", "test-token"));
        ConfigSource source = new ConfigSource(config, snapshot -> {
        });

        assertFalse(source.remoteEnabled());
        assertNull(config.cachePath());
        assertEquals("local", source.current().origin());
        assertEquals(0L, source.revision());
        assertEquals(List.of("java", "javascript", "python"), source.current().languageIds());
    }

    @Test
    void 服务端不可达时继续使用本地文件() {
        // 127.0.0.1:1 上不会有服务在监听。
        ConfigSource source = new ConfigSource(configFor("http://127.0.0.1:1", Map.of()), snapshot -> {
        });

        assertTrue(source.remoteEnabled());
        assertEquals("local", source.current().origin());
        assertEquals(List.of("java", "javascript", "python"), source.current().languageIds());
    }

    @Test
    void 启用缓存时重启后先加载缓存的配置(@TempDir Path directory) {
        Path cache = directory.resolve("state").resolve("runner-config.json");
        RunnerConfig config = configFor(null, Map.of("RUNNER_CONFIG_CACHE", cache.toString()));

        ConfigSource first = new ConfigSource(config, snapshot -> {
        });
        assertTrue(first.applyFromPush(payload(42)));
        assertTrue(cache.toFile().isFile());
        assertEquals(42L, first.revision());

        // 模拟重启：新建一个实例，此时还没有连过服务端，但应当已经拿到缓存里的配置。
        ConfigSource restarted = new ConfigSource(config, snapshot -> {
        });
        assertEquals("cache", restarted.snapshot().origin());
        assertEquals(42L, restarted.revision());
        assertEquals(List.of("python"), restarted.snapshot().languageIds());
        assertEquals(3, restarted.snapshot().limits().maxConcurrent());
    }

    @Test
    void 缓存内容损坏时回退本地文件(@TempDir Path directory) throws IOException {
        Path cache = directory.resolve("runner-config.json");
        java.nio.file.Files.writeString(cache, "{ 坏掉的缓存", StandardCharsets.UTF_8);
        RunnerConfig config = configFor(null, Map.of("RUNNER_CONFIG_CACHE", cache.toString()));

        ConfigSource source = new ConfigSource(config, snapshot -> {
        });

        assertEquals("local", source.snapshot().origin());
        assertEquals(List.of("java", "javascript", "python"), source.snapshot().languageIds());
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
            ConfigSource source = new ConfigSource(configFor(
                    "http://127.0.0.1:" + server.getAddress().getPort(),
                    Map.of("RUNNER_CONFIG_MAX_RETRIES", "2")), snapshot -> {
            });

            source.current();
            assertEquals(1, attempts.get(), "第一次拉取应当立即发起");
            source.current();
            assertEquals(1, attempts.get(), "重试窗口内不应重复发请求");

            Thread.sleep(1_100);
            source.current();
            assertEquals(2, attempts.get(), "第一次重试");

            Thread.sleep(1_100);
            source.current();
            assertEquals(3, attempts.get(), "第二次重试");

            Thread.sleep(1_100);
            source.current();
            assertEquals(4, attempts.get(), "重试用尽后按静默间隔再试一次");

            source.current();
            assertEquals(4, attempts.get(), "静默期内不应重复发请求");

            // 全程失败：一直沿用本地文件里的配置，不崩溃。
            assertEquals("local", source.snapshot().origin());
            assertEquals(0L, source.revision());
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
            ConfigSource source = new ConfigSource(
                    configFor("http://127.0.0.1:" + server.getAddress().getPort(), Map.of()), snapshot -> {
            });

            source.current();
            assertEquals(1, attempts.get());
            assertEquals("local", source.snapshot().origin());

            // 服务端恢复后，下一次尝试应当成功并切回服务端配置。
            healthy.set(true);
            Thread.sleep(1_100);
            source.current();
            assertEquals("server", source.snapshot().origin());
            assertEquals(3L, source.revision());
            assertEquals(List.of("python"), source.snapshot().languageIds());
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
        AtomicReference<RunnerConfig.Snapshot> prepared = new AtomicReference<>();
        try {
            ConfigSource source = new ConfigSource(
                    configFor("http://127.0.0.1:" + server.getAddress().getPort(), Map.of()),
                    prepared::set);

            RunnerConfig.Snapshot first = source.current();
            assertEquals("server", first.origin());
            assertEquals(List.of("python"), first.languageIds());
            assertEquals(1L, source.revision());
            // 语言集合变化时触发镜像准备回调。
            assertEquals(List.of("python"), prepared.get().languageIds());

            // 服务端换成另一种语言，刷新周期过后应当生效。
            response.set(envelope(2).replace("\"id\":\"python\"", "\"id\":\"javascript\""));
            Thread.sleep(1_100);
            assertEquals(List.of("javascript"), source.current().languageIds());
            assertEquals(2L, source.revision());

            // 服务端开始返回非法内容：保留上一次成功的配置，不回退也不崩溃。
            response.set(envelope(3).replace("\"maxConcurrent\":3", "\"maxConcurrent\":0"));
            Thread.sleep(1_100);
            assertEquals("server", source.current().origin());
            assertEquals(List.of("javascript"), source.current().languageIds());
            assertEquals(2L, source.revision());

            // 业务错误码（例如令牌不对）同样保留原配置。
            response.set("{\"code\":1403,\"message\":\"运行器令牌无效\"}");
            Thread.sleep(1_100);
            assertEquals(2L, source.revision());
        } finally {
            server.stop(0);
        }
    }
}
