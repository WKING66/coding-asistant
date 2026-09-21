package com.codingassistant.runner;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 运行器的 HTTP 契约：GET /health 免鉴权，POST /run 需要 X-Runner-Token。
 *
 * 请求体只接受 language 和 code，镜像、命令、资源上限一律来自运行配置，
 * 调用方无法影响执行规格。
 */
public final class RunnerHttpHandler implements HttpHandler {

    private static final Logger log = LoggerFactory.getLogger(RunnerHttpHandler.class);
    private static final String TOKEN_HEADER = "X-Runner-Token";

    private final RunnerConfig config;
    private final ConfigSource configSource;
    private final DockerExecutor executor;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private final byte[] expectedToken;

    public RunnerHttpHandler(RunnerConfig config, ConfigSource configSource, DockerExecutor executor) {
        this.config = config;
        this.configSource = configSource;
        this.executor = executor;
        this.expectedToken = config.token().getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        int status;
        try {
            if ("GET".equals(method) && "/health".equals(path)) {
                status = respond(exchange, 200, health());
            } else if ("POST".equals(method) && "/config".equals(path)) {
                status = receiveConfig(exchange);
            } else if ("POST".equals(method) && "/run".equals(path)) {
                status = run(exchange);
            } else {
                status = respond(exchange, 404, Map.of("message", "Not found"));
            }
        } catch (Exception exception) {
            // 到这里说明响应还没写出去，可以直接回 500。响应体与请求体都不记日志。
            log.error("请求处理失败：{} {}", method, path, exception);
            status = respond(exchange, 500, Map.of("message", "Runner execution failed"));
        } finally {
            exchange.close();
        }
        log.info("{} {} -> {}", method, path, status);
    }

    /**
     * 健康检查同时暴露当前生效的配置摘要：排查“管理端改了但没生效”时，
     * 直接看这里就知道运行器拿的是配置中心还是本地文件、超时和并发是多少。
     */
    private Map<String, Object> health() {
        RunnerConfig.Snapshot snapshot = configSource.current();
        Map<String, Object> health = new LinkedHashMap<>();
        health.put("status", "UP");
        health.put("configFrom", snapshot.origin());
        health.put("configRevision", configSource.revision());
        health.put("configCacheEnabled", configSource.cacheEnabled());
        health.put("languages", snapshot.languageIds());
        health.put("executionTimeoutSeconds", snapshot.limits().executionTimeoutMillis() / 1000);
        health.put("maxConcurrent", snapshot.limits().maxConcurrent());
        health.put("maxOutputBytes", snapshot.limits().maxOutputBytes());
        health.put("memoryMb", snapshot.limits().memoryMb());
        return health;
    }

    /**
     * 接收服务端推送的运行配置。
     *
     * 返回 200 表示这条推送已被处理（APPLIED 已生效 / IGNORED 版本不比当前新），
     * 校验失败返回 400，鉴权失败返回 401；服务端只看状态码，不因 IGNORED 记错误日志。
     */
    private int receiveConfig(HttpExchange exchange) throws IOException {
        if (!authorized(exchange)) {
            return respond(exchange, 401, Map.of("message", "Unauthorized"));
        }
        byte[] body = exchange.getRequestBody().readNBytes(config.maxRequestBytes() + 1);
        if (body.length > config.maxRequestBytes()) {
            return respond(exchange, 400, Map.of("message", "请求内容超过限制"));
        }
        try {
            boolean applied = configSource.applyFromPush(new String(body, StandardCharsets.UTF_8));
            return respond(exchange, 200, Map.of("status", applied ? "APPLIED" : "IGNORED"));
        } catch (IllegalArgumentException exception) {
            // 服务端只会推送自己校验过的配置，走到这里通常意味着两端版本不一致，用 400 让服务端日志可见。
            log.warn("拒绝服务端推送的运行配置：{}", exception.getMessage());
            return respond(exchange, 400, Map.of("message", "运行配置不合法：" + exception.getMessage()));
        }
    }

    private int run(HttpExchange exchange) throws IOException {
        if (!authorized(exchange)) {
            return respond(exchange, 401, Map.of("message", "Unauthorized"));
        }

        byte[] body = exchange.getRequestBody().readNBytes(config.maxRequestBytes() + 1);
        if (body.length > config.maxRequestBytes()) {
            return respond(exchange, 400, Map.of("message", "请求内容超过限制"));
        }

        RunRequest request;
        try {
            request = mapper.readValue(body, RunRequest.class);
        } catch (Exception exception) {
            return respond(exchange, 400, Map.of("message", "无效的运行请求"));
        }
        if (request == null || request.language() == null || request.code() == null || request.code().isBlank()) {
            return respond(exchange, 400, Map.of("message", "无效的运行请求"));
        }

        RunnerConfig.Snapshot snapshot = configSource.current();
        LanguageSpec spec = snapshot.language(request.language()).orElse(null);
        if (spec == null) {
            return respond(exchange, 400, Map.of("message", "不支持该代码语言"));
        }

        try {
            return respond(exchange, 200, executor.execute(spec, snapshot.limits(), request.code()));
        } catch (DockerExecutor.BusyException exception) {
            return respond(exchange, 429, Map.of("message", "Runner is busy"));
        } catch (Exception exception) {
            log.error("代码执行失败：language={}", spec.id(), exception);
            return respond(exchange, 500, Map.of("message", "Runner execution failed"));
        }
    }

    private boolean authorized(HttpExchange exchange) {
        String provided = exchange.getRequestHeaders().getFirst(TOKEN_HEADER);
        // 常量时间比较，避免通过响应时间猜令牌。
        return provided != null
                && MessageDigest.isEqual(provided.trim().getBytes(StandardCharsets.UTF_8), expectedToken);
    }

    private int respond(HttpExchange exchange, int status, Object payload) throws IOException {
        byte[] body = mapper.writeValueAsBytes(payload);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
        return status;
    }

    /** 运行请求。 */
    public record RunRequest(String language, String code) {
    }
}
