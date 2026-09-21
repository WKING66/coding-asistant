package com.codingassistant.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.codingassistant.common.ApiException;
import com.codingassistant.entity.SystemConfig;
import com.codingassistant.mapper.SystemConfigMapper;
import com.codingassistant.service.RunnerConfigService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import static com.codingassistant.common.BusinessConstants.ErrorCode.RUNNER_CONFIG_INVALID;

/**
 * 运行配置存放在 system_config 的单个键里（整份配置一个 JSON），
 * 这样新增配置项不需要改表结构，管理端和运行器共用同一份 JSON 契约。
 */
@Slf4j
@Service
public class RunnerConfigServiceImpl implements RunnerConfigService {

    /** system_config 中的配置键。 */
    static final String CONFIG_KEY = "runner.execution";

    private static final Pattern LANGUAGE_ID = Pattern.compile("[a-z][a-z0-9_-]*");
    private static final Set<String> IMAGE_POLICIES = Set.of("none", "check", "pull");

    private final SystemConfigMapper configMapper;

    /**
     * 直接用 new 而不是注入：本项目依赖的是 spring-boot-starter-webmvc，它不再传递 spring-boot-starter-json，
     * 容器里没有 ObjectMapper bean（CodeRunnerClient 也是同样处理）。ObjectMapper 读写线程安全，可以共享。
     */
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    public RunnerConfigServiceImpl(SystemConfigMapper configMapper) {
        this.configMapper = configMapper;
    }

    @Override
    public ConfigView view() {
        SystemConfig row = configMapper.selectById(CONFIG_KEY);
        ExecutionConfig parsed = row == null ? null : parse(row.getConfigValue());
        return new ConfigView(
                parsed == null ? defaults() : parsed,
                parsed != null,
                row == null ? null : row.getUpdatedAt());
    }

    @Override
    public ExecutionConfig read() {
        SystemConfig row = configMapper.selectById(CONFIG_KEY);
        ExecutionConfig parsed = row == null ? null : parse(row.getConfigValue());
        if (parsed == null) {
            // 没有保存过（或库里内容损坏）时下发默认配置。修订号取当前时间，
            // 保证这份“默认配置”能覆盖运行器里缓存的旧配置，而不是被当成旧版本丢弃。
            return withRevision(defaults(), System.currentTimeMillis());
        }
        // 老版本保存的 JSON 里没有修订号，此时用数据库更新时间补一个。
        return parsed.revision() == null ? withRevision(parsed, revisionOf(row)) : parsed;
    }

    private static ExecutionConfig withRevision(ExecutionConfig config, long revision) {
        return new ExecutionConfig(config.limits(), config.imagePolicy(), config.languages(), revision);
    }

    /** 兼容没有修订号的旧记录：用更新时间代替。 */
    private static long revisionOf(SystemConfig row) {
        return row.getUpdatedAt() == null
                ? System.currentTimeMillis()
                : row.getUpdatedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ConfigView save(ExecutionConfig input) {
        ExecutionConfig normalized = validate(input);
        ExecutionConfig current = read();
        // 单调递增：即使服务器时钟回拨，新配置的修订号也一定大于当前生效值，运行器不会把它当旧版本丢弃。
        long revision = Math.max(System.currentTimeMillis(),
                current.revision() == null ? 0L : current.revision() + 1);
        String json = serialize(new ExecutionConfig(
                normalized.limits(), normalized.imagePolicy(), normalized.languages(), revision));
        SystemConfig row = new SystemConfig();
        row.setConfigKey(CONFIG_KEY);
        row.setConfigValue(json);
        row.setEncrypted(false);
        row.setUpdatedBy(StpUtil.getLoginIdAsLong());
        if (configMapper.selectById(CONFIG_KEY) == null) {
            configMapper.insert(row);
        } else {
            configMapper.updateById(row);
        }
        return view();
    }

    /**
     * 与运行器同样的规则在这里先挡一遍：保存时就报错，比等运行器拒绝整份配置再回退要好。
     */
    private ExecutionConfig validate(ExecutionConfig input) {
        if (input == null || input.limits() == null) {
            throw invalid("缺少执行限制");
        }
        Limits limits = input.limits();
        if (limits.executionTimeoutSeconds() == null || limits.executionTimeoutSeconds() < 1
                || limits.executionTimeoutSeconds() > 3600) {
            throw invalid("单次执行超时必须介于 1 到 3600 秒");
        }
        if (limits.maxOutputBytes() == null || limits.maxOutputBytes() < 1024
                || limits.maxOutputBytes() > 16_777_216) {
            throw invalid("输出上限必须介于 1024 字节到 16 MB");
        }
        if (limits.maxConcurrent() == null || limits.maxConcurrent() < 1 || limits.maxConcurrent() > 64) {
            throw invalid("并发上限必须介于 1 到 64");
        }
        if (limits.cpuCores() == null || limits.cpuCores() < 0.01 || limits.cpuCores() > 64) {
            throw invalid("CPU 核数必须介于 0.01 到 64");
        }
        if (limits.memoryMb() == null || limits.memoryMb() < 16 || limits.memoryMb() > 65_536) {
            throw invalid("内存上限必须介于 16 MB 到 64 GB");
        }
        if (limits.pids() == null || limits.pids() < 1 || limits.pids() > 4096) {
            throw invalid("进程数上限必须介于 1 到 4096");
        }
        if (limits.tmpfsSizeMb() == null || limits.tmpfsSizeMb() < 1 || limits.tmpfsSizeMb() > 4096) {
            throw invalid("临时目录容量必须介于 1 MB 到 4 GB");
        }

        String policy = input.imagePolicy() == null ? "" : input.imagePolicy().trim().toLowerCase();
        if (!IMAGE_POLICIES.contains(policy)) {
            throw invalid("镜像策略只能是 none、check 或 pull");
        }

        List<Language> languages = input.languages();
        if (languages == null || languages.isEmpty()) {
            throw invalid("至少需要配置一种语言");
        }
        if (languages.size() > 20) {
            throw invalid("语言数量不能超过 20 种");
        }

        Set<String> names = new HashSet<>();
        List<Language> normalized = new ArrayList<>(languages.size());
        for (Language language : languages) {
            if (language == null || language.id() == null || language.image() == null || language.command() == null) {
                throw invalid("语言的 id、镜像和命令都不能为空");
            }
            String id = language.id().trim().toLowerCase();
            if (!LANGUAGE_ID.matcher(id).matches()) {
                throw invalid("语言名只能用小写字母、数字、下划线和短横线：" + language.id());
            }
            String image = language.image().trim();
            if (image.isEmpty() || image.chars().anyMatch(Character::isWhitespace)) {
                throw invalid("镜像名不能为空或包含空白：" + language.image());
            }
            String command = language.command().trim();
            String file = language.file() == null ? "" : language.file().trim();
            if (!file.isEmpty()) {
                if (file.contains("/") || file.contains("\\") || file.contains("..")) {
                    throw invalid("源码文件名只能是文件名，不能包含路径：" + file);
                }
                if (file.contains("{mainClass}")) {
                    throw invalid("源码文件名只能用 {className}（简单类名），不能用 {mainClass}：" + file);
                }
            } else if (command.contains("{source}") || command.contains("{file}")) {
                throw invalid("语言 " + id + " 的命令用到 {source} 或 {file}，必须同时配置文件名");
            }

            List<String> aliases = new ArrayList<>();
            for (String alias : language.aliases() == null ? List.<String>of() : language.aliases()) {
                String normalizedAlias = alias == null ? "" : alias.trim().toLowerCase();
                if (!LANGUAGE_ID.matcher(normalizedAlias).matches()) {
                    throw invalid("别名只能用小写字母、数字、下划线和短横线：" + alias);
                }
                aliases.add(normalizedAlias);
            }

            List<String> claimed = new ArrayList<>();
            claimed.add(id);
            claimed.addAll(aliases);
            for (String name : claimed) {
                if (!names.add(name)) {
                    throw invalid("语言名或别名重复：" + name);
                }
            }
            normalized.add(new Language(id, image, file, command, aliases));
        }

        // 运行时会由部署者按需切换到 runsc（gVisor），这里只做去空白处理。
        Limits normalizedLimits = new Limits(
                limits.executionTimeoutSeconds(),
                limits.maxOutputBytes(),
                limits.maxConcurrent(),
                limits.cpuCores(),
                limits.memoryMb(),
                limits.pids(),
                limits.tmpfsSizeMb(),
                limits.runtime() == null ? "" : limits.runtime().trim());
        return new ExecutionConfig(normalizedLimits, policy, normalized, input.revision());
    }

    private ExecutionConfig parse(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return OBJECT_MAPPER.readValue(json, ExecutionConfig.class);
        } catch (JsonProcessingException exception) {
            // 数据库里的内容不可解析时回退到默认值，管理端仍能打开页面并重新保存。
            log.warn("system_config[{}] 内容无法解析，回退默认配置", CONFIG_KEY, exception);
            return null;
        }
    }

    private String serialize(ExecutionConfig config) {
        try {
            return OBJECT_MAPPER.writeValueAsString(config);
        } catch (JsonProcessingException exception) {
            throw new ApiException(RUNNER_CONFIG_INVALID, HttpStatus.INTERNAL_SERVER_ERROR, "运行配置无法序列化");
        }
    }

    private static ApiException invalid(String message) {
        return new ApiException(RUNNER_CONFIG_INVALID, HttpStatus.BAD_REQUEST, message);
    }

    /** 默认值与 runner/runner.properties 保持一致；数据库里没有记录时使用。 */
    private static ExecutionConfig defaults() {
        return new ExecutionConfig(
                new Limits(12L, 1_000_000, 2, 0.5, 256L, 64L, 64L, ""),
                "check",
                List.of(
                        new Language("javascript", "node:22-alpine", "",
                                "printf %s \"$RUNNER_SOURCE\" | node -", List.of("js", "node")),
                        new Language("java", "eclipse-temurin:21-jdk-alpine", "{className}.java",
                                "printf %s \"$RUNNER_SOURCE\" > {source}"
                                        + " && javac -encoding UTF-8 -d {workDir} {source} && java -cp {workDir} {mainClass}",
                                List.of()),
                        new Language("python", "python:3.13-alpine", "",
                                "printf %s \"$RUNNER_SOURCE\" | python -", List.of("py"))),
                null);
    }
}
