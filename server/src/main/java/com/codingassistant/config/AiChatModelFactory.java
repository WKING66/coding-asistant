package com.codingassistant.config;

import com.openai.core.Timeout;
import com.codingassistant.common.ApiException;
import com.codingassistant.entity.ModelConfig;
import com.codingassistant.entity.ModelProvider;
import com.codingassistant.util.SecretCipher;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Duration;

import static com.codingassistant.common.BusinessConstants.ErrorCode.PROVIDER_KEY_MISSING;
import static com.codingassistant.common.BusinessConstants.ProviderType.OLLAMA;

/**
 * 根据数据库中的服务商和模型配置创建独立客户端，避免把动态密钥写入 Spring 全局配置。
 */
@Component
public class AiChatModelFactory {

    private final SecretCipher secretCipher;

    public AiChatModelFactory(SecretCipher secretCipher) {
        this.secretCipher = secretCipher;
    }

    public OpenAiChatModel create(ModelProvider provider, ModelConfig model) {
        String apiKey = provider.getApiKeyCiphertext() == null ? "" : secretCipher.decrypt(provider.getApiKeyCiphertext());
        if (apiKey.isBlank() && !OLLAMA.equals(provider.getProviderType())) {
            throw new ApiException(PROVIDER_KEY_MISSING, HttpStatus.SERVICE_UNAVAILABLE, "模型服务商尚未配置 API Key");
        }

        OpenAiChatOptions.Builder options = OpenAiChatOptions.builder()
                .baseUrl(provider.getBaseUrl())
                .apiKey(apiKey.isBlank() ? "ollama" : apiKey)
                .model(model.getModelName())
                .maxRetries(0)
                .timeout(Duration.ofSeconds(model.getReadTimeoutSeconds()));
        if (model.getTemperature() != null) options.temperature(model.getTemperature());
        if (model.getMaxOutputTokens() != null) options.maxTokens(model.getMaxOutputTokens());

        // Spring AI 的 timeout 是请求级配置；底层 OpenAI SDK 还需分别设置连接和读写超时。
        Timeout timeout = Timeout.builder()
                .connect(Duration.ofSeconds(model.getConnectTimeoutSeconds()))
                .read(Duration.ofSeconds(model.getReadTimeoutSeconds()))
                .write(Duration.ofSeconds(model.getReadTimeoutSeconds()))
                .request(Duration.ofSeconds(model.getReadTimeoutSeconds()))
                .build();
        return OpenAiChatModel.builder()
                .options(options.build())
                .httpClientBuilderCustomizer(builder -> builder.timeout(timeout))
                .build();
    }
}
