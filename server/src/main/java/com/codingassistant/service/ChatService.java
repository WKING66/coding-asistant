package com.codingassistant.service;

import reactor.core.publisher.Flux;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public interface ChatService {
    /** 创建或继续会话，并按 meta、delta、done/error 的顺序输出事件。 */
    Flux<StreamEvent> stream(Long conversationId, long modelId, String content);

    /** 只返回当前登录用户的会话。 */
    List<ConversationSummary> listConversations();

    /** 查询当前登录用户拥有的会话及消息。 */
    ConversationDetail getConversation(long conversationId);

    record StreamEvent(String event, Map<String, Object> data) {
    }

    record ConversationSummary(Long id, Long modelId, String title, LocalDateTime updatedAt) {
    }

    record MessageView(Long id, String role, String content, String status, String errorMessage,
                       LocalDateTime createdAt) {
    }

    record ConversationDetail(Long id, Long modelId, String title, List<MessageView> messages) {
    }
}
