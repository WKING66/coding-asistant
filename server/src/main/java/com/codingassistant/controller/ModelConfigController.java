package com.codingassistant.controller;

import com.codingassistant.common.ApiResponse;
import com.codingassistant.service.ModelConfigService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
public class ModelConfigController {
    private final ModelConfigService service;

    public ModelConfigController(ModelConfigService service) { this.service = service; }

    @GetMapping("/api/models")
    @Tag(name = "模型")
    @Operation(summary = "查询当前可用模型", security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<List<ModelConfigService.AvailableModel>> availableModels() {
        return ApiResponse.ok(service.listAvailableModels());
    }

    @GetMapping("/api/admin/model-providers")
    @Tag(name = "管理员－模型配置")
    @Operation(summary = "查询服务商和模型", security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<List<ModelConfigService.ProviderView>> providers() { return ApiResponse.ok(service.listProviders()); }

    @PostMapping("/api/admin/model-providers")
    @Operation(summary = "创建模型服务商", security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<ModelConfigService.ProviderView> createProvider(@Valid @RequestBody ModelConfigService.ProviderInput request) {
        return ApiResponse.ok(service.saveProvider(null, request));
    }

    @PutMapping("/api/admin/model-providers/{id}")
    @Operation(summary = "更新模型服务商", security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<ModelConfigService.ProviderView> updateProvider(@PathVariable long id, @Valid @RequestBody ModelConfigService.ProviderInput request) {
        return ApiResponse.ok(service.saveProvider(id, request));
    }

    @PostMapping("/api/admin/model-providers/{providerId}/models")
    @Operation(summary = "创建模型", security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<ModelConfigService.ModelView> createModel(@PathVariable long providerId, @Valid @RequestBody ModelConfigService.ModelInput request) {
        return ApiResponse.ok(service.saveModel(null, providerId, request));
    }

    @PutMapping("/api/admin/model-providers/{providerId}/models/{id}")
    @Operation(summary = "更新模型", security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<ModelConfigService.ModelView> updateModel(@PathVariable long providerId, @PathVariable long id,
                                                                  @Valid @RequestBody ModelConfigService.ModelInput request) {
        return ApiResponse.ok(service.saveModel(id, providerId, request));
    }

    @PostMapping("/api/admin/model-providers/{providerId}/models/{id}/test")
    @Operation(
            summary = "测试模型连接",
            description = "使用当前数据库配置发起一次真实的最小模型调用；会产生相应模型费用，但不会创建会话或消息。",
            security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<ModelConfigService.ConnectionTest> testModel(@PathVariable long providerId,
                                                                     @PathVariable long id) {
        return ApiResponse.ok(service.testModel(providerId, id));
    }
}
