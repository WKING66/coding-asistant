package com.codingassistant.controller;

import com.codingassistant.common.ApiResponse;
import com.codingassistant.service.ModelConfigService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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
    @Operation(summary = "查询当前可用模型", description = "只返回服务商和模型均处于启用状态的选项。",
            security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<List<ModelConfigService.AvailableModel>> availableModels() {
        return ApiResponse.ok(service.listAvailableModels());
    }

    @GetMapping("/api/admin/model-providers")
    @Tag(name = "管理员－模型配置")
    @Operation(summary = "查询服务商和模型", description = "返回全部配置；API Key 只返回是否已配置，不返回明文或密文。",
            security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<List<ModelConfigService.ProviderView>> providers() { return ApiResponse.ok(service.listProviders()); }

    @PostMapping("/api/admin/model-providers")
    @Operation(summary = "创建模型服务商", description = "支持 OpenAI-compatible 和 Ollama，API Key 加密后保存。",
            security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<ModelConfigService.ProviderView> createProvider(@Valid @RequestBody ModelConfigService.ProviderInput request) {
        return ApiResponse.ok(service.saveProvider(null, request));
    }

    @PutMapping("/api/admin/model-providers/{id}")
    @Operation(summary = "更新模型服务商", description = "apiKey 留空表示保留原密钥。",
            security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<ModelConfigService.ProviderView> updateProvider(
            @Parameter(description = "服务商 ID", example = "1") @PathVariable long id,
            @Valid @RequestBody ModelConfigService.ProviderInput request) {
        return ApiResponse.ok(service.saveProvider(id, request));
    }

    @PostMapping("/api/admin/model-providers/{providerId}/models")
    @Operation(summary = "创建模型", description = "在指定服务商下创建可选模型；模型标识在同一服务商内唯一。",
            security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<ModelConfigService.ModelView> createModel(
            @Parameter(description = "服务商 ID", example = "1") @PathVariable long providerId,
            @Valid @RequestBody ModelConfigService.ModelInput request) {
        return ApiResponse.ok(service.saveModel(null, providerId, request));
    }

    @PutMapping("/api/admin/model-providers/{providerId}/models/{id}")
    @Operation(summary = "更新模型", description = "模型必须属于路径中的服务商；设为默认时会清除其他模型的默认标记。",
            security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<ModelConfigService.ModelView> updateModel(
            @Parameter(description = "服务商 ID", example = "1") @PathVariable long providerId,
            @Parameter(description = "模型 ID", example = "2") @PathVariable long id,
            @Valid @RequestBody ModelConfigService.ModelInput request) {
        return ApiResponse.ok(service.saveModel(id, providerId, request));
    }

    @PostMapping("/api/admin/model-providers/{providerId}/models/{id}/test")
    @Operation(
            summary = "测试模型连接",
            description = "使用当前数据库配置发起一次真实的最小模型调用；会产生相应模型费用，但不会创建会话或消息。",
            security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<ModelConfigService.ConnectionTest> testModel(
            @Parameter(description = "服务商 ID", example = "1") @PathVariable long providerId,
            @Parameter(description = "模型 ID", example = "2") @PathVariable long id) {
        return ApiResponse.ok(service.testModel(providerId, id));
    }
}
