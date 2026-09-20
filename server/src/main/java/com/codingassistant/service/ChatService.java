package com.codingassistant.service;

import com.codingassistant.common.BusinessConstants;
import io.swagger.v3.oas.annotations.media.Schema;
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

    /** 重命名当前用户拥有的会话。 */
    ConversationSummary renameConversation(long conversationId, String title);

    /** 删除当前用户拥有的会话及其消息。 */
    void deleteConversation(long conversationId);

    /** 使用原模型和原上下文覆盖生成最后一条助手回复。 */
    Flux<StreamEvent> regenerate(long conversationId);

    record StreamEvent(String event, Map<String, Object> data) {
    }

    record ConversationSummary(
            @Schema(description = "会话 ID") Long id,
            @Schema(description = "最近一次使用的模型 ID") Long modelId,
            @Schema(description = "会话标题") String title,
            @Schema(description = "最后更新时间") LocalDateTime updatedAt) {
    }

    record MessageView(
                       @Schema(description = "消息 ID") Long id,
                       @Schema(description = "消息角色", allowableValues = {BusinessConstants.MessageRole.USER, BusinessConstants.MessageRole.ASSISTANT}) String role,
                       @Schema(description = "消息原始 Markdown 内容") String content,
                       @Schema(description = "生成状态", allowableValues = {BusinessConstants.MessageStatus.GENERATING, BusinessConstants.MessageStatus.COMPLETED, BusinessConstants.MessageStatus.FAILED, BusinessConstants.MessageStatus.CANCELLED}) String status,
                       @Schema(description = "失败原因；非失败消息不返回") String errorMessage,
                       @Schema(description = "创建时间") LocalDateTime createdAt) {
    }

    record ConversationDetail(
            @Schema(description = "会话 ID") Long id,
            @Schema(description = "最近一次使用的模型 ID") Long modelId,
            @Schema(description = "会话标题") String title,
            @Schema(description = "按创建顺序排列的消息") List<MessageView> messages) {
    }
}
