package com.codingassistant.controller;

import com.codingassistant.common.ApiResponse;
import com.codingassistant.service.ChatService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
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
    @Operation(summary = "查询当前用户会话", description = "只返回当前用户的会话，并按最后更新时间倒序排列。")
    public ApiResponse<List<ChatService.ConversationSummary>> list() {
        return ApiResponse.ok(chatService.listConversations());
    }

    @GetMapping("/{id}")
    @Operation(summary = "查询会话及消息", description = "返回当前用户拥有的会话及按创建顺序排列的持久化消息。")
    public ApiResponse<ChatService.ConversationDetail> get(
            @Parameter(description = "会话 ID", example = "12") @PathVariable @Min(1) long id) {
        return ApiResponse.ok(chatService.getConversation(id));
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(
            summary = "发送消息并流式生成回复",
            description = "新会话不传 conversationId。事件顺序为 meta、多个 delta、done；失败时以 error 结束。客户端取消请求即停止生成。")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "200",
            description = "text/event-stream：meta 建立消息 ID，delta 返回增量文本，done/error 表示终态")
    public Flux<ServerSentEvent<Map<String, Object>>> stream(@Valid @RequestBody StreamRequest request) {
        return chatService.stream(request.conversationId(), request.modelId(), request.content())
                .map(event -> ServerSentEvent.<Map<String, Object>>builder(event.data()).event(event.event()).build());
    }

    public record StreamRequest(
            @Schema(description = "已有会话 ID；新建会话时不传", example = "12", nullable = true)
            @Min(1) Long conversationId,
            @Schema(description = "GET /api/models 返回的已启用模型 ID", example = "1")
            @Min(1) long modelId,
            @Schema(description = "用户消息正文，最长 20000 字符", example = "请用 Java 实现快速排序")
            @NotBlank @Size(max = 20_000) String content) {
    }
}
