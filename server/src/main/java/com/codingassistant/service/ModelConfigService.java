package com.codingassistant.service;

import com.codingassistant.entity.ModelConfig;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.beans.BeanUtils;

import java.util.List;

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
    class ProviderInput {
        @NotBlank @Size(max = 100) private String name;
        @NotBlank @Pattern(regexp = "OPENAI_COMPATIBLE|OLLAMA") private String providerType;
        @NotBlank @Size(max = 500) private String baseUrl;
        @Size(max = 2000) private String apiKey;
        private boolean enabled;
    }

    @Getter @Setter @NoArgsConstructor
    class ModelInput {
        @NotBlank @Size(max = 150) private String modelName;
        @NotBlank @Size(max = 150) private String displayName;
        @DecimalMin("0.0") @DecimalMax("2.0") private Double temperature;
        @Min(1) private Integer maxOutputTokens;
        @Min(1) @Max(300) private int connectTimeoutSeconds;
        @Min(1) @Max(1800) private int readTimeoutSeconds;
        private boolean enabled;
        @NotNull @JsonProperty("isDefault") private Boolean defaultModel;
    }

    @Getter @Setter @NoArgsConstructor
    class ProviderView {
        private Long id;
        private String name;
        private String providerType;
        private String baseUrl;
        private boolean apiKeyConfigured;
        private boolean enabled;
        private List<ModelView> models;
    }

    @Getter @Setter @NoArgsConstructor
    class ModelView {
        private Long id;
        private Long providerId;
        private String modelName;
        private String displayName;
        private Double temperature;
        private Integer maxOutputTokens;
        private int connectTimeoutSeconds;
        private int readTimeoutSeconds;
        private boolean enabled;
        @JsonProperty("isDefault") private boolean defaultModel;

        public static ModelView from(ModelConfig model) {
            ModelView view = new ModelView();
            BeanUtils.copyProperties(model, view);
            return view;
        }
    }

    record AvailableModel(Long id, String displayName, String providerName, boolean isDefault) {}

    record ConnectionTest(long durationMs, String reply) {}
}
