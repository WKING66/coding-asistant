package com.codingassistant.controller;

import com.codingassistant.service.ChatService;
import org.junit.jupiter.api.Test;
import org.springframework.http.codec.ServerSentEvent;
import reactor.core.publisher.Flux;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatControllerTest {

    @Test
    void mapsServiceEventsToNamedServerSentEvents() {
        ChatService service = mock(ChatService.class);
        when(service.stream(null, 1L, "hello"))
                .thenReturn(Flux.just(new ChatService.StreamEvent("delta", Map.of("content", "hi"))));
        ChatController controller = new ChatController(service);

        ServerSentEvent<Map<String, Object>> event = controller
                .stream(new ChatController.StreamRequest(null, 1L, "hello"))
                .blockFirst();

        assertThat(event).isNotNull();
        assertThat(event.event()).isEqualTo("delta");
        assertThat(event.data()).containsEntry("content", "hi");
    }

    @Test
    void mapsRegenerationEventsAndDelegatesConversationChanges() {
        ChatService service = mock(ChatService.class);
        ChatService.ConversationSummary renamed = new ChatService.ConversationSummary(12L, 1L, "new title", null);
        when(service.renameConversation(12L, "new title")).thenReturn(renamed);
        when(service.regenerate(12L))
                .thenReturn(Flux.just(new ChatService.StreamEvent("done", Map.of("messageId", 32L))));
        ChatController controller = new ChatController(service);

        assertThat(controller.rename(12L, new ChatController.RenameRequest("new title")).data()).isEqualTo(renamed);
        ServerSentEvent<Map<String, Object>> event = controller.regenerate(12L).blockFirst();
        controller.delete(12L);

        assertThat(event).isNotNull();
        assertThat(event.event()).isEqualTo("done");
        verify(service).deleteConversation(12L);
    }
}
