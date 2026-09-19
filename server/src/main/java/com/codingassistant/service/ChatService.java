package com.codingassistant.service;

import reactor.core.publisher.Flux;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public interface ChatService {
    Flux<StreamEvent> stream(Long conversationId, long modelId, String content);
    List<ConversationSummary> listConversations();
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
