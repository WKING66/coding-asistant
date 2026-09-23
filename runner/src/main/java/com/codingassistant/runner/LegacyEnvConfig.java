package com.codingassistant.runner;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 把历史环境变量名映射成 Spring 属性名。
 *
 * 运行器的环境变量叫 RUNNER_EXECUTION_TIMEOUT_SECONDS 这类名字，而成对的属性是
 * limit.executionTimeoutSeconds，Spring 的宽松绑定无法自动对应。这里集中做一次映射，
 * 好处是 docker-compose、.env.example 与文档里的变量名都不用改，升级对部署零影响。
 *
 * 用 BeanFactoryPostProcessor 而不是 EnvironmentPostProcessor：前者在 @ConfigurationProperties
 * 绑定之前执行，且不需要额外的注册文件。
 */
@Configuration
public class LegacyEnvConfig {

    /** 环境变量名 → Spring 属性名。 */
    private static final Map<String, String> LEGACY_ENV = Map.ofEntries(
            Map.entry("RUNNER_PORT", "server.port"),
            Map.entry("RUNNER_MAX_REQUEST_BYTES", "runner.server.maxRequestBytes"),
            Map.entry("RUNNER_SERVER_BASE_URL", "runner.server.baseUrl"),
            Map.entry("RUNNER_CONFIG_CACHE", "runner.cache.path"),
            Map.entry("RUNNER_CONFIG_REFRESH_SECONDS", "runner.poll.refreshSeconds"),
            Map.entry("RUNNER_CONFIG_RETRY_SECONDS", "runner.poll.retrySeconds"),
            Map.entry("RUNNER_CONFIG_MAX_RETRIES", "runner.poll.maxRetries"),
            Map.entry("RUNNER_CONFIG_SILENT_SECONDS", "runner.poll.silentSeconds"),
            Map.entry("RUNNER_EXECUTION_TIMEOUT_SECONDS", "runner.limit.executionTimeoutSeconds"),
            Map.entry("RUNNER_MAX_OUTPUT_BYTES", "runner.limit.maxOutputBytes"),
            Map.entry("RUNNER_MAX_CONCURRENT", "runner.limit.maxConcurrent"),
            Map.entry("RUNNER_CPU_CORES", "runner.limit.cpuCores"),
            Map.entry("RUNNER_MEMORY_MB", "runner.limit.memoryMb"),
            Map.entry("RUNNER_PIDS", "runner.limit.pids"),
            Map.entry("RUNNER_TMPFS_SIZE_MB", "runner.limit.tmpfsSizeMb"),
            Map.entry("RUNNER_RUNTIME", "runner.limit.runtime"),
            Map.entry("RUNNER_IMAGE_POLICY", "runner.image.policy"));

    @Bean
    static BeanFactoryPostProcessor legacyRunnerEnvironment(Environment environment) {
        return beanFactory -> {
            if (!(environment instanceof ConfigurableEnvironment configurable)) {
                return;
            }
            Map<String, Object> overrides = new LinkedHashMap<>();
            LEGACY_ENV.forEach((envName, property) -> {
                String value = environment.getProperty(envName);
                if (value != null && !value.isBlank()) {
                    overrides.put(property, value.trim());
                }
            });
            if (!overrides.isEmpty()) {
                // 放在最前面：环境变量优先级高于配置文件，与历史行为一致。
                configurable.getPropertySources().addFirst(new MapPropertySource("legacy-runner-env", overrides));
            }
        };
    }
}