package com.codingassistant.controller;

import com.codingassistant.common.ApiException;
import com.codingassistant.config.RunnerConfigPusher;
import com.codingassistant.service.RunnerConfigService;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 内部接口是运行器唯一的拉取入口，只靠共享令牌鉴权，因此令牌校验必须有测试兜住。
 */
class RunnerConfigControllerTest {

    private final RunnerConfigService service = mock(RunnerConfigService.class);
    private final RunnerConfigPusher pusher = mock(RunnerConfigPusher.class);
    private final RunnerConfigController controller = new RunnerConfigController(service, pusher, "shared-token");

    private static RunnerConfigService.ExecutionConfig config() {
        return new RunnerConfigService.ExecutionConfig(
                new RunnerConfigService.Limits(5L, 2048, 3, 1.0, 128L, 32L, 16L, ""), "none", List.of(), 42L);
    }

    @Test
    void 携带正确令牌的运行器可以拉取配置() {
        RunnerConfigService.ExecutionConfig config = config();
        when(service.read()).thenReturn(config);

        assertThat(controller.forRunner("shared-token").data()).isSameAs(config);
        // 前后空白不影响比较，避免部署时多打空格导致运行器拿不到配置。
        assertThat(controller.forRunner(" shared-token ").data()).isSameAs(config);
    }

    @Test
    void 令牌缺失或不匹配时拒绝() {
        assertThatThrownBy(() -> controller.forRunner(null))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("令牌无效");
        assertThatThrownBy(() -> controller.forRunner("wrong-token"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("令牌无效");
    }

    @Test
    void 保存后立即向运行器推送配置() {
        when(service.save(any())).thenReturn(new RunnerConfigService.ConfigView(config(), true, LocalDateTime.now()));

        controller.save(config());

        verify(pusher).push();
    }
}
