package com.codingassistant.runner;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 真实 Spring 上下文下的接口契约测试。
 *
 * 同时守住三件事：上下文能装配起来（缺 bean 这类问题在 CI 就会被发现，而不是等启动）、
 * runner.properties 能被打进 jar 并在 Spring 下正常绑定、以及对外契约（状态码与响应体形状）与历史版本一致。
 * Docker 执行器被替换成 mock，测试不需要 Docker 守护进程。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "RUNNER_TOKEN=test-token")
class RunnerHttpContractTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private Environment environment;

    @MockitoBean
    private DockerExecutor executor;

    private final HttpClient client = HttpClient.newHttpClient();

    private String baseUrl() {
        return "http://127.0.0.1:" + environment.getProperty("local.server.port");
    }

    private HttpResponse<String> call(String method, String path, String body, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl() + path))
                .header("Content-Type", "application/json");
        if (token != null) {
            builder.header("X-Runner-Token", token);
        }
        builder.method(method, body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static JsonNode json(String body) throws Exception {
        return MAPPER.readTree(body);
    }

    private static String runBody(String language, String code) throws Exception {
        return MAPPER.writeValueAsString(Map.of("language", language, "code", code));
    }

    @Test
    void healthReportsConfigurationFromBundledProperties() throws Exception {
        HttpResponse<String> response = call("GET", "/health", null, null);

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode payload = json(response.body());
        assertThat(payload.path("status").asText()).isEqualTo("UP");
        // 配置文件里没有 server.baseUrl，因此是本地配置；语言表来自 jar 内 runner.properties。
        assertThat(payload.path("configFrom").asText()).isEqualTo("local");
        assertThat(payload.path("executionTimeoutSeconds").asInt()).isEqualTo(12);
        assertThat(payload.path("maxConcurrent").asInt()).isEqualTo(2);
        assertThat(payload.path("maxOutputBytes").asInt()).isEqualTo(1_000_000);
        assertThat(payload.path("memoryMb").asInt()).isEqualTo(256);
        List<String> languages = new java.util.ArrayList<>();
        payload.path("languages").forEach(node -> languages.add(node.asText()));
        assertThat(languages).containsExactly("java", "javascript", "python");
    }

    @Test
    void runRequiresToken() throws Exception {
        HttpResponse<String> response = call("POST", "/run", runBody("python", "print(1)"), null);

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(json(response.body()).path("message").asText()).isEqualTo("Unauthorized");
    }

    @Test
    void configRequiresToken() throws Exception {
        HttpResponse<String> response = call("POST", "/config", "{}", null);

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(json(response.body()).path("message").asText()).isEqualTo("Unauthorized");
    }

    @Test
    void runRejectsUnsupportedLanguageAndBlankCode() throws Exception {
        HttpResponse<String> unsupported = call("POST", "/run", runBody("cobol", "DISPLAY 'x'."), "test-token");
        assertThat(unsupported.statusCode()).isEqualTo(400);
        assertThat(json(unsupported.body()).path("message").asText()).isEqualTo("不支持该代码语言");

        HttpResponse<String> blank = call("POST", "/run", runBody("python", "   "), "test-token");
        assertThat(blank.statusCode()).isEqualTo(400);
        assertThat(json(blank.body()).path("message").asText()).isEqualTo("无效的运行请求");
    }

    @Test
    void runRejectsMalformedBodyWithBadRequest() throws Exception {
        HttpResponse<String> response = call("POST", "/run", "{ not json", "test-token");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(json(response.body()).path("message").asText()).isEqualTo("无效的运行请求");
    }

    @Test
    void runDelegatesToExecutorAndReturnsItsResult() throws Exception {
        when(executor.execute(any(), any(), any()))
                .thenReturn(new ExecutionResult("hello\n", "", 0, 42L, false, false));

        HttpResponse<String> response = call("POST", "/run", runBody("python", "print('hello')"), "test-token");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode payload = json(response.body());
        assertThat(payload.path("stdout").asText()).isEqualTo("hello\n");
        assertThat(payload.path("exitCode").asInt()).isZero();
        assertThat(payload.path("durationMs").asLong()).isEqualTo(42L);
        assertThat(payload.path("timedOut").asBoolean()).isFalse();
        assertThat(payload.path("outputLimited").asBoolean()).isFalse();
    }

    @Test
    void runReportsBusyAsTooManyRequests() throws Exception {
        when(executor.execute(any(), any(), any())).thenThrow(new DockerExecutor.BusyException());

        HttpResponse<String> response = call("POST", "/run", runBody("python", "print(1)"), "test-token");

        assertThat(response.statusCode()).isEqualTo(429);
        assertThat(json(response.body()).path("message").asText()).isEqualTo("Runner is busy");
    }

    @Test
    void runRejectsOversizedBody() throws Exception {
        String huge = runBody("python", "x".repeat(300_000));

        HttpResponse<String> response = call("POST", "/run", huge, "test-token");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(json(response.body()).path("message").asText()).isEqualTo("请求内容超过限制");
    }

    @Test
    @DirtiesContext(methodMode = DirtiesContext.MethodMode.AFTER_METHOD)
    void configPushAppliesAndShowsUpInHealth() throws Exception {
        String pushed = MAPPER.writeValueAsString(Map.of(
                "limits", Map.of("executionTimeoutSeconds", 3, "maxOutputBytes", 2048, "maxConcurrent", 5,
                        "cpuCores", 1.0, "memoryMb", 128, "pids", 32, "tmpfsSizeMb", 16, "runtime", ""),
                "imagePolicy", "none",
                "languages", List.of(Map.of("id", "python", "image", "python:3.13-alpine", "file", "",
                        "command", "printf %s \"$RUNNER_SOURCE\" | python -", "aliases", List.of("py"))),
                "revision", 42));

        HttpResponse<String> applied = call("POST", "/config", pushed, "test-token");
        assertThat(applied.statusCode()).isEqualTo(200);
        assertThat(json(applied.body()).path("status").asText()).isEqualTo("APPLIED");

        JsonNode payload = json(call("GET", "/health", null, null).body());
        assertThat(payload.path("configFrom").asText()).isEqualTo("server");
        assertThat(payload.path("configRevision").asLong()).isEqualTo(42L);
        assertThat(payload.path("executionTimeoutSeconds").asInt()).isEqualTo(3);
        assertThat(payload.path("maxConcurrent").asInt()).isEqualTo(5);
    }

    @Test
    void configRejectsInvalidPayload() throws Exception {
        HttpResponse<String> response = call("POST", "/config",
                "{\"limits\":{\"executionTimeoutSeconds\":5,\"maxOutputBytes\":2048,\"maxConcurrent\":9999,"
                        + "\"cpuCores\":1.0,\"memoryMb\":128,\"pids\":32,\"tmpfsSizeMb\":16,\"runtime\":\"\"},"
                        + "\"imagePolicy\":\"none\",\"languages\":[{\"id\":\"python\",\"image\":\"i\",\"file\":\"\","
                        + "\"command\":\"python -\",\"aliases\":[]}],\"revision\":7}",
                "test-token");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(json(response.body()).path("message").asText())
                .startsWith("运行配置不合法：").contains("maxConcurrent");
    }

    /**
     * 未知路径返回 404。
     *
     * 历史实现返回 404 {"message":"Not found"}；Spring Boot 4 已移除
     * throw-exception-if-no-handler-found，未知路径由框架统一处理，返回标准错误体。
     * 后端只调用 /health、/config、/run 三个接口，这里只锁住状态码。
     */
    @Test
    void unknownPathReturnsNotFound() throws Exception {
        HttpResponse<String> response = call("GET", "/nope", null, null);

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.body()).contains("404");
    }
}