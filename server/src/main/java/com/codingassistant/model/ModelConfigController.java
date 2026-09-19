package com.codingassistant.model;

import com.codingassistant.common.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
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
    public ApiResponse<ModelConfigService.ProviderView> createProvider(@Valid @RequestBody ProviderRequest request) {
        return ApiResponse.ok(service.saveProvider(null, request.toInput()));
    }

    @PutMapping("/api/admin/model-providers/{id}")
    @Operation(summary = "更新模型服务商", security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<ModelConfigService.ProviderView> updateProvider(@PathVariable long id, @Valid @RequestBody ProviderRequest request) {
        return ApiResponse.ok(service.saveProvider(id, request.toInput()));
    }

    @PostMapping("/api/admin/model-providers/{providerId}/models")
    @Operation(summary = "创建模型", security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<ModelConfigService.ModelView> createModel(@PathVariable long providerId, @Valid @RequestBody ModelRequest request) {
        return ApiResponse.ok(service.saveModel(null, providerId, request.toInput()));
    }

    @PutMapping("/api/admin/model-providers/{providerId}/models/{id}")
    @Operation(summary = "更新模型", security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<ModelConfigService.ModelView> updateModel(@PathVariable long providerId, @PathVariable long id,
                                                                  @Valid @RequestBody ModelRequest request) {
        return ApiResponse.ok(service.saveModel(id, providerId, request.toInput()));
    }

    public record ProviderRequest(@NotBlank @Size(max = 100) String name,
                                  @NotBlank @Pattern(regexp = "OPENAI_COMPATIBLE|OLLAMA") String providerType,
                                  @NotBlank @Size(max = 500) String baseUrl,
                                  @Size(max = 2000) String apiKey, boolean enabled) {
        ModelConfigService.ProviderInput toInput() { return new ModelConfigService.ProviderInput(name, providerType, baseUrl, apiKey, enabled); }
    }

    public record ModelRequest(@NotBlank @Size(max = 150) String modelName,
                               @NotBlank @Size(max = 150) String displayName,
                               @DecimalMin("0.0") @DecimalMax("2.0") Double temperature,
                               @Min(1) Integer maxOutputTokens,
                               @Min(1) @Max(300) int connectTimeoutSeconds,
                               @Min(1) @Max(1800) int readTimeoutSeconds,
                               boolean enabled, @NotNull Boolean isDefault) {
        ModelConfigService.ModelInput toInput() { return new ModelConfigService.ModelInput(modelName, displayName, temperature,
                maxOutputTokens, connectTimeoutSeconds, readTimeoutSeconds, enabled, isDefault); }
    }
}
