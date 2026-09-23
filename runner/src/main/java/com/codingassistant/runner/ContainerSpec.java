package com.codingassistant.runner;

import com.github.dockerjava.api.model.Capability;
import com.github.dockerjava.api.model.HostConfig;

import java.util.List;
import java.util.Map;

/**
 * 一次性容器的固定规格。
 *
 * 这里的隔离开关是硬编码的，不通过配置暴露：断网、只读根文件系统、丢弃全部 capabilities、
 * 禁止提权、非 root 用户运行。任何一项被配置化，都可能因为一次错误的部署把沙箱关掉，
 * 而它们没有任何需要调整的业务理由。可调的只有资源上限（CPU、内存、PID、tmpfs 大小），
 * 那些属于容量规划。
 */
public final class ContainerSpec {

    /** 容器内工作目录：tmpfs，源码写在这里，根文件系统因此可以保持只读。 */
    public static final String WORK_DIR = "/w";

    /** 容器标签，便于清理异常退出后残留的执行容器。 */
    public static final String LABEL = "coding-assistant.runner";

    /** 非 root 用户（nobody）。运行身份属于隔离不变量，由 DockerExecutor 应用到 createContainer。 */
    public static final String NON_ROOT_USER = "65534:65534";

    private ContainerSpec() {
    }

    public static HostConfig hostConfig(RunnerSettings.Limits limits) {
        // mode 必须显式给 1777：镜像里不存在的工作目录会被守护进程先建成 755，
        // 非 root 用户随后就无法写入，Java 这类需要源码落盘的语言会直接失败。
        String tmpfsOptions = "rw,nosuid,nodev,size=" + limits.tmpfsSizeMb() + "m,mode=1777";
        long memoryBytes = limits.memoryMb() * 1024L * 1024L;

        HostConfig hostConfig = HostConfig.newHostConfig()
                .withNetworkMode("none")                            // 不变量：容器内没有任何网络
                .withReadonlyRootfs(true)                           // 不变量：根文件系统只读
                .withCapDrop(Capability.ALL)                        // 不变量：丢弃全部 capabilities
                .withSecurityOpts(List.of("no-new-privileges"))     // 不变量：禁止通过 setuid 提权
                .withTmpFs(Map.of(WORK_DIR, tmpfsOptions, "/tmp", tmpfsOptions))
                .withMemory(memoryBytes)
                .withMemorySwap(memoryBytes)                        // 与内存同值即禁用交换
                .withNanoCPUs((long) (limits.cpuCores() * 1_000_000_000L))
                .withPidsLimit(limits.pids());

        // 运行时可选升级：填 runsc 即走 gVisor，隔离等级从共享内核提升到系统调用拦截。
        if (!limits.runtime().isBlank()) {
            hostConfig.withRuntime(limits.runtime());
        }
        return hostConfig;
    }
}
