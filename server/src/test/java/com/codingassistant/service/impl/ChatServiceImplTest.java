package com.codingassistant.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.codingassistant.config.AiChatModelFactory;
import com.codingassistant.entity.ChatMessage;
import com.codingassistant.entity.Conversation;
import com.codingassistant.entity.ModelConfig;
import com.codingassistant.entity.ModelProvider;
import com.codingassistant.mapper.ChatMessageMapper;
import com.codingassistant.mapper.CodeExecutionMapper;
import com.codingassistant.mapper.ConversationMapper;
import com.codingassistant.mapper.ModelConfigMapper;
import com.codingassistant.mapper.ModelProviderMapper;
import com.codingassistant.service.ChatService;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import reactor.core.publisher.Flux;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatServiceImplTest {

    @Test
    void regenerationReusesAssistantMessageWithoutDuplicatingUserMessage() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), ChatMessage.class);
        ConversationMapper conversationMapper = mock(ConversationMapper.class);
        ChatMessageMapper messageMapper = mock(ChatMessageMapper.class);
        CodeExecutionMapper executionMapper = mock(CodeExecutionMapper.class);
        ModelConfigMapper modelMapper = mock(ModelConfigMapper.class);
        ModelProviderMapper providerMapper = mock(ModelProviderMapper.class);
        AiChatModelFactory modelFactory = mock(AiChatModelFactory.class);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        OpenAiChatModel chatModel = mock(OpenAiChatModel.class);
        when(transactionManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));

        Conversation conversation = new Conversation();
        conversation.setId(12L);
        conversation.setUserId(7L);
        conversation.setModelId(1L);
        ModelConfig model = new ModelConfig();
        model.setId(1L);
        model.setProviderId(2L);
        model.setEnabled(true);
        model.setDisplayName("Test model");
        ModelProvider provider = new ModelProvider();
        provider.setId(2L);
        provider.setEnabled(true);
        ChatMessage assistant = message(32L, "ASSISTANT", "old answer", "COMPLETED");
        ChatMessage user = message(31L, "USER", "question", "COMPLETED");

        when(conversationMapper.selectOne(any())).thenReturn(conversation);
        when(modelMapper.selectOne(any())).thenReturn(model);
        when(providerMapper.selectOne(any())).thenReturn(provider);
        when(modelFactory.create(provider, model)).thenReturn(chatModel);
        when(messageMapper.selectList(any()))
                .thenReturn(List.of(assistant, user))
                .thenReturn(List.of(user));
        when(chatModel.stream(any(Prompt.class))).thenReturn(Flux.empty());

        ChatServiceImpl service = new ChatServiceImpl(conversationMapper, messageMapper, executionMapper, modelMapper,
                providerMapper, modelFactory, transactionManager);
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(7L);
            List<ChatService.StreamEvent> events = service.regenerate(12L).collectList().block();

            assertThat(events).isNotNull();
            assertThat(events).extracting(ChatService.StreamEvent::event).containsExactly("meta", "done");
            assertThat(events.getFirst().data()).containsEntry("assistantMessageId", 32L);
            verify(messageMapper, never()).insert(any(ChatMessage.class));
        }
    }

    private ChatMessage message(long id, String role, String content, String status) {
        ChatMessage message = new ChatMessage();
        message.setId(id);
        message.setConversationId(12L);
        message.setRole(role);
        message.setContent(content);
        message.setStatus(status);
        return message;
    }
}
