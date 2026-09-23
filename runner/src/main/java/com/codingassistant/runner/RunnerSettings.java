package com.codingassistant.runner;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 运行器配置（Spring 绑定）。
 *
 * 键统一带 runner 前缀，例如 runner.limit.executionTimeoutSeconds、runner.language.python.image。
 * 前缀不是风格问题：{@code @ConfigurationProperties} 绑定根命名空间时会扫整个 Environment，
 * Linux 容器里的标准 locale 变量 LANGUAGE=en_US:en 会被当成 language.<id>.* 去绑定，直接导致启动失败。
 * 同理拉取节奏的组名用 poll 而不是 config，避免和既有的 RUNNER_CONFIG（配置文件路径）互相干扰。
 *
 * 令牌例外：只从环境变量 RUNNER_TOKEN 注入，不进入任何配置文件。
 * 环境变量名（RUNNER_*）与历史版本完全一致，由 {@link LegacyEnvConfig} 映射到这些键。
 *
 * 断网、只读根文件系统、丢弃 capabilities、非 root 用户、禁止提权这些隔离不变量
 * 固定在 {@link ContainerSpec}，既不在配置里，也不会从服务端接受。
 */
@Component
@ConfigurationProperties("runner")
public class RunnerSettings {

    private final Server server = new Server();
    private final Limit limit = new Limit();
    private final Image image = new Image();
    private final Poll poll = new Poll();
    private final Cache cache = new Cache();
    private final Map<String, Language> language = new LinkedHashMap<>();

    @Getter
    @Setter
    public static class Server {
        /** 配置中心地址；留空表示不拉取，只使用本地文件。 */
        private String baseUrl = "";
        private int maxRequestBytes = 200_000;
    }

    @Getter
    @Setter
    public static class Limit {
        private long executionTimeoutSeconds = 12;
        private int maxOutputBytes = 1_000_000;
        private int maxConcurrent = 2;
        private double cpuCores = 0.5;
        private long memoryMb = 256;
        private long pids = 64;
        private long tmpfsSizeMb = 64;
        /** 留空使用默认运行时；填 runsc 即切换到 gVisor。 */
        private String runtime = "";
    }

    @Getter
    @Setter
    public static class Image {
        /** none / check / pull。 */
        private String policy = "check";
    }

    /** 从配置中心拉取的节奏与失败处理。 */
    @Getter
    @Setter
    public static class Poll {
        private long refreshSeconds = 300;
        private long retrySeconds = 10;
        private int maxRetries = 3;
        private long silentSeconds = 60;
    }

    @Getter
    @Setter
    public static class Cache {
        /** 配置缓存文件；留空表示不落盘。 */
        private String path = "";
    }

    @Getter
    @Setter
    public static class Language {
        private String image;
        private String file = "";
        private String command;
        private List<String> aliases = new java.util.ArrayList<>();
    }

    /** 单次执行的资源与时间上限（运行期使用毫秒）。 */
    public record Limits(long executionTimeoutMillis, int maxOutputBytes, int maxConcurrent,
                         double cpuCores, long memoryMb, long pids, long tmpfsSizeMb, String runtime) {
    }

    /** 启动时如何处理缺失的执行镜像。 */
    public enum ImagePolicy {
        NONE,
        CHECK,
        PULL
    }

    /**
     * 一次执行实际使用的配置。
     *
     * @param origin 配置来源：server（配置中心）/ cache（本地缓存）/ local（配置文件兜底）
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

    public Server getServer() {
        return server;
    }

    public Limit getLimit() {
        return limit;
    }

    public Image getImage() {
        return image;
    }

    public Poll getPoll() {
        return poll;
    }

    public Cache getCache() {
        return cache;
    }

    public Map<String, Language> getLanguage() {
        return language;
    }

    /** 启动即校验，缺少语言表或取值非法时直接拒绝启动，而不是等第一个请求。 */
    @PostConstruct
    public void validate() {
        limits();
        imagePolicy();
        if (languages().isEmpty()) {
            throw new IllegalStateException("至少需要配置一种语言：缺少 runner.language.<id>.* 配置项");
        }
        if (server.maxRequestBytes < 1024) {
            throw new IllegalStateException("runner.server.maxRequestBytes 不能小于 1024");
        }
    }

    public int maxRequestBytes() {
        return server.maxRequestBytes;
    }

    public String serverBaseUrl() {
        return server.baseUrl == null ? "" : server.baseUrl.trim();
    }

    public long refreshMillis() {
        return seconds(poll.refreshSeconds, 1, 86_400, "runner.poll.refreshSeconds") * 1000L;
    }

    public long retryMillis() {
        return seconds(poll.retrySeconds, 1, 86_400, "runner.poll.retrySeconds") * 1000L;
    }

    public long silentMillis() {
        return seconds(poll.silentSeconds, 1, 86_400, "runner.poll.silentSeconds") * 1000L;
    }

    public int maxRetries() {
        if (poll.maxRetries < 0 || poll.maxRetries > 100) {
            throw new IllegalStateException("runner.poll.maxRetries 超出允许范围 [0, 100]，当前值：" + poll.maxRetries);
        }
        return poll.maxRetries;
    }

    /** 配置缓存文件路径；为空表示不落盘（重启后回到本地文件里的配置）。 */
    public Path cachePath() {
        return cache.path == null || cache.path.isBlank() ? null : Path.of(cache.path.trim());
    }

    public Limits limits() {
        return new Limits(
                seconds(limit.executionTimeoutSeconds, 1, 3600, "runner.limit.executionTimeoutSeconds") * 1000L,
                range(limit.maxOutputBytes, 1024, 16_777_216, "runner.limit.maxOutputBytes"),
                range(limit.maxConcurrent, 1, 64, "runner.limit.maxConcurrent"),
                decimal(limit.cpuCores, 0.01, 64, "runner.limit.cpuCores"),
                range((int) limit.memoryMb, 16, 65_536, "runner.limit.memoryMb"),
                range((int) limit.pids, 1, 4096, "runner.limit.pids"),
                range((int) limit.tmpfsSizeMb, 1, 4096, "runner.limit.tmpfsSizeMb"),
                limit.runtime == null ? "" : limit.runtime.trim());
    }

    public ImagePolicy imagePolicy() {
        String raw = image.policy == null ? "" : image.policy.trim().toUpperCase();
        try {
            return ImagePolicy.valueOf(raw);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("runner.image.policy 只能是 none / check / pull，当前值：" + image.policy);
        }
    }

    /** 语言表，按 id 字母序（Map 遍历顺序不稳定，排序后别名解析结果才确定）。 */
    public Map<String, LanguageSpec> languages() {
        Map<String, LanguageSpec> result = new java.util.TreeMap<>();
        language.forEach((id, entry) -> {
            if (entry.image == null || entry.image.isBlank()) {
                throw new IllegalStateException("runner.language." + id + ".image 未配置");
            }
            if (entry.command == null || entry.command.isBlank()) {
                throw new IllegalStateException("runner.language." + id + ".command 未配置");
            }
            List<String> aliases = entry.aliases == null ? List.of() : entry.aliases.stream()
                    .flatMap(alias -> Arrays.stream(alias.split(",")))
                    .map(String::trim)
                    .filter(alias -> !alias.isEmpty())
                    .map(String::toLowerCase)
                    .toList();
            // 文件名的路径成分等规则由 LanguageSpec 自己在构造时校验。
            result.put(id, new LanguageSpec(id, entry.image.trim(),
                    entry.file == null ? "" : entry.file.trim(), aliases, entry.command.trim()));
        });
        return result;
    }

    /** 本地配置文件的快照，作为兜底与独立运行模式下的生效配置。 */
    public Snapshot local() {
        return new Snapshot(limits(), imagePolicy(), languages(), "local");
    }

    private static long seconds(long value, long min, long max, String name) {
        if (value < min || value > max) {
            throw new IllegalStateException(name + " 超出允许范围 [" + min + ", " + max + "]，当前值：" + value);
        }
        return value;
    }

    private static int range(int value, int min, int max, String name) {
        if (value < min || value > max) {
            throw new IllegalStateException(name + " 超出允许范围 [" + min + ", " + max + "]，当前值：" + value);
        }
        return value;
    }

    private static double decimal(double value, double min, double max, String name) {
        if (value < min || value > max) {
            throw new IllegalStateException(name + " 超出允许范围 [" + min + ", " + max + "]，当前值：" + value);
        }
        return value;
    }
}