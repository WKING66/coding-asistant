package com.codingassistant.runner;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 运行器的 HTTP 契约：{@code GET /health} 免鉴权，{@code POST /config} 与 {@code POST /run} 需要 X-Runner-Token。
 *
 * 请求体只接受 language 和 code，镜像、命令、资源上限一律来自运行配置，调用方无法影响执行规格。
 * 响应状态码与响应体形状与历史版本保持一致（服务端 CodeRunnerClient 依赖这些约定）。
 */
@RestController
public class RunnerController {

    private static final Logger log = LoggerFactory.getLogger(RunnerController.class);

    private final ConfigSource configSource;
    private final DockerExecutor executor;

    public RunnerController(ConfigSource configSource, DockerExecutor executor) {
        this.configSource = configSource;
        this.executor = executor;
    }

    /**
     * 健康检查同时暴露当前生效的配置摘要：排查"管理端改了但没生效"时，
     * 直接看这里就知道运行器拿的是配置中心、本地缓存还是配置文件，超时和并发是多少。
     */
    @GetMapping("/health")
    public Map<String, Object> health() {
        RunnerSettings.Snapshot snapshot = configSource.current();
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
     * 返回 200 表示这条推送已被处理（APPLIED 已生效 / IGNORED 版本不比当前新）；
     * 内容非法返回 400，好让服务端日志能暴露两端版本不一致。
     */
    @PostMapping("/config")
    public ResponseEntity<Map<String, Object>> config(@RequestBody(required = false) String body) {
        try {
            boolean applied = configSource.applyFromPush(body == null ? "" : body);
            return ResponseEntity.ok(Map.of("status", applied ? "APPLIED" : "IGNORED"));
        } catch (IllegalArgumentException exception) {
            log.warn("拒绝服务端推送的运行配置：{}", exception.getMessage());
            return ResponseEntity.badRequest().body(Map.of("message", "运行配置不合法：" + exception.getMessage()));
        }
    }

    /** 执行一次代码；并发槽位已满返回 429，让调用方区分"忙"和"故障"。 */
    @PostMapping("/run")
    public ResponseEntity<?> run(@RequestBody(required = false) RunRequest request) {
        if (request == null || request.language() == null || request.code() == null || request.code().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("message", "无效的运行请求"));
        }
        RunnerSettings.Snapshot snapshot = configSource.current();
        LanguageSpec spec = snapshot.language(request.language()).orElse(null);
        if (spec == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "不支持该代码语言"));
        }
        try {
            return ResponseEntity.ok(executor.execute(spec, snapshot.limits(), request.code()));
        } catch (DockerExecutor.BusyException exception) {
            return ResponseEntity.status(429).body(Map.of("message", "Runner is busy"));
        } catch (Exception exception) {
            log.error("代码执行失败：language={}", spec.id(), exception);
            return ResponseEntity.internalServerError().body(Map.of("message", "Runner execution failed"));
        }
    }

    /** 运行请求。 */
    public record RunRequest(String language, String code) {
    }

    /** 请求体无法解析：属于调用方错误，返回 400 而不是落到通用分支的 500。 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> unreadableBody() {
        return ResponseEntity.badRequest().body(Map.of("message", "无效的运行请求"));
    }

    /** 与历史版本一致的错误响应体，避免调用方按状态码分支时还要适配新的错误结构。 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> unexpected(Exception exception) {
        log.error("请求处理失败", exception);
        return ResponseEntity.internalServerError().body(Map.of("message", "Runner execution failed"));
    }
}