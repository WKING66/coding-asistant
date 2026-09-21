package com.codingassistant.runner;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.core.DefaultDockerClientConfig;
import com.github.dockerjava.core.DockerClientConfig;
import com.github.dockerjava.core.DockerClientImpl;
import com.github.dockerjava.transport.DockerHttpClient;
import com.github.dockerjava.zerodep.ZerodepDockerHttpClient;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * 运行器入口：加载本地配置、连 Docker、起一个极简 HTTP 服务。
 *
 * 故意不使用 Spring：这个进程会拿到 Docker 守护进程的访问权，运行的东西越少越好。
 */
public final class RunnerApplication {

    private static final Logger log = LoggerFactory.getLogger(RunnerApplication.class);

    private RunnerApplication() {
    }

    public static void main(String[] args) throws Exception {
        RunnerConfig config = RunnerConfig.load(configPath(System.getenv()), System.getenv());
        DockerExecutor executor = new DockerExecutor(dockerClient(config));
        ConfigSource configSource = new ConfigSource(config, executor::prepareImages);
        // 启动时先按本地文件检查镜像：容器启动顺序里 server 可能还没就绪，不能依赖配置中心。
        executor.prepareImages(config.local());

        HttpServer server = HttpServer.create(new InetSocketAddress(config.port()), 0);
        server.createContext("/", new RunnerHttpHandler(config, configSource, executor));
        // 真正的并发上限由当前配置的 maxConcurrent 控制，这里按请求起线程即可。
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();

        log.info("代码运行器已启动：port={} 本地语言={} 运行配置来源={} 刷新周期={}s",
                config.port(),
                config.local().languageIds(),
                configSource.endpointDescription(),
                config.refreshMillis() / 1000);
        if (!configSource.remoteEnabled()) {
            log.warn("未配置 server.baseUrl：执行限制与语言表只使用 runner.properties，不会从管理端生效。");
        } else if (configSource.cacheEnabled()) {
            log.info("运行配置缓存已启用：{}（重启后先加载上一次生效的配置）", config.cachePath());
        }

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop(1);
            executor.close();
        }, "runner-shutdown"));
    }

    /** RUNNER_CONFIG 指向的外部配置文件；未设置时只使用打进 jar 的那份。 */
    static Path configPath(Map<String, String> env) {
        String value = env.getOrDefault(RunnerConfig.CONFIG_ENV, "").trim();
        return value.isEmpty() ? null : Path.of(value);
    }

    /**
     * Docker 连接默认读 DOCKER_HOST（unix:///var/run/docker.sock、tcp://host:port、npipe://...）。
     * 零依赖传输层同时支持 Linux unix socket 与 Windows 命名管道。
     */
    private static DockerClient dockerClient(RunnerConfig config) {
        DockerClientConfig clientConfig = DefaultDockerClientConfig.createDefaultConfigBuilder().build();
        // 等待容器和跟随日志都是长连接，响应超时要留足余量：取本地配置里的最长可能值。
        Duration responseTimeout = Duration.ofMillis(config.local().limits().executionTimeoutMillis() + 60_000);
        DockerHttpClient httpClient = new ZerodepDockerHttpClient.Builder()
                .dockerHost(clientConfig.getDockerHost())
                .sslConfig(clientConfig.getSSLConfig())
                .maxConnections(8)
                .connectionTimeout(Duration.ofSeconds(5))
                .responseTimeout(responseTimeout)
                .build();
        return DockerClientImpl.getInstance(clientConfig, httpClient);
    }
}
