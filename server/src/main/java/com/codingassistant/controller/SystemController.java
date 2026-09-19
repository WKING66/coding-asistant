package com.codingassistant.controller;

import com.codingassistant.common.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/system")
@Tag(name = "系统")
public class SystemController {

    @GetMapping("/health")
    @Operation(summary = "健康检查", description = "公开接口，仅表示 Web 应用已启动，不检查外部模型连通性。")
    public ApiResponse<Map<String, Object>> health() {
        return ApiResponse.ok(Map.of(
                "application", "coding-assistant-server",
                "status", "UP",
                "timestamp", Instant.now()
        ));
    }
}
