package com.codingassistant.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.codingassistant.common.ApiException;
import com.codingassistant.config.CodeRunnerClient;
import com.codingassistant.entity.ChatMessage;
import com.codingassistant.entity.CodeExecution;
import com.codingassistant.entity.Conversation;
import com.codingassistant.mapper.ChatMessageMapper;
import com.codingassistant.mapper.CodeExecutionMapper;
import com.codingassistant.mapper.ConversationMapper;
import com.codingassistant.util.MarkdownCodeBlockParser;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CodeExecutionServiceImplTest {

    @Test
    void executesOnlyPersistedAssistantCodeAfterOwnershipCheck() {
        ChatMessageMapper messageMapper = mock(ChatMessageMapper.class);
        ConversationMapper conversationMapper = mock(ConversationMapper.class);
        CodeExecutionMapper executionMapper = mock(CodeExecutionMapper.class);
        CodeRunnerClient runnerClient = mock(CodeRunnerClient.class);
        ChatMessage message = message("ASSISTANT", "COMPLETED", "```python\nprint('from-db')\n```");
        Conversation conversation = new Conversation();
        conversation.setId(12L);

        when(messageMapper.selectById(32L)).thenReturn(message);
        when(conversationMapper.selectOne(any())).thenReturn(conversation);
        doAnswer(invocation -> {
            invocation.<CodeExecution>getArgument(0).setId(8L);
            return 1;
        }).when(executionMapper).insert(any(CodeExecution.class));
        when(runnerClient.run("python", "print('from-db')\n"))
                .thenReturn(new CodeRunnerClient.RunnerResult("ok\n", "", 0, 20, false, false));
        CodeExecutionServiceImpl service = new CodeExecutionServiceImpl(messageMapper, conversationMapper,
                executionMapper, new MarkdownCodeBlockParser(), runnerClient);

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(7L);
            var result = service.execute(32L, 0);

            assertThat(result.id()).isEqualTo(8L);
            assertThat(result.status()).isEqualTo("SUCCEEDED");
            verify(runnerClient).run("python", "print('from-db')\n");
        }
    }

    @Test
    void rejectsMessagesNotOwnedByCurrentUserBeforeCallingRunner() {
        ChatMessageMapper messageMapper = mock(ChatMessageMapper.class);
        ConversationMapper conversationMapper = mock(ConversationMapper.class);
        CodeExecutionMapper executionMapper = mock(CodeExecutionMapper.class);
        CodeRunnerClient runnerClient = mock(CodeRunnerClient.class);
        when(messageMapper.selectById(32L)).thenReturn(message("ASSISTANT", "COMPLETED", "```java\nclass Main {}\n```"));
        when(conversationMapper.selectOne(any())).thenReturn(null);
        CodeExecutionServiceImpl service = new CodeExecutionServiceImpl(messageMapper, conversationMapper,
                executionMapper, new MarkdownCodeBlockParser(), runnerClient);

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(9L);

            assertThatThrownBy(() -> service.execute(32L, 0))
                    .isInstanceOf(ApiException.class)
                    .hasMessage("可运行的助手消息不存在");
            verify(runnerClient, never()).run(any(), any());
            verify(executionMapper, never()).insert(any(CodeExecution.class));
        }
    }

    private ChatMessage message(String role, String status, String content) {
        ChatMessage message = new ChatMessage();
        message.setId(32L);
        message.setConversationId(12L);
        message.setRole(role);
        message.setStatus(status);
        message.setContent(content);
        return message;
    }
}
