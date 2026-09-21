package com.codingassistant.controller;

import com.codingassistant.common.ApiException;
import com.codingassistant.common.ApiResponse;
import com.codingassistant.config.RunnerConfigPusher;
import com.codingassistant.service.RunnerConfigService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import static com.codingassistant.common.BusinessConstants.ErrorCode.FORBIDDEN;

/**
 * 代码运行配置的查询与修改，以及运行器拉取配置的内部接口。
 *
 * 管理端接口在 /api/admin/** 下，由 Sa-Token 校验 ADMIN 角色；
 * 内部接口在 /api/internal/** 下，不进 Sa-Token，改用与 /run 相同的共享令牌。
 */
@RestController
public class RunnerConfigController {

    private static final String TOKEN_HEADER = "X-Runner-Token";

    private final RunnerConfigService service;
    private final RunnerConfigPusher pusher;
    private final byte[] runnerToken;

    public RunnerConfigController(RunnerConfigService service, RunnerConfigPusher pusher,
                                  @Value("${app.runner.token}") String runnerToken) {
        this.service = service;
        this.pusher = pusher;
        this.runnerToken = runnerToken.getBytes(StandardCharsets.UTF_8);
    }

    @GetMapping("/api/admin/runner-config")
    @Tag(name = "管理员－代码运行配置")
    @Operation(summary = "查询代码运行配置",
            description = "返回当前生效的执行限制、镜像策略和语言表；fromDatabase 为 false 表示还没有保存过、用的是内置默认值。",
            security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<RunnerConfigService.ConfigView> view() {
        return ApiResponse.ok(service.view());
    }

    @PutMapping("/api/admin/runner-config")
    @Tag(name = "管理员－代码运行配置")
    @Operation(summary = "更新代码运行配置",
            description = "校验通过后写入数据库，并立即推送给代码运行器；推送失败也不影响保存，运行器会在刷新周期内自行拉取。"
                    + "语言表整体替换；取值不合法时返回 4002 并说明具体字段。",
            security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<RunnerConfigService.ConfigView> save(
            @RequestBody RunnerConfigService.ExecutionConfig request) {
        RunnerConfigService.ConfigView view = service.save(request);
        // 推送是尽力而为的旁路动作，结果只留在日志里：拉取保证最终一致，所以不改变保存的返回语义。
        pusher.push();
        return ApiResponse.ok(view);
    }

    @GetMapping("/api/internal/runner-config")
    @Tag(name = "内部－运行器")
    @Operation(summary = "运行器拉取配置",
            description = "仅供代码运行器调用：请求头带 X-Runner-Token，与调用 /run 使用的是同一个共享令牌。"
                    + "返回内容带修订号，运行器据此丢弃比本地缓存更旧的版本。")
    public ApiResponse<RunnerConfigService.ExecutionConfig> forRunner(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token) {
        // 常量时间比较，避免通过响应时间猜令牌。
        if (token == null || !MessageDigest.isEqual(token.trim().getBytes(StandardCharsets.UTF_8), runnerToken)) {
            throw new ApiException(FORBIDDEN, HttpStatus.FORBIDDEN, "运行器令牌无效");
        }
        return ApiResponse.ok(service.read());
    }
}
