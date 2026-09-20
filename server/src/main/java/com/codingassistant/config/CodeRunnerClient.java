package com.codingassistant.config;

import com.codingassistant.common.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

import static com.codingassistant.common.BusinessConstants.ErrorCode.RUNNER_UNAVAILABLE;

/** 只向内网 Runner 发送已由业务层从数据库提取的代码。 */
@Slf4j
@Component
public class CodeRunnerClient {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient;
    private final URI runUri;
    private final String token;
    private final Duration timeout;

    public CodeRunnerClient(@Value("${app.runner.base-url}") String baseUrl,
                            @Value("${app.runner.token}") String token,
                            @Value("${app.runner.request-timeout-seconds:15}") long timeoutSeconds) {
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        this.runUri = URI.create(baseUrl + "/run");
        this.token = token;
        this.timeout = Duration.ofSeconds(timeoutSeconds);
    }

    public RunnerResult run(String language, String code) {
        try {
            String payload = objectMapper.writeValueAsString(Map.of("language", language, "code", code));
            HttpRequest request = HttpRequest.newBuilder(runUri)
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header("X-Runner-Token", token)
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) throw new IllegalStateException("Runner HTTP " + response.statusCode());
            return objectMapper.readValue(response.body(), RunnerResult.class);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            log.warn("Code runner request was interrupted", exception);
            throw new ApiException(RUNNER_UNAVAILABLE, HttpStatus.BAD_GATEWAY, "代码运行服务不可用");
        } catch (Exception exception) {
            log.error("Code runner request failed: uri={}", runUri, exception);
            throw new ApiException(RUNNER_UNAVAILABLE, HttpStatus.BAD_GATEWAY, "代码运行服务不可用");
        }
    }

    public record RunnerResult(String stdout, String stderr, Integer exitCode, long durationMs,
                               boolean timedOut, boolean outputLimited) {
    }
}
