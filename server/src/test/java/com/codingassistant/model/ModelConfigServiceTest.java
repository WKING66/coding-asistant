package com.codingassistant.model;

import com.codingassistant.model.mapper.ModelConfigMapper;
import com.codingassistant.model.mapper.ModelProviderMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.junit.jupiter.api.Test;
import org.apache.ibatis.builder.MapperBuilderAssistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ModelConfigServiceTest {
    @Test
    void copiesModelInputWithoutLosingDefaultFlag() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "test");
        assistant.setCurrentNamespace("test");
        TableInfoHelper.initTableInfo(assistant, ModelConfig.class);
        ModelProviderMapper providerMapper = mock(ModelProviderMapper.class);
        ModelConfigMapper modelMapper = mock(ModelConfigMapper.class);
        when(providerMapper.selectById(1L)).thenReturn(new ModelProvider());
        ModelConfigService service = new ModelConfigService(providerMapper, modelMapper,
                new SecretCipher("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="));
        ModelConfigService.ModelInput input = new ModelConfigService.ModelInput();
        input.setModelName(" gpt-test ");
        input.setDisplayName(" Test Model ");
        input.setTemperature(0.5);
        input.setMaxOutputTokens(1024);
        input.setConnectTimeoutSeconds(10);
        input.setReadTimeoutSeconds(120);
        input.setEnabled(true);
        input.setDefaultModel(true);

        ModelConfigService.ModelView result = service.saveModel(null, 1L, input);

        assertThat(result.getModelName()).isEqualTo("gpt-test");
        assertThat(result.getDisplayName()).isEqualTo("Test Model");
        assertThat(result.isDefaultModel()).isTrue();
        assertThat(result.isEnabled()).isTrue();
    }
}
