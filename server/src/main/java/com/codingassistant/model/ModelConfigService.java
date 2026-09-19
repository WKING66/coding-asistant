package com.codingassistant.model;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.codingassistant.common.ApiException;
import com.codingassistant.model.mapper.ModelConfigMapper;
import com.codingassistant.model.mapper.ModelProviderMapper;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.util.List;
import java.util.Set;

@Service
public class ModelConfigService {
    private static final Set<String> PROVIDER_TYPES = Set.of("OPENAI_COMPATIBLE", "OLLAMA");
    private final ModelProviderMapper providerMapper;
    private final ModelConfigMapper modelMapper;
    private final SecretCipher secretCipher;

    public ModelConfigService(ModelProviderMapper providerMapper, ModelConfigMapper modelMapper, SecretCipher secretCipher) {
        this.providerMapper = providerMapper;
        this.modelMapper = modelMapper;
        this.secretCipher = secretCipher;
    }

    public List<ProviderView> listProviders() {
        return providerMapper.selectList(new LambdaQueryWrapper<ModelProvider>().orderByAsc(ModelProvider::getName))
                .stream().map(this::view).toList();
    }

    public List<AvailableModel> listAvailableModels() {
        return providerMapper.selectList(new LambdaQueryWrapper<ModelProvider>().eq(ModelProvider::isEnabled, true))
                .stream().flatMap(provider -> modelMapper.selectList(new LambdaQueryWrapper<ModelConfig>()
                                .eq(ModelConfig::getProviderId, provider.getId())
                                .eq(ModelConfig::isEnabled, true)
                                .orderByDesc(ModelConfig::isDefaultModel).orderByAsc(ModelConfig::getDisplayName))
                        .stream().map(model -> new AvailableModel(model.getId(), model.getDisplayName(), provider.getName(), model.isDefaultModel())))
                .toList();
    }

    public ProviderView saveProvider(Long id, ProviderInput input) {
        validateUrl(input.getBaseUrl());
        if (!PROVIDER_TYPES.contains(input.getProviderType())) {
            throw new ApiException(1001, HttpStatus.BAD_REQUEST, "服务商类型不正确");
        }
        ModelProvider provider = id == null ? new ModelProvider() : requireProvider(id);
        BeanUtils.copyProperties(input, provider, "apiKey");
        provider.setName(input.getName().trim());
        provider.setBaseUrl(input.getBaseUrl().trim().replaceAll("/+$", ""));
        if (input.getApiKey() != null && !input.getApiKey().isBlank()) {
            provider.setApiKeyCiphertext(secretCipher.encrypt(input.getApiKey().trim()));
        }
        try {
            if (id == null) providerMapper.insert(provider); else providerMapper.updateById(provider);
        } catch (DuplicateKeyException exception) {
            throw new ApiException(2001, HttpStatus.CONFLICT, "服务商名称已存在");
        }
        return view(provider);
    }

    @Transactional(rollbackFor = Exception.class)
    public ModelView saveModel(Long id, long providerId, ModelInput input) {
        requireProvider(providerId);
        ModelConfig model = id == null ? new ModelConfig() : requireModel(id);
        if (id != null && !model.getProviderId().equals(providerId)) {
            throw new ApiException(1001, HttpStatus.BAD_REQUEST, "模型不属于该服务商");
        }
        BeanUtils.copyProperties(input, model);
        model.setProviderId(providerId);
        model.setModelName(input.getModelName().trim());
        model.setDisplayName(input.getDisplayName().trim());
        if (input.getDefaultModel()) {
            modelMapper.update(null, new LambdaUpdateWrapper<ModelConfig>().set(ModelConfig::isDefaultModel, false));
        }
        try {
            if (id == null) modelMapper.insert(model); else modelMapper.updateById(model);
        } catch (DuplicateKeyException exception) {
            throw new ApiException(2002, HttpStatus.CONFLICT, "该服务商下模型名称已存在");
        }
        return ModelView.from(model);
    }

    private ProviderView view(ModelProvider provider) {
        List<ModelView> models = modelMapper.selectList(new LambdaQueryWrapper<ModelConfig>()
                        .eq(ModelConfig::getProviderId, provider.getId()).orderByAsc(ModelConfig::getDisplayName))
                .stream().map(ModelView::from).toList();
        ProviderView view = new ProviderView();
        BeanUtils.copyProperties(provider, view);
        view.setApiKeyConfigured(provider.getApiKeyCiphertext() != null);
        view.setModels(models);
        return view;
    }

    private ModelProvider requireProvider(long id) {
        ModelProvider provider = providerMapper.selectById(id);
        if (provider == null) throw new ApiException(2404, HttpStatus.NOT_FOUND, "模型服务商不存在");
        return provider;
    }

    private ModelConfig requireModel(long id) {
        ModelConfig model = modelMapper.selectById(id);
        if (model == null) throw new ApiException(2404, HttpStatus.NOT_FOUND, "模型不存在");
        return model;
    }

    private void validateUrl(String rawUrl) {
        try {
            URI uri = URI.create(rawUrl.trim());
            if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) || uri.getHost() == null) throw new IllegalArgumentException();
        } catch (IllegalArgumentException exception) {
            throw new ApiException(1001, HttpStatus.BAD_REQUEST, "Base URL 必须是有效的 HTTP(S) 地址");
        }
    }

    @Getter @Setter @NoArgsConstructor
    public static class ProviderInput {
        @NotBlank @Size(max = 100) private String name;
        @NotBlank @Pattern(regexp = "OPENAI_COMPATIBLE|OLLAMA") private String providerType;
        @NotBlank @Size(max = 500) private String baseUrl;
        @Size(max = 2000) private String apiKey;
        private boolean enabled;
    }

    @Getter @Setter @NoArgsConstructor
    public static class ModelInput {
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
    public static class ProviderView {
        private Long id;
        private String name;
        private String providerType;
        private String baseUrl;
        private boolean apiKeyConfigured;
        private boolean enabled;
        private List<ModelView> models;
    }

    @Getter @Setter @NoArgsConstructor
    public static class ModelView {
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

        static ModelView from(ModelConfig model) {
            ModelView view = new ModelView();
            BeanUtils.copyProperties(model, view);
            return view;
        }
    }
    public record AvailableModel(Long id, String displayName, String providerName, boolean isDefault) {}
}
