package com.codingassistant.runner;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * 运行配置的来源，推拉模型：
 *
 * <ul>
 *   <li>推送：服务端启动完成后、以及每次保存配置后，会主动 POST 配置过来，立即生效；</li>
 *   <li>落盘：每次应用成功都把配置写进缓存文件，重启后先加载它，避免退回本地文件里的旧限制；</li>
 *   <li>拉取：按刷新周期自己拉一次，作为推送丢失时的兜底，保证最终一致。</li>
 * </ul>
 *
 * 收到的内容是"不可信输入"，所有字段在这里做范围校验，任何一项非法就整包丢弃。
 * 修订号（revision）由服务端单调生成：比本地旧的推送或拉取一律忽略，避免乱序把新配置改回旧值。
 */
@Component
public class ConfigSource {

    private static final Logger log = LoggerFactory.getLogger(ConfigSource.class);
    private static final Pattern LANGUAGE_ID = Pattern.compile("[a-z][a-z0-9_-]*");
    private static final Set<String> IMAGE_POLICIES = Set.of("none", "check", "pull");
    private static final String CACHE_ORIGIN = "cache";

    private final RunnerSettings settings;
    private final String token;
    private final ObjectMapper mapper;
    private final Consumer<RunnerSettings.Snapshot> onLanguagesChanged;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();
    private final URI endpoint;
    private final Path cachePath;

    private volatile RunnerSettings.Snapshot current;
    private volatile long revision;
    private volatile long nextRefreshAt;
    private volatile int consecutiveFailures;
    private volatile boolean silent;
    private final AtomicBoolean warnedAboutCache = new AtomicBoolean();

    public ConfigSource(RunnerSettings settings,
                        @Value("${RUNNER_TOKEN:}") String token,
                        ObjectMapper mapper,
                        Consumer<RunnerSettings.Snapshot> onLanguagesChanged) {
        if (token == null || token.isBlank()) {
            throw new IllegalStateException("RUNNER_TOKEN 未设置：拒绝以无鉴权状态启动");
        }
        this.settings = settings;
        this.token = token.trim();
        this.mapper = mapper;
        // 语言表或镜像变化时的回调由 RunnerApplication 组装成 bean（默认是执行器的准备镜像方法），
        // 这样配置来源本身不依赖 Docker 执行器，测试里传一个空 lambda 即可。
        this.onLanguagesChanged = onLanguagesChanged;
        this.cachePath = settings.cachePath();
        this.endpoint = settings.serverBaseUrl().isEmpty()
                ? null
                : URI.create(stripTrailingSlash(settings.serverBaseUrl()) + "/api/internal/runner-config");
        this.current = settings.local();
        loadCache();
    }

    /**
     * 定时驱动：真正是否发起请求仍由这里按刷新周期与失败节奏决定。
     * 这样没有流量时配置也能按时刷新，而健康检查不会再顺带触发拉取。
     */
    @Scheduled(fixedDelay = 10_000L)
    public void tick() {
        current();
    }

    /** 是否连接到配置中心（未配置 server.baseUrl 时为 false，表示只用本地文件）。 */
    public boolean remoteEnabled() {
        return endpoint != null;
    }

    /** 当前配置的修订号，0 表示还没收到过服务端配置。 */
    public long revision() {
        return revision;
    }

    public boolean cacheEnabled() {
        return cachePath != null;
    }

    public String endpointDescription() {
        return endpoint == null ? "未启用（使用本地文件）" : endpoint.toString();
    }

    /** 当前生效配置；超过刷新周期时顺带拉取一次。 */
    public RunnerSettings.Snapshot current() {
        if (endpoint == null) {
            return current;
        }
        long now = System.currentTimeMillis();
        return now < nextRefreshAt ? current : refresh(now);
    }

    /** 不做刷新，直接返回当前快照（日志与测试用）。 */
    public RunnerSettings.Snapshot snapshot() {
        return current;
    }

    /**
     * 应用服务端推送过来的配置（POST /config 的请求体）。
     *
     * @return true 表示已生效；false 表示版本不比当前新
     * @throws IllegalArgumentException 内容非法（格式或取值），调用方应返回 400 并保持原配置
     */
    public synchronized boolean applyFromPush(String json) {
        return apply(parse(json, mapper), json);
    }

    private synchronized RunnerSettings.Snapshot refresh(long now) {
        if (now < nextRefreshAt) {
            // 并发请求下只有一个线程真正发起刷新。
            return current;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(Duration.ofSeconds(5))
                    .header("X-Runner-Token", token)
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new IllegalStateException("HTTP " + response.statusCode());
            }
            String payload = unwrap(response.body(), mapper);
            apply(parse(payload, mapper), payload);
            nextRefreshAt = now + settings.refreshMillis();
            onSuccess();
            return current;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            nextRefreshAt = now + settings.retryMillis();
            return current;
        } catch (Exception exception) {
            onFailure(now, exception);
            return current;
        }
    }

    private void onSuccess() {
        if (consecutiveFailures > 0) {
            log.info("已恢复与配置中心的连接，连续失败 {} 次后重新拉取成功。", consecutiveFailures);
        }
        consecutiveFailures = 0;
        silent = false;
    }

    /**
     * 拉取失败后的节奏：先按 retrySeconds 重试，最多 maxRetries 次；
     * 重试用尽后进入静默期，每次只按 silentSeconds 尝试一次且不再重复告警，直到恢复。
     */
    private void onFailure(long now, Exception exception) {
        consecutiveFailures++;
        if (consecutiveFailures <= settings.maxRetries()) {
            log.warn("拉取运行配置失败（第 {} 次尝试），{} 秒后重试，期间继续沿用{}：{}",
                    consecutiveFailures,
                    settings.retryMillis() / 1000,
                    revision > 0 ? "上一次收到的配置" : "本地文件里的配置",
                    describe(exception));
            nextRefreshAt = now + settings.retryMillis();
            return;
        }
        if (!silent) {
            silent = true;
            log.warn("配置中心连续 {} 次不可达（已重试 {} 次），静默 {} 秒后再试；期间不再重复告警。",
                    consecutiveFailures, settings.maxRetries(), settings.silentMillis() / 1000);
        } else {
            log.debug("配置中心仍不可达：{}", describe(exception));
        }
        nextRefreshAt = now + settings.silentMillis();
    }

    /** 连接类异常常常没有 message，只打 null 对排查没帮助，这里退化成类名。 */
    private static String describe(Exception exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
    }

    /** 应用一份已校验的配置：修订号不比当前新就忽略，否则替换并落盘。 */
    private boolean apply(Applied applied, String rawJson) {
        if (applied.revision() < revision) {
            log.info("忽略比当前更旧的运行配置：revision={} 当前={}", applied.revision(), revision);
            return false;
        }
        if (applied.revision() == revision) {
            // 同一修订号代表内容一致（修订号由服务端按内容生成）：只把来源标回服务端，
            // 这样 /health 能反映"当前配置与配置中心一致"，而不是一直显示 cache。
            if (!"server".equals(current.origin())) {
                current = new RunnerSettings.Snapshot(current.limits(), current.imagePolicy(),
                        current.languages(), "server");
            }
            return false;
        }
        Map<String, String> previousImages = current.languageImages();
        current = applied.snapshot();
        revision = applied.revision();
        persistCache(rawJson);
        if (!previousImages.equals(current.languageImages())) {
            // 语言或镜像发生变化：新语言的镜像可能还没落到执行节点上。
            onLanguagesChanged.accept(current);
        }
        log.info("运行配置已更新：revision={} 来源={} 语言={} 超时={}s 并发={}",
                revision, current.origin(), current.languageIds(),
                current.limits().executionTimeoutMillis() / 1000, current.limits().maxConcurrent());
        return true;
    }

    private void persistCache(String payloadJson) {
        if (cachePath == null) {
            return;
        }
        try {
            Path parent = cachePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            // 先写临时文件再移动：避免进程在写一半时被杀，留下半个 JSON 让下次启动解析失败。
            Path temp = cachePath.resolveSibling(cachePath.getFileName() + ".tmp");
            Files.writeString(temp, payloadJson, StandardCharsets.UTF_8);
            Files.move(temp, cachePath, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception exception) {
            if (warnedAboutCache.compareAndSet(false, true)) {
                log.warn("运行配置无法写入缓存文件 {}：{}", cachePath, exception.getMessage());
            }
        }
    }

    /** 启动时先读缓存：容器重启后不必等 server 就绪就能拿到上一次的配置。 */
    private void loadCache() {
        if (cachePath == null || !Files.isRegularFile(cachePath)) {
            return;
        }
        try {
            Applied applied = parse(Files.readString(cachePath, StandardCharsets.UTF_8), mapper);
            current = new RunnerSettings.Snapshot(applied.snapshot().limits(), applied.snapshot().imagePolicy(),
                    applied.snapshot().languages(), CACHE_ORIGIN);
            revision = applied.revision();
            log.info("已加载缓存的运行配置：revision={} 语言={}", revision, current.languageIds());
        } catch (Exception exception) {
            log.warn("配置缓存无法解析，改用本地文件里的配置：{}", exception.getMessage());
        }
    }

    /** 从统一响应体里取出 data 部分（拉取接口带 ApiResponse 包装，推送体是裸配置）。 */
    private static String unwrap(String envelopeBody, ObjectMapper mapper) {
        JsonNode root;
        try {
            root = mapper.readTree(envelopeBody);
        } catch (Exception exception) {
            throw new IllegalArgumentException("响应不是合法 JSON：" + exception.getMessage());
        }
        if (root == null) {
            throw new IllegalArgumentException("响应内容为空");
        }
        int code = root.path("code").asInt(-1);
        if (code != 0) {
            throw new IllegalArgumentException("配置中心返回错误码 " + code + "：" + root.path("message").asText(""));
        }
        JsonNode data = root.get("data");
        if (data == null || data.isNull()) {
            throw new IllegalArgumentException("配置中心返回的 data 为空");
        }
        return data.toString();
    }

    /** 解析并校验服务端配置；任何字段非法都抛 IllegalArgumentException，由调用方保留原配置。 */
    static Applied parse(String json, ObjectMapper mapper) {
        Payload payload;
        try {
            payload = mapper.readValue(json, Payload.class);
        } catch (Exception exception) {
            throw new IllegalArgumentException("配置不是合法 JSON：" + exception.getMessage());
        }
        if (payload == null || payload.limits() == null || payload.languages() == null) {
            throw new IllegalArgumentException("配置内容缺少 limits 或 languages");
        }

        Payload.Limits limits = payload.limits();
        RunnerSettings.Limits effectiveLimits = new RunnerSettings.Limits(
                seconds(limits.executionTimeoutSeconds(), 1, 3600) * 1000L,
                integer(limits.maxOutputBytes(), 1024, 16_777_216, "maxOutputBytes"),
                integer(limits.maxConcurrent(), 1, 64, "maxConcurrent"),
                decimal(limits.cpuCores(), 0.01, 64, "cpuCores"),
                integer(limits.memoryMb(), 16, 65_536, "memoryMb"),
                integer(limits.pids(), 1, 4096, "pids"),
                integer(limits.tmpfsSizeMb(), 1, 4096, "tmpfsSizeMb"),
                limits.runtime() == null ? "" : limits.runtime().trim());

        String policy = payload.imagePolicy() == null ? "" : payload.imagePolicy().trim().toLowerCase();
        if (!IMAGE_POLICIES.contains(policy)) {
            throw new IllegalArgumentException("非法的镜像策略：" + payload.imagePolicy());
        }

        if (payload.languages().isEmpty() || payload.languages().size() > 20) {
            throw new IllegalArgumentException("语言数量必须在 1 到 20 之间");
        }
        Set<String> claimedNames = new HashSet<>();
        Map<String, LanguageSpec> languages = new TreeMap<>();
        for (Payload.Language language : payload.languages()) {
            if (language == null || isBlank(language.id()) || isBlank(language.image()) || isBlank(language.command())) {
                throw new IllegalArgumentException("语言的 id、镜像和命令都不能为空");
            }
            String id = language.id().trim().toLowerCase();
            if (!LANGUAGE_ID.matcher(id).matches()) {
                throw new IllegalArgumentException("非法的语言名：" + language.id());
            }
            List<String> aliases = new ArrayList<>();
            for (String alias : language.aliases() == null ? List.<String>of() : language.aliases()) {
                String normalized = alias == null ? "" : alias.trim().toLowerCase();
                if (!LANGUAGE_ID.matcher(normalized).matches()) {
                    throw new IllegalArgumentException("非法的语言别名：" + alias);
                }
                aliases.add(normalized);
            }
            if (!claimedNames.add(id)) {
                throw new IllegalArgumentException("语言名或别名重复：" + id);
            }
            for (String alias : aliases) {
                if (!claimedNames.add(alias)) {
                    throw new IllegalArgumentException("语言名或别名重复：" + alias);
                }
            }
            // 文件名的路径成分等规则由 LanguageSpec 自己在构造时校验。
            languages.put(id, new LanguageSpec(id, language.image().trim(),
                    language.file() == null ? "" : language.file().trim(), aliases, language.command().trim()));
        }
        long revision = payload.revision() == null ? 0L : payload.revision();
        return new Applied(revision, new RunnerSettings.Snapshot(effectiveLimits,
                RunnerSettings.ImagePolicy.valueOf(policy.toUpperCase()), languages, "server"));
    }

    private static long seconds(Long value, long min, long max) {
        if (value == null || value < min || value > max) {
            throw new IllegalArgumentException("executionTimeoutSeconds 超出范围 [" + min + ", " + max + "]：" + value);
        }
        return value;
    }

    private static int integer(Integer value, int min, int max, String name) {
        if (value == null || value < min || value > max) {
            throw new IllegalArgumentException(name + " 超出范围 [" + min + ", " + max + "]：" + value);
        }
        return value;
    }

    private static long integer(Long value, long min, long max, String name) {
        if (value == null || value < min || value > max) {
            throw new IllegalArgumentException(name + " 超出范围 [" + min + ", " + max + "]：" + value);
        }
        return value;
    }

    private static double decimal(Double value, double min, double max, String name) {
        if (value == null || value < min || value > max) {
            throw new IllegalArgumentException(name + " 超出范围 [" + min + ", " + max + "]：" + value);
        }
        return value;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    /** 一份已校验的配置。 */
    record Applied(long revision, RunnerSettings.Snapshot snapshot) {
    }

    /** 服务端下发的配置内容，字段名与服务端 RunnerConfigService.ExecutionConfig 一致。 */
    record Payload(Limits limits, String imagePolicy, List<Language> languages, Long revision) {

        record Limits(Long executionTimeoutSeconds, Integer maxOutputBytes, Integer maxConcurrent, Double cpuCores,
                      Long memoryMb, Long pids, Long tmpfsSizeMb, String runtime) {
        }

        record Language(String id, String image, String file, String command, List<String> aliases) {
        }
    }
}