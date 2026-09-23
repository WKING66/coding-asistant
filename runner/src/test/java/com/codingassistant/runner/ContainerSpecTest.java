package com.codingassistant.runner;

import com.github.dockerjava.api.model.Capability;
import com.github.dockerjava.api.model.HostConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 隔离不变量是安全边界，改动必须让这里的断言失败。
 */
class ContainerSpecTest {

    private static final RunnerSettings.Limits LIMITS =
            new RunnerSettings.Limits(12_000L, 1_000_000, 2, 0.5, 256, 64, 64, "");

    @Test
    void 隔离不变量固定在容器规格里() {
        HostConfig hostConfig = ContainerSpec.hostConfig(LIMITS);

        assertEquals("none", hostConfig.getNetworkMode());
        assertEquals(Boolean.TRUE, hostConfig.getReadonlyRootfs());
        assertArrayEquals(new Capability[]{Capability.ALL}, hostConfig.getCapDrop());
        assertTrue(hostConfig.getSecurityOpts().contains("no-new-privileges"));
        // 运行身份在 createContainer 上设置（docker-java 的 HostConfig 没有 user 字段）。
        assertEquals("65534:65534", ContainerSpec.NON_ROOT_USER);
    }

    @Test
    void 资源上限全部来自配置() {
        RunnerSettings.Limits custom =
                new RunnerSettings.Limits(5_000L, 2_000_000, 4, 1.5, 512, 128, 32, "");
        HostConfig hostConfig = ContainerSpec.hostConfig(custom);

        assertEquals(512L * 1024 * 1024, hostConfig.getMemory().longValue());
        assertEquals(512L * 1024 * 1024, hostConfig.getMemorySwap().longValue());
        assertEquals(1_500_000_000L, hostConfig.getNanoCPUs().longValue());
        assertEquals(128L, hostConfig.getPidsLimit().longValue());
        assertEquals("rw,nosuid,nodev,size=32m,mode=1777", hostConfig.getTmpFs().get(ContainerSpec.WORK_DIR));
        assertEquals("rw,nosuid,nodev,size=32m,mode=1777", hostConfig.getTmpFs().get("/tmp"));
    }

    @Test
    void 留空使用默认运行时填入runsc即启用gVisor() {
        assertNull(ContainerSpec.hostConfig(LIMITS).getRuntime());

        RunnerSettings.Limits withRunsc =
                new RunnerSettings.Limits(12_000L, 1_000_000, 2, 0.5, 256, 64, 64, "runsc");
        assertEquals("runsc", ContainerSpec.hostConfig(withRunsc).getRuntime());
    }
}
