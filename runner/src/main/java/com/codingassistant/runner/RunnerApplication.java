package com.codingassistant.runner;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.core.DefaultDockerClientConfig;
import com.github.dockerjava.core.DockerClientConfig;
import com.github.dockerjava.core.DockerClientImpl;
import com.github.dockerjava.transport.DockerHttpClient;
import com.github.dockerjava.zerodep.ZerodepDockerHttpClient;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Duration;
import java.util.function.Consumer;

/**
 * 运行器入口（Spring Boot）。
 *
 * 三个对外接口、配置键和环境变量名都与历史版本保持一致，所以服务端客户端、docker-compose
 * 和文档都不需要跟着改：{@code GET /health}、{@code POST /config}、{@code POST /run}。
 */
@SpringBootApplication
@EnableScheduling
public class RunnerApplication {

    public static void main(String[] args) {
        SpringApplication.run(RunnerApplication.class, args);
    }

    /**
     * 显式提供 ObjectMapper：本项目依赖 spring-boot-starter-webmvc，它不再传递 JSON 自动配置，
     * 后端也曾因此漏掉过 ObjectMapper bean，这里不依赖自动配置。
     */
    @Bean
    public ObjectMapper objectMapper() {
        // 配置中心下发的内容允许带未来新增字段，不能因为未知字段就整包拒绝。
        return new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    /**
     * 语言表或镜像变化时的回调：让执行器重新检查镜像。
     * 独立成 bean 之后，配置来源（ConfigSource）就不必依赖 Docker 执行器。
     */
    @Bean
    public Consumer<RunnerSettings.Snapshot> onLanguagesChanged(DockerExecutor executor) {
        return executor::prepareImages;
    }

    /**
     * Docker 连接默认读 DOCKER_HOST（unix:///var/run/docker.sock、tcp://host:port、npipe://...）。
     * 零依赖传输层同时支持 Linux unix socket 与 Windows 命名管道。
     *
     * 响应超时用固定的大值：执行上限现在是每次请求从配置中心取的，构造时无法据此推算。
     */
    @Bean(destroyMethod = "close")
    public DockerClient dockerClient() {
        DockerClientConfig config = DefaultDockerClientConfig.createDefaultConfigBuilder().build();
        DockerHttpClient httpClient = new ZerodepDockerHttpClient.Builder()
                .dockerHost(config.getDockerHost())
                .sslConfig(config.getSSLConfig())
                .maxConnections(8)
                .connectionTimeout(Duration.ofSeconds(5))
                .responseTimeout(Duration.ofMinutes(5))
                .build();
        return DockerClientImpl.getInstance(config, httpClient);
    }
}