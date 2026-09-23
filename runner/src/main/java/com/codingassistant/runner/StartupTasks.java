package com.codingassistant.runner;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 启动后的日志与镜像准备。
 *
 * 镜像准备只按本地配置文件里的语言表做一次，任何失败只告警、不阻断启动：
 * 代码运行是次要功能，不应该让整个部署起不来，离线环境也应当能正常启动。
 */
@Component
public class StartupTasks {

    private static final Logger log = LoggerFactory.getLogger(StartupTasks.class);

    private final RunnerSettings settings;
    private final ConfigSource configSource;
    private final DockerExecutor executor;

    public StartupTasks(RunnerSettings settings, ConfigSource configSource, DockerExecutor executor) {
        this.settings = settings;
        this.configSource = configSource;
        this.executor = executor;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        log.info("代码运行器已启动：本地语言={} 运行配置来源={} 刷新周期={}s 缓存={}",
                settings.local().languageIds(),
                configSource.endpointDescription(),
                settings.refreshMillis() / 1000,
                configSource.cacheEnabled() ? settings.cachePath() : "未启用");
        if (!configSource.remoteEnabled()) {
            log.warn("未配置 server.baseUrl：执行限制与语言表只使用 runner.properties，不会从管理端生效。");
        }
        log.info("健康检查会返回当前生效配置：GET /health");
        executor.prepareImages(settings.local());
    }
}