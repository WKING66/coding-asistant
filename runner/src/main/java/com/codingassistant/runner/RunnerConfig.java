package com.codingassistant.runner;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.TreeMap;

/**
 * 运行器本地配置。
 *
 * 覆盖顺序：内置默认值 &lt; classpath:runner.properties &lt; RUNNER_CONFIG 指向的外部文件 &lt; RUNNER_* 环境变量。
 * 令牌只从 RUNNER_TOKEN 环境变量读取，不写进任何配置文件。
 *
 * 执行限制和语言表以服务端配置中心为准（见 {@link ConfigSource}），这里的值只用于两种情况：
 * 没有配置服务端地址（独立运行），或者配置中心暂时不可达时兜底。
 *
 * 断网、只读根文件系统、丢弃 capabilities、非 root 用户、禁止提权这些隔离不变量
 * 固定在 {@link ContainerSpec}，既不在本地文件里，也不会从服务端接受。
 */
public final class RunnerConfig {

    public static final String TOKEN_ENV = "RUNNER_TOKEN";
    public static final String CONFIG_ENV = "RUNNER_CONFIG";

    private static final String CLASSPATH_RESOURCE = "/runner.properties";
    private static final String LANGUAGE_PREFIX = "language.";

    /** 环境变量到配置键的映射；只覆盖标量，语言表只由配置文件定义。 */
    private static final Map<String, String> ENV_KEYS = Map.ofEntries(
            Map.entry("server.port", "RUNNER_PORT"),
            Map.entry("server.maxRequestBytes", "RUNNER_MAX_REQUEST_BYTES"),
            Map.entry("server.baseUrl", "RUNNER_SERVER_BASE_URL"),
            Map.entry("config.refreshSeconds", "RUNNER_CONFIG_REFRESH_SECONDS"),
            Map.entry("config.retrySeconds", "RUNNER_CONFIG_RETRY_SECONDS"),
            Map.entry("config.maxRetries", "RUNNER_CONFIG_MAX_RETRIES"),
            Map.entry("config.silentSeconds", "RUNNER_CONFIG_SILENT_SECONDS"),
            Map.entry("cache.path", "RUNNER_CONFIG_CACHE"),
            Map.entry("limit.executionTimeoutSeconds", "RUNNER_EXECUTION_TIMEOUT_SECONDS"),
            Map.entry("limit.maxOutputBytes", "RUNNER_MAX_OUTPUT_BYTES"),
            Map.entry("limit.maxConcurrent", "RUNNER_MAX_CONCURRENT"),
            Map.entry("limit.cpuCores", "RUNNER_CPU_CORES"),
            Map.entry("limit.memoryMb", "RUNNER_MEMORY_MB"),
            Map.entry("limit.pids", "RUNNER_PIDS"),
            Map.entry("limit.tmpfsSizeMb", "RUNNER_TMPFS_SIZE_MB"),
            Map.entry("limit.runtime", "RUNNER_RUNTIME"),
            Map.entry("image.policy", "RUNNER_IMAGE_POLICY"));

    /** 单次执行的资源与时间上限。 */
    public record Limits(long executionTimeoutMillis, int maxOutputBytes, int maxConcurrent,
                         double cpuCores, long memoryMb, long pids, long tmpfsSizeMb, String runtime) {
    }

    /** 启动时如何处理缺失的执行镜像。 */
    public enum ImagePolicy {
        /** 不检查。 */
        NONE,
        /** 检查缺失并告警，但不阻断启动（默认，离线环境可用）。 */
        CHECK,
        /** 检查缺失并拉取。 */
        PULL
    }

    /**
     * 一次执行实际使用的配置。
     *
     * @param origin 配置来源：server（配置中心）或 local（本地文件兜底）
     */
    public record Snapshot(Limits limits, ImagePolicy imagePolicy,
                           Map<String, LanguageSpec> languages, String origin) {

        /** 按语言名或别名查找；未匹配返回空。 */
        public Optional<LanguageSpec> language(String requested) {
            if (requested == null) {
                return Optional.empty();
            }
            String alias = requested.trim().toLowerCase();
            if (alias.isEmpty()) {
                return Optional.empty();
            }
            return languages.values().stream().filter(spec -> spec.matches(alias)).findFirst();
        }

        /** 语言 id，按字母序（别名解析结果必须稳定）。 */
        public List<String> languageIds() {
            return List.copyOf(languages.keySet());
        }

        /** 去重后的执行镜像，供启动时检查或拉取。 */
        public List<String> images() {
            return languages.values().stream().map(LanguageSpec::image).distinct().toList();
        }

        /** 语言 id 到镜像的映射，用于判断配置变化后是否需要重新准备镜像。 */
        public Map<String, String> languageImages() {
            Map<String, String> result = new LinkedHashMap<>();
            languages.forEach((id, spec) -> result.put(id, spec.image()));
            return result;
        }
    }

    private final int port;
    private final String token;
    private final int maxRequestBytes;
    private final String serverBaseUrl;
    private final long refreshMillis;
    private final long retryMillis;
    private final int maxRetries;
    private final long silentMillis;
    private final String cacheFile;
    private final Limits limits;
    private final ImagePolicy imagePolicy;
    private final Map<String, LanguageSpec> languages;

    private RunnerConfig(int port, String token, int maxRequestBytes, String serverBaseUrl,
                         long refreshMillis, long retryMillis, int maxRetries, long silentMillis,
                         String cacheFile, Limits limits,
                         ImagePolicy imagePolicy, Map<String, LanguageSpec> languages) {
        this.port = port;
        this.token = token;
        this.maxRequestBytes = maxRequestBytes;
        this.serverBaseUrl = serverBaseUrl;
        this.refreshMillis = refreshMillis;
        this.retryMillis = retryMillis;
        this.maxRetries = maxRetries;
        this.silentMillis = silentMillis;
        this.cacheFile = cacheFile;
        this.limits = limits;
        this.imagePolicy = imagePolicy;
        this.languages = languages;
    }

    public static RunnerConfig load(Path externalFile, Map<String, String> env) {
        Properties properties = new Properties();
        properties.putAll(builtInDefaults());
        loadInto(properties, RunnerConfig.class.getResourceAsStream(CLASSPATH_RESOURCE), "classpath:runner.properties");
        if (externalFile != null && Files.isRegularFile(externalFile)) {
            try {
                loadInto(properties, Files.newInputStream(externalFile), externalFile.toString());
            } catch (IOException exception) {
                throw new IllegalStateException("无法读取配置文件 " + externalFile + ": " + exception.getMessage(), exception);
            }
        }
        applyEnv(properties, env);

        String token = env.getOrDefault(TOKEN_ENV, "").trim();
        if (token.isEmpty()) {
            throw new IllegalStateException(TOKEN_ENV + " 未设置：拒绝以无鉴权状态启动");
        }

        Limits limits = new Limits(
                intValue(properties, "limit.executionTimeoutSeconds", 1, 3600) * 1000L,
                intValue(properties, "limit.maxOutputBytes", 1024, 16_777_216),
                intValue(properties, "limit.maxConcurrent", 1, 64),
                doubleValue(properties, "limit.cpuCores", 0.01, 64),
                intValue(properties, "limit.memoryMb", 16, 65_536),
                intValue(properties, "limit.pids", 1, 4096),
                intValue(properties, "limit.tmpfsSizeMb", 1, 4096),
                properties.getProperty("limit.runtime", "").trim());

        return new RunnerConfig(
                intValue(properties, "server.port", 1, 65535),
                token,
                intValue(properties, "server.maxRequestBytes", 1024, Integer.MAX_VALUE),
                properties.getProperty("server.baseUrl", "").trim(),
                intValue(properties, "config.refreshSeconds", 1, 86_400) * 1000L,
                intValue(properties, "config.retrySeconds", 1, 86_400) * 1000L,
                intValue(properties, "config.maxRetries", 0, 100),
                intValue(properties, "config.silentSeconds", 1, 86_400) * 1000L,
                properties.getProperty("cache.path", "").trim(),
                limits,
                imagePolicy(properties.getProperty("image.policy", "check")),
                languages(properties));
    }

    public int port() {
        return port;
    }

    public String token() {
        return token;
    }

    public int maxRequestBytes() {
        return maxRequestBytes;
    }

    /** 配置中心地址；留空表示不拉取，只使用本地文件（独立运行或本地调试）。 */
    public String serverBaseUrl() {
        return serverBaseUrl;
    }

    public long refreshMillis() {
        return refreshMillis;
    }

    /** 拉取失败后的重试间隔。 */
    public long retryMillis() {
        return retryMillis;
    }

    /** 单次故障里最多重试几次；超过后进入静默期。 */
    public int maxRetries() {
        return maxRetries;
    }

    /** 重试用尽后每次尝试之间的间隔（静默期，不再重复告警）。 */
    public long silentMillis() {
        return silentMillis;
    }

    /** 配置缓存文件路径；为空表示不落盘（重启后回到本地文件里的配置）。 */
    public Path cachePath() {
        return cacheFile.isBlank() ? null : Path.of(cacheFile);
    }

    /** 本地文件定义的配置，作为兜底与独立运行模式下的生效配置。 */
    public Snapshot local() {
        return new Snapshot(limits, imagePolicy, languages, "local");
    }

    private static Properties builtInDefaults() {
        Properties defaults = new Properties();
        defaults.setProperty("server.port", "9130");
        defaults.setProperty("server.maxRequestBytes", "200000");
        defaults.setProperty("server.baseUrl", "");
        defaults.setProperty("config.refreshSeconds", "300");
        defaults.setProperty("config.retrySeconds", "10");
        defaults.setProperty("config.maxRetries", "3");
        defaults.setProperty("config.silentSeconds", "60");
        defaults.setProperty("cache.path", "");
        defaults.setProperty("limit.executionTimeoutSeconds", "12");
        defaults.setProperty("limit.maxOutputBytes", "1000000");
        defaults.setProperty("limit.maxConcurrent", "2");
        defaults.setProperty("limit.cpuCores", "0.5");
        defaults.setProperty("limit.memoryMb", "256");
        defaults.setProperty("limit.pids", "64");
        defaults.setProperty("limit.tmpfsSizeMb", "64");
        defaults.setProperty("limit.runtime", "");
        defaults.setProperty("image.policy", "check");
        return defaults;
    }

    private static void loadInto(Properties target, InputStream stream, String description) {
        if (stream == null) {
            return;
        }
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            target.load(reader);
        } catch (IOException exception) {
            throw new IllegalStateException("无法读取配置来源 " + description + ": " + exception.getMessage(), exception);
        }
    }

    private static void applyEnv(Properties properties, Map<String, String> env) {
        ENV_KEYS.forEach((key, envName) -> {
            String value = env.get(envName);
            if (value != null && !value.isBlank()) {
                properties.setProperty(key, value.trim());
            }
        });
    }

    private static Map<String, LanguageSpec> languages(Properties properties) {
        // Properties 的键顺序不确定，用 TreeMap 固定为字母序：别名的解析结果必须稳定。
        Map<String, Map<String, String>> grouped = new TreeMap<>();
        for (String name : properties.stringPropertyNames()) {
            if (!name.startsWith(LANGUAGE_PREFIX)) {
                continue;
            }
            String[] parts = name.split("\\.", 3);
            if (parts.length < 3) {
                continue;
            }
            grouped.computeIfAbsent(parts[1], id -> new LinkedHashMap<>()).put(parts[2], properties.getProperty(name));
        }

        Map<String, LanguageSpec> result = new LinkedHashMap<>();
        grouped.forEach((id, values) -> result.put(id, new LanguageSpec(
                id,
                required(values, id, "image"),
                values.getOrDefault("file", ""),
                aliases(values.get("aliases")),
                required(values, id, "command"))));
        if (result.isEmpty()) {
            throw new IllegalStateException("至少需要配置一种语言：缺少 language.<id>.* 配置项");
        }
        return result;
    }

    private static String required(Map<String, String> values, String id, String field) {
        String value = values.get(field);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("language." + id + "." + field + " 未配置");
        }
        return value.trim();
    }

    private static List<String> aliases(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(alias -> !alias.isEmpty())
                .map(String::toLowerCase)
                .toList();
    }

    private static ImagePolicy imagePolicy(String raw) {
        try {
            return ImagePolicy.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("image.policy 只能是 none / check / pull，当前值：" + raw);
        }
    }

    private static int intValue(Properties properties, String key, int min, int max) {
        String raw = properties.getProperty(key);
        int value;
        try {
            value = Integer.parseInt(raw.trim());
        } catch (RuntimeException exception) {
            throw new IllegalStateException(key + " 必须是整数，当前值：" + raw);
        }
        if (value < min || value > max) {
            throw new IllegalStateException(key + " 超出允许范围 [" + min + ", " + max + "]，当前值：" + value);
        }
        return value;
    }

    private static double doubleValue(Properties properties, String key, double min, double max) {
        String raw = properties.getProperty(key);
        double value;
        try {
            value = Double.parseDouble(raw.trim());
        } catch (RuntimeException exception) {
            throw new IllegalStateException(key + " 必须是数字，当前值：" + raw);
        }
        if (value < min || value > max) {
            throw new IllegalStateException(key + " 超出允许范围 [" + min + ", " + max + "]，当前值：" + value);
        }
        return value;
    }
}
