package com.codingassistant.service;

import com.codingassistant.entity.ModelConfig;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.beans.BeanUtils;

import java.util.List;

import static com.codingassistant.common.BusinessConstants.ProviderType.OLLAMA;
import static com.codingassistant.common.BusinessConstants.ProviderType.OPENAI_COMPATIBLE;

public interface ModelConfigService {
    /** 查询管理端可见的全部服务商及模型，密钥只返回是否已配置。 */
    List<ProviderView> listProviders();
    /** 查询普通用户可选择的已启用模型。 */
    List<AvailableModel> listAvailableModels();
    /** 新增或更新模型服务商。 */
    ProviderView saveProvider(Long id, ProviderInput input);
    /** 新增或更新指定服务商下的模型。 */
    ModelView saveModel(Long id, long providerId, ModelInput input);
    /** 使用当前配置发起一次真实的最小模型调用。 */
    ConnectionTest testModel(long providerId, long modelId);

    @Getter @Setter @NoArgsConstructor
    @Schema(name = "ProviderInput", description = "模型服务商新增或更新参数")
    class ProviderInput {
        @Schema(description = "管理端显示名称", example = "OpenAI")
        @NotBlank @Size(max = 100) private String name;
        @Schema(description = "服务商协议类型", allowableValues = {OPENAI_COMPATIBLE, OLLAMA})
        @NotBlank @Pattern(regexp = OPENAI_COMPATIBLE + "|" + OLLAMA) private String providerType;
        @Schema(description = "兼容 OpenAI 的 API 根地址，通常包含 /v1", example = "https://api.openai.com/v1")
        @NotBlank @Size(max = 500) private String baseUrl;
        @Schema(description = "API Key；Ollama 可留空，更新时留空表示保留原值", format = "password")
        @Size(max = 2000) private String apiKey;
        @Schema(description = "是否允许普通用户使用该服务商下的模型", example = "true")
        private boolean enabled;
    }

    @Getter @Setter @NoArgsConstructor
    @Schema(name = "ModelInput", description = "模型新增或更新参数")
    class ModelInput {
        @Schema(description = "上游 API 使用的模型标识", example = "gpt-4.1-mini")
        @NotBlank @Size(max = 150) private String modelName;
        @Schema(description = "用户界面显示名称", example = "GPT 4.1 mini")
        @NotBlank @Size(max = 150) private String displayName;
        @Schema(description = "采样温度；不支持温度的模型可不传", minimum = "0", maximum = "2", example = "0.7")
        @DecimalMin("0.0") @DecimalMax("2.0") private Double temperature;
        @Schema(description = "最大输出 Token；不传时使用上游默认值", minimum = "1", example = "4096")
        @Min(1) private Integer maxOutputTokens;
        @Schema(description = "连接超时秒数", minimum = "1", maximum = "300", example = "10")
        @Min(1) @Max(300) private int connectTimeoutSeconds;
        @Schema(description = "读取及整次请求超时秒数", minimum = "1", maximum = "1800", example = "120")
        @Min(1) @Max(1800) private int readTimeoutSeconds;
        @Schema(description = "是否允许普通用户选择", example = "true")
        private boolean enabled;
        @Schema(description = "是否设为全局默认模型", example = "true")
        @NotNull @JsonProperty("isDefault") private Boolean defaultModel;
    }

    @Getter @Setter @NoArgsConstructor
    @Schema(name = "ProviderView", description = "服务商及其模型；不会返回 API Key")
    class ProviderView {
        @Schema(description = "服务商 ID")
        private Long id;
        @Schema(description = "服务商名称")
        private String name;
        @Schema(description = "协议类型")
        private String providerType;
        @Schema(description = "API 根地址")
        private String baseUrl;
        @Schema(description = "是否已经配置 API Key")
        private boolean apiKeyConfigured;
        @Schema(description = "是否启用")
        private boolean enabled;
        @Schema(description = "该服务商下的模型")
        private List<ModelView> models;
    }

    @Getter @Setter @NoArgsConstructor
    @Schema(name = "ModelView", description = "模型配置")
    class ModelView {
        @Schema(description = "模型 ID")
        private Long id;
        @Schema(description = "所属服务商 ID")
        private Long providerId;
        @Schema(description = "上游模型标识")
        private String modelName;
        @Schema(description = "显示名称")
        private String displayName;
        @Schema(description = "采样温度")
        private Double temperature;
        @Schema(description = "最大输出 Token")
        private Integer maxOutputTokens;
        @Schema(description = "连接超时秒数")
        private int connectTimeoutSeconds;
        @Schema(description = "读取超时秒数")
        private int readTimeoutSeconds;
        @Schema(description = "是否启用")
        private boolean enabled;
        @Schema(description = "是否为全局默认模型")
        @JsonProperty("isDefault") private boolean defaultModel;

        public static ModelView from(ModelConfig model) {
            ModelView view = new ModelView();
            BeanUtils.copyProperties(model, view);
            return view;
        }
    }

    record AvailableModel(
            @Schema(description = "模型 ID") Long id,
            @Schema(description = "模型显示名称") String displayName,
            @Schema(description = "服务商显示名称") String providerName,
            @Schema(description = "是否为默认模型") boolean isDefault) {}

    record ConnectionTest(
            @Schema(description = "完整调用耗时，单位毫秒") long durationMs,
            @Schema(description = "模型对最小测试提示词的回复") String reply) {}
}
