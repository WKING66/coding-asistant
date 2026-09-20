package com.codingassistant.controller;

import com.codingassistant.common.ApiResponse;
import com.codingassistant.service.CodeExecutionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/code-executions")
@Tag(name = "代码运行")
@SecurityRequirement(name = "bearerAuth")
public class CodeExecutionController {

    private final CodeExecutionService executionService;

    public CodeExecutionController(CodeExecutionService executionService) {
        this.executionService = executionService;
    }

    @PostMapping
    @Operation(
            summary = "运行 AI 原始代码块",
            description = "请求不接收代码或命令。服务端校验消息归属、角色和状态后，从持久化 Markdown 重新提取原始代码。")
    public ApiResponse<CodeExecutionService.ExecutionView> execute(@Valid @RequestBody ExecuteRequest request) {
        return ApiResponse.ok(executionService.execute(request.messageId(), request.codeBlockIndex()));
    }

    @GetMapping("/{id}")
    @Operation(summary = "查询运行记录", description = "仅能查询当前用户自己的运行记录。")
    public ApiResponse<CodeExecutionService.ExecutionView> get(
            @Parameter(description = "运行记录 ID", example = "8") @PathVariable @Min(1) long id) {
        return ApiResponse.ok(executionService.get(id));
    }

    @GetMapping
    @Operation(summary = "查询会话运行记录", description = "按创建顺序返回当前用户指定会话的全部运行记录。")
    public ApiResponse<List<CodeExecutionService.ExecutionView>> list(
            @Parameter(description = "会话 ID", example = "12") @RequestParam @Min(1) long conversationId) {
        return ApiResponse.ok(executionService.listForConversation(conversationId));
    }

    public record ExecuteRequest(
            @Schema(description = "已完成的助手消息 ID", example = "32") @Min(1) long messageId,
            @Schema(description = "Markdown 代码块序号，从 0 开始", example = "0") @Min(0) int codeBlockIndex) {
    }
}
