package com.codingassistant.runner;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

/**
 * 把 runner.properties 作为属性源加载。
 *
 * 优先级：环境变量、命令行参数 &gt; 外部文件（docker-compose 挂载并可编辑的那份，路径可用 RUNNER_CONFIG 覆盖）
 * &gt; jar 内副本。这里刻意用 BeanFactoryPostProcessor 显式加载，而不是 @PropertySource：在本项目的组合里
 * @PropertySource 读不到这份文件，启动校验会直接报"缺少语言表"。显式加载位置确定、可读可写、也便于排查。
 */
@Configuration
public class RunnerPropertiesConfig {

    private static final Logger log = LoggerFactory.getLogger(RunnerPropertiesConfig.class);
    private static final String BUNDLED = "/runner.properties";

    @Bean
    static BeanFactoryPostProcessor runnerProperties(Environment environment) {
        return beanFactory -> {
            if (!(environment instanceof ConfigurableEnvironment configurable)) {
                return;
            }
            Properties properties = new Properties();
            loadBundled(properties);
            Path external = externalFile(environment);
            boolean externalLoaded = loadExternal(properties, external);

            Map<String, Object> values = new LinkedHashMap<>();
            properties.forEach((key, value) -> values.put(String.valueOf(key), value));
            // 放在最后：环境变量与命令行参数优先于配置文件，与历史行为一致。
            configurable.getPropertySources().addLast(new MapPropertySource("runner-properties", values));
            log.info("已加载运行器配置：来源={}，共 {} 项",
                    externalLoaded ? external.toString() : "jar 内 runner.properties", values.size());
        };
    }

    private static void loadBundled(Properties target) {
        try (InputStream stream = RunnerPropertiesConfig.class.getResourceAsStream(BUNDLED)) {
            if (stream != null) {
                target.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
            }
        } catch (IOException exception) {
            throw new IllegalStateException("无法读取 jar 内的 runner.properties：" + exception.getMessage(), exception);
        }
    }

    private static boolean loadExternal(Properties target, Path external) {
        if (!Files.isRegularFile(external)) {
            return false;
        }
        try (Reader reader = Files.newBufferedReader(external, StandardCharsets.UTF_8)) {
            target.load(reader);
            return true;
        } catch (IOException exception) {
            throw new IllegalStateException("无法读取配置文件 " + external + "：" + exception.getMessage(), exception);
        }
    }

    private static Path externalFile(Environment environment) {
        String configured = environment.getProperty("RUNNER_CONFIG", "runner.properties");
        return Path.of(configured.trim());
    }
}