package com.codingassistant.config;

import com.codingassistant.service.RunnerConfigService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 推送这半边：请求要打到运行器的 /config、带共享令牌和完整配置；运行器不可达时只返回 false，不抛异常。
 */
class RunnerConfigPusherTest {

    private static RunnerConfigService.ExecutionConfig config() {
        return new RunnerConfigService.ExecutionConfig(
                new RunnerConfigService.Limits(5L, 2048, 3, 1.0, 128L, 32L, 16L, ""),
                "none",
                List.of(new RunnerConfigService.Language("python", "python:3.13-alpine", "",
                        "printf %s \"$RUNNER_SOURCE\" | python -", List.of("py"))),
                42L);
    }

    private static RunnerConfigPusher pusherFor(String baseUrl) {
        RunnerConfigService service = mock(RunnerConfigService.class);
        when(service.read()).thenReturn(config());
        return new RunnerConfigPusher(service, baseUrl, "shared-token");
    }

    @Test
    void 推送带上令牌和完整配置() throws IOException {
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> token = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/config", exchange -> {
            path.set(exchange.getRequestURI().getPath());
            token.set(exchange.getRequestHeaders().getFirst("X-Runner-Token"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        try {
            RunnerConfigPusher pusher = pusherFor("http://127.0.0.1:" + server.getAddress().getPort());

            assertThat(pusher.push()).isTrue();
            assertThat(path.get()).isEqualTo("/config");
            assertThat(token.get()).isEqualTo("shared-token");
            assertThat(body.get())
                    .contains("\"revision\":42")
                    .contains("\"imagePolicy\":\"none\"")
                    .contains("\"maxConcurrent\":3");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void 基础地址带结尾斜杠时也能拼出正确路径() throws IOException {
        AtomicReference<String> path = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/config", exchange -> {
            path.set(exchange.getRequestURI().getPath());
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        try {
            assertThat(pusherFor("http://127.0.0.1:" + server.getAddress().getPort() + "/").push()).isTrue();
            assertThat(path.get()).isEqualTo("/config");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void 运行器不可达时推送失败但不抛异常() {
        // 127.0.0.1:1 上不会有服务在监听。
        assertThat(pusherFor("http://127.0.0.1:1").push()).isFalse();
    }
}
