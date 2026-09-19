package com.codingassistant.controller;

import com.codingassistant.service.ChatService;
import org.junit.jupiter.api.Test;
import org.springframework.http.codec.ServerSentEvent;
import reactor.core.publisher.Flux;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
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
}
