package com.codingassistant.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.codingassistant.common.ApiException;
import com.codingassistant.config.AiChatModelFactory;
import com.codingassistant.entity.ModelConfig;
import com.codingassistant.entity.ModelProvider;
import com.codingassistant.mapper.ModelConfigMapper;
import com.codingassistant.mapper.ModelProviderMapper;
import com.codingassistant.service.ModelConfigService;
import com.codingassistant.service.ModelConfigService.AvailableModel;
import com.codingassistant.service.ModelConfigService.ConnectionTest;
import com.codingassistant.service.ModelConfigService.ModelInput;
import com.codingassistant.service.ModelConfigService.ModelView;
import com.codingassistant.service.ModelConfigService.ProviderInput;
import com.codingassistant.service.ModelConfigService.ProviderView;
import com.codingassistant.util.SecretCipher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.util.List;
import java.util.Set;

import static com.codingassistant.common.BusinessConstants.ErrorCode.*;
import static com.codingassistant.common.BusinessConstants.ProviderType.OLLAMA;
import static com.codingassistant.common.BusinessConstants.ProviderType.OPENAI_COMPATIBLE;

@Slf4j
@Service
public class ModelConfigServiceImpl implements ModelConfigService {
    private static final Set<String> PROVIDER_TYPES = Set.of(OPENAI_COMPATIBLE, OLLAMA);
    private final ModelProviderMapper providerMapper;
    private final ModelConfigMapper modelMapper;
    private final SecretCipher secretCipher;
    private final AiChatModelFactory chatModelFactory;

    public ModelConfigServiceImpl(ModelProviderMapper providerMapper, ModelConfigMapper modelMapper,
                                  SecretCipher secretCipher, AiChatModelFactory chatModelFactory) {
        this.providerMapper = providerMapper;
        this.modelMapper = modelMapper;
        this.secretCipher = secretCipher;
        this.chatModelFactory = chatModelFactory;
    }

    @Override
    public List<ProviderView> listProviders() {
        return providerMapper.selectList(new LambdaQueryWrapper<ModelProvider>().orderByAsc(ModelProvider::getName))
                .stream().map(this::view).toList();
    }

    @Override
    public List<AvailableModel> listAvailableModels() {
        return providerMapper.selectList(new LambdaQueryWrapper<ModelProvider>().eq(ModelProvider::isEnabled, true))
                .stream().flatMap(provider -> modelMapper.selectList(new LambdaQueryWrapper<ModelConfig>()
                                .eq(ModelConfig::getProviderId, provider.getId())
                                .eq(ModelConfig::isEnabled, true)
                                .orderByDesc(ModelConfig::isDefaultModel).orderByAsc(ModelConfig::getDisplayName))
                        .stream().map(model -> new AvailableModel(model.getId(), model.getDisplayName(), provider.getName(), model.isDefaultModel())))
                .toList();
    }

    @Override
    public ProviderView saveProvider(Long id, ProviderInput input) {
        validateUrl(input.getBaseUrl());
        if (!PROVIDER_TYPES.contains(input.getProviderType())) {
            throw new ApiException(VALIDATION, HttpStatus.BAD_REQUEST, "服务商类型不正确");
        }
        ModelProvider provider = id == null ? new ModelProvider() : requireProvider(id);
        BeanUtils.copyProperties(input, provider, "apiKey");
        provider.setName(input.getName().trim());
        provider.setBaseUrl(input.getBaseUrl().trim().replaceAll("/+$", ""));
        // 编辑时空 Key 表示保留原密钥，避免管理端读取或回传密文。
        if (input.getApiKey() != null && !input.getApiKey().isBlank()) {
            provider.setApiKeyCiphertext(secretCipher.encrypt(input.getApiKey().trim()));
        }
        try {
            if (id == null) providerMapper.insert(provider); else providerMapper.updateById(provider);
        } catch (DuplicateKeyException exception) {
            throw new ApiException(PROVIDER_EXISTS, HttpStatus.CONFLICT, "服务商名称已存在");
        }
        return view(provider);
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public ModelView saveModel(Long id, long providerId, ModelInput input) {
        requireProvider(providerId);
        ModelConfig model = id == null ? new ModelConfig() : requireModel(id);
        if (id != null && !model.getProviderId().equals(providerId)) {
            throw new ApiException(VALIDATION, HttpStatus.BAD_REQUEST, "模型不属于该服务商");
        }
        BeanUtils.copyProperties(input, model);
        model.setProviderId(providerId);
        model.setModelName(input.getModelName().trim());
        model.setDisplayName(input.getDisplayName().trim());
        if (input.getDefaultModel()) {
            // 产品只允许一个全局默认模型，切换时清除其他服务商下的默认标记。
            modelMapper.update(null, new LambdaUpdateWrapper<ModelConfig>().set(ModelConfig::isDefaultModel, false));
        }
        try {
            if (id == null) modelMapper.insert(model); else modelMapper.updateById(model);
        } catch (DuplicateKeyException exception) {
            throw new ApiException(MODEL_EXISTS, HttpStatus.CONFLICT, "该服务商下模型名称已存在");
        }
        return ModelView.from(model);
    }

    @Override
    public ConnectionTest testModel(long providerId, long modelId) {
        ModelProvider provider = requireProvider(providerId);
        ModelConfig model = requireModel(modelId);
        if (!model.getProviderId().equals(providerId)) {
            throw new ApiException(VALIDATION, HttpStatus.BAD_REQUEST, "模型不属于该服务商");
        }
        long startedAt = System.nanoTime();
        try {
            String reply = chatModelFactory.create(provider, model).call(new Prompt("Reply with OK only."))
                    .getResult().getOutput().getText();
            return new ConnectionTest((System.nanoTime() - startedAt) / 1_000_000, reply);
        } catch (ApiException exception) {
            throw exception;
        } catch (Exception exception) {
            log.error("Model connection test failed: providerId={}, modelId={}", providerId, modelId, exception);
            throw new ApiException(MODEL_CONNECTION_FAILED, HttpStatus.BAD_GATEWAY, "模型连接测试失败");
        }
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
        if (provider == null) throw new ApiException(MODEL_NOT_FOUND, HttpStatus.NOT_FOUND, "模型服务商不存在");
        return provider;
    }

    private ModelConfig requireModel(long id) {
        ModelConfig model = modelMapper.selectById(id);
        if (model == null) throw new ApiException(MODEL_NOT_FOUND, HttpStatus.NOT_FOUND, "模型不存在");
        return model;
    }

    private void validateUrl(String rawUrl) {
        try {
            URI uri = URI.create(rawUrl.trim());
            if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) || uri.getHost() == null) throw new IllegalArgumentException();
        } catch (IllegalArgumentException exception) {
            throw new ApiException(VALIDATION, HttpStatus.BAD_REQUEST, "Base URL 必须是有效的 HTTP(S) 地址");
        }
    }

}
