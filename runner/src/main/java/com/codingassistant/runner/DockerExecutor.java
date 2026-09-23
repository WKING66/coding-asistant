package com.codingassistant.runner;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.command.WaitContainerResultCallback;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 用 docker-java 执行一次代码：建容器 → 启动 → 限时等待 → 收输出 → 删容器。
 *
 * 每次执行都传入当前的限制（来自配置中心或本地文件），因此管理端调整后立即生效。
 * 并发上限也用实时值判断，而不是构造时固定。
 */
@Component
public class DockerExecutor implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(DockerExecutor.class);

    /** 源码传递用的环境变量名，语言命令模板里通过 "$RUNNER_SOURCE" 读取。 */
    public static final String SOURCE_ENV = "RUNNER_SOURCE";

    /** 容器退出后等待日志流收尾的时间；正常情况毫秒级完成。 */
    private static final long LOG_DRAIN_TIMEOUT_SECONDS = 2;

    private final DockerClient client;
    private final AtomicInteger inFlight = new AtomicInteger();

    public DockerExecutor(DockerClient client) {
        this.client = client;
    }

    /** 并发槽位已满：调用方应返回 429，而不是报告服务故障。 */
    public static final class BusyException extends Exception {
        public BusyException() {
            super("Runner is busy");
        }
    }

    public ExecutionResult execute(LanguageSpec spec, RunnerSettings.Limits limits, String code) throws BusyException {
        if (inFlight.incrementAndGet() > limits.maxConcurrent()) {
            inFlight.decrementAndGet();
            throw new BusyException();
        }
        long startedAt = System.nanoTime();
        String containerId = null;
        try {
            LanguageSpec.Resolved resolved = spec.resolve(code, ContainerSpec.WORK_DIR);

            String createdId = client.createContainerCmd(spec.image())
                    .withHostConfig(ContainerSpec.hostConfig(limits))
                    .withUser(ContainerSpec.NON_ROOT_USER)   // 不变量：以非 root 身份运行
                    .withWorkingDir(ContainerSpec.WORK_DIR)
                    .withCmd(resolved.command())
                    .withEnv(SOURCE_ENV + "=" + code)
                    .withLabels(Map.of(ContainerSpec.LABEL, "1"))
                    .exec()
                    .getId();
            containerId = createdId;

            client.startContainerCmd(createdId).exec();

            // 源码用环境变量送进容器：不经过命令行参数（不会出现在进程列表里），
            // 也不受只读根文件系统影响——docker cp 在 --read-only 下会被守护进程直接拒绝，
            // 哪怕容器已经在运行；而 attach 走的是连接劫持，部分传输层实现不完整。
            // 代价是源码会出现在容器的 env 元数据里，容器执行完立即删除。
            OutputCollector output = new OutputCollector(limits.maxOutputBytes(),
                    () -> killQuietly(createdId));
            client.logContainerCmd(createdId)
                    .withStdOut(true)
                    .withStdErr(true)
                    .withFollowStream(true)
                    .exec(output);

            long remainingMillis = Math.max(1, limits.executionTimeoutMillis()
                    - (System.nanoTime() - startedAt) / 1_000_000L);
            WaitContainerResultCallback waiter = client.waitContainerCmd(createdId).start();
            boolean finished = waiter.awaitCompletion(remainingMillis, TimeUnit.MILLISECONDS);
            if (!finished) {
                killQuietly(createdId);
            }
            // 容器结束后再收一次日志，保证被强杀时的最后一段输出也能带回去。
            output.awaitCompletion(LOG_DRAIN_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            long durationMs = (System.nanoTime() - startedAt) / 1_000_000L;
            return new ExecutionResult(
                    output.stdout(),
                    output.stderr(),
                    finished ? waiter.awaitStatusCode() : null,
                    durationMs,
                    !finished,
                    output.limited());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("代码执行被中断", exception);
        } finally {
            if (containerId != null) {
                removeQuietly(containerId);
            }
            inFlight.decrementAndGet();
        }
    }

    /**
     * 按配置里的镜像策略处理缺失的执行镜像。
     *
     * 启动时用本地文件里的语言表调用一次；配置中心下发的语言表发生变化时再调用一次。
     * 任何失败只记录告警，绝不阻断服务：代码运行是次要功能，不应该让整个部署起不来。
     */
    public void prepareImages(RunnerSettings.Snapshot snapshot) {
        if (snapshot.imagePolicy() == RunnerSettings.ImagePolicy.NONE) {
            return;
        }
        for (String image : snapshot.images()) {
            if (imagePresent(image)) {
                continue;
            }
            if (snapshot.imagePolicy() == RunnerSettings.ImagePolicy.PULL) {
                pullImage(image);
            } else {
                log.warn("执行镜像不存在：{}。使用该语言的代码会运行失败，请先 docker pull，或把镜像策略设为 pull。", image);
            }
        }
    }

    private boolean imagePresent(String image) {
        try {
            client.inspectImageCmd(image).exec();
            return true;
        } catch (Exception exception) {
            return false;
        }
    }

    private void pullImage(String image) {
        try {
            log.info("拉取执行镜像：{}", image);
            client.pullImageCmd(image).start().awaitCompletion();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (Exception exception) {
            log.warn("拉取执行镜像失败：{}（{}）", image, exception.getMessage());
        }
    }

    private void killQuietly(String containerId) {
        try {
            client.killContainerCmd(containerId).exec();
        } catch (Exception exception) {
            log.debug("终止容器失败（可能已自行退出）：{}", containerId);
        }
    }

    private void removeQuietly(String containerId) {
        try {
            client.removeContainerCmd(containerId).withForce(true).withRemoveVolumes(true).exec();
        } catch (Exception exception) {
            log.warn("清理容器失败，可能残留：{}（可用 docker container prune --filter label={}=1 清理）",
                    containerId, ContainerSpec.LABEL);
        }
    }

    @Override
    public void close() {
        try {
            client.close();
        } catch (IOException ignored) {
            // 关闭失败无需处理，进程即将退出。
        }
    }
}
