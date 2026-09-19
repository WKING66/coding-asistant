package com.codingassistant.controller;

import com.codingassistant.common.ApiResponse;
import com.codingassistant.service.ChatService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/conversations")
@Tag(name = "AI 对话")
@SecurityRequirement(name = "bearerAuth")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @GetMapping
    @Operation(summary = "查询当前用户会话")
    public ApiResponse<List<ChatService.ConversationSummary>> list() {
        return ApiResponse.ok(chatService.listConversations());
    }

    @GetMapping("/{id}")
    @Operation(summary = "查询会话及消息")
    public ApiResponse<ChatService.ConversationDetail> get(@PathVariable @Min(1) long id) {
        return ApiResponse.ok(chatService.getConversation(id));
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "发送消息并流式生成回复")
    public Flux<ServerSentEvent<Map<String, Object>>> stream(@Valid @RequestBody StreamRequest request) {
        return chatService.stream(request.conversationId(), request.modelId(), request.content())
                .map(event -> ServerSentEvent.<Map<String, Object>>builder(event.data()).event(event.event()).build());
    }

    public record StreamRequest(
            @Min(1) Long conversationId,
            @Min(1) long modelId,
            @NotBlank @Size(max = 20_000) String content) {
    }
}
