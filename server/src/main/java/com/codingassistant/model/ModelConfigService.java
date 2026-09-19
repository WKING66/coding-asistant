package com.codingassistant.model;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.codingassistant.common.ApiException;
import com.codingassistant.model.mapper.ModelConfigMapper;
import com.codingassistant.model.mapper.ModelProviderMapper;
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
        validateUrl(input.baseUrl());
        if (!PROVIDER_TYPES.contains(input.providerType())) {
            throw new ApiException(1001, HttpStatus.BAD_REQUEST, "服务商类型不正确");
        }
        ModelProvider provider = id == null ? new ModelProvider() : requireProvider(id);
        provider.setName(input.name().trim());
        provider.setProviderType(input.providerType());
        provider.setBaseUrl(input.baseUrl().trim().replaceAll("/+$", ""));
        provider.setEnabled(input.enabled());
        if (input.apiKey() != null && !input.apiKey().isBlank()) {
            provider.setApiKeyCiphertext(secretCipher.encrypt(input.apiKey().trim()));
        }
        try {
            if (id == null) providerMapper.insert(provider); else providerMapper.updateById(provider);
        } catch (DuplicateKeyException exception) {
            throw new ApiException(2001, HttpStatus.CONFLICT, "服务商名称已存在");
        }
        return view(provider);
    }

    @Transactional
    public ModelView saveModel(Long id, long providerId, ModelInput input) {
        requireProvider(providerId);
        ModelConfig model = id == null ? new ModelConfig() : requireModel(id);
        if (id != null && !model.getProviderId().equals(providerId)) {
            throw new ApiException(1001, HttpStatus.BAD_REQUEST, "模型不属于该服务商");
        }
        model.setProviderId(providerId);
        model.setModelName(input.modelName().trim());
        model.setDisplayName(input.displayName().trim());
        model.setTemperature(input.temperature());
        model.setMaxOutputTokens(input.maxOutputTokens());
        model.setConnectTimeoutSeconds(input.connectTimeoutSeconds());
        model.setReadTimeoutSeconds(input.readTimeoutSeconds());
        model.setEnabled(input.enabled());
        model.setDefaultModel(input.isDefault());
        if (input.isDefault()) {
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
        return new ProviderView(provider.getId(), provider.getName(), provider.getProviderType(), provider.getBaseUrl(),
                provider.getApiKeyCiphertext() != null, provider.isEnabled(), models);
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

    public record ProviderInput(String name, String providerType, String baseUrl, String apiKey, boolean enabled) {}
    public record ModelInput(String modelName, String displayName, Double temperature, Integer maxOutputTokens,
                             int connectTimeoutSeconds, int readTimeoutSeconds, boolean enabled, boolean isDefault) {}
    public record ProviderView(Long id, String name, String providerType, String baseUrl,
                               boolean apiKeyConfigured, boolean enabled, List<ModelView> models) {}
    public record ModelView(Long id, Long providerId, String modelName, String displayName, Double temperature,
                            Integer maxOutputTokens, int connectTimeoutSeconds, int readTimeoutSeconds,
                            boolean enabled, boolean isDefault) {
        static ModelView from(ModelConfig model) {
            return new ModelView(model.getId(), model.getProviderId(), model.getModelName(), model.getDisplayName(),
                    model.getTemperature(), model.getMaxOutputTokens(), model.getConnectTimeoutSeconds(),
                    model.getReadTimeoutSeconds(), model.isEnabled(), model.isDefaultModel());
        }
    }
    public record AvailableModel(Long id, String displayName, String providerName, boolean isDefault) {}
}
