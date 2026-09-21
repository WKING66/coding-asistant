package com.codingassistant.config;

import com.codingassistant.service.RunnerConfigService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 把运行配置推送给代码运行器（推拉模型的推送半边）。
 * 推送是尽力而为的：失败只记一条告警，不阻断保存，因为运行器还会按刷新周期自己拉取，
 * 最终一致由拉取保证，推送只负责把生效时间从"一个刷新周期"缩短到"立即"。
 * 触发时机：服务启动完成后（补上 compose 启动顺序造成的空窗）、以及每次管理端保存配置后。
 */
@Slf4j
@Component
public class RunnerConfigPusher {

    private final RunnerConfigService service;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();
    private final URI endpoint;
    private final String token;

    /**
     * 直接用 new 而不是注入：本项目依赖 spring-boot-starter-webmvc，不带 spring-boot-starter-json，
     * 容器里没有 ObjectMapper bean（CodeRunnerClient 也是同样处理）。ObjectMapper 线程安全，可以共享。
     */
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    public RunnerConfigPusher(RunnerConfigService service,
                              @Value("${app.runner.base-url}") String baseUrl,
                              @Value("${app.runner.token}") String token) {
        this.service = service;
        this.token = token;
        this.endpoint = URI.create(stripTrailingSlash(baseUrl) + "/config");
    }

    /** 服务启动完成后推送一次：运行器通常先于本服务启动，此时它还拿着本地兜底配置。 */
    @EventListener(ApplicationReadyEvent.class)
    public void pushOnStartup() {
        push();
    }

    /** 推送当前生效配置，返回是否成功送达。 */
    public boolean push() {
        String body;
        Long revision;
        try {
            RunnerConfigService.ExecutionConfig config = service.read();
            revision = config.revision();
            body = OBJECT_MAPPER.writeValueAsString(config);
        } catch (JsonProcessingException exception) {
            log.warn("运行配置无法序列化，推送跳过：{}", exception.getMessage());
            return false;
        }

        try {
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(Duration.ofSeconds(3))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("X-Runner-Token", token)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new IllegalStateException("HTTP " + response.statusCode() + "：" + response.body());
            }
            log.info("已推送运行配置到代码运行器：revision={}", revision);
            return true;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception exception) {
            log.warn("推送运行配置失败，运行器会在刷新周期内自行拉取：{}", exception.getMessage());
            return false;
        }
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
