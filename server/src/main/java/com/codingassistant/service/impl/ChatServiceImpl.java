package com.codingassistant.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.codingassistant.common.ApiException;
import com.codingassistant.config.AiChatModelFactory;
import com.codingassistant.entity.ChatMessage;
import com.codingassistant.entity.CodeExecution;
import com.codingassistant.entity.Conversation;
import com.codingassistant.entity.ModelConfig;
import com.codingassistant.entity.ModelProvider;
import com.codingassistant.mapper.ChatMessageMapper;
import com.codingassistant.mapper.CodeExecutionMapper;
import com.codingassistant.mapper.ConversationMapper;
import com.codingassistant.mapper.ModelConfigMapper;
import com.codingassistant.mapper.ModelProviderMapper;
import com.codingassistant.service.ChatService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.core.publisher.Flux;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.codingassistant.common.BusinessConstants.ErrorCode.CONVERSATION_NOT_FOUND;
import static com.codingassistant.common.BusinessConstants.ErrorCode.MODEL_NOT_FOUND;
import static com.codingassistant.common.BusinessConstants.ErrorCode.VALIDATION;
import static com.codingassistant.common.BusinessConstants.MessageRole.ASSISTANT;
import static com.codingassistant.common.BusinessConstants.MessageRole.USER;
import static com.codingassistant.common.BusinessConstants.MessageStatus.CANCELLED;
import static com.codingassistant.common.BusinessConstants.MessageStatus.COMPLETED;
import static com.codingassistant.common.BusinessConstants.MessageStatus.FAILED;
import static com.codingassistant.common.BusinessConstants.MessageStatus.GENERATING;

@Slf4j
@Service
public class ChatServiceImpl implements ChatService {

    // 第一版按消息条数限制上下文，后续有真实 Token 统计后再切换为 Token 窗口。
    private static final int CONTEXT_MESSAGE_LIMIT = 20;
    private final ConversationMapper conversationMapper;
    private final ChatMessageMapper messageMapper;
    private final CodeExecutionMapper executionMapper;
    private final ModelConfigMapper modelMapper;
    private final ModelProviderMapper providerMapper;
    private final AiChatModelFactory chatModelFactory;
    private final TransactionTemplate transactionTemplate;

    public ChatServiceImpl(ConversationMapper conversationMapper, ChatMessageMapper messageMapper,
                           CodeExecutionMapper executionMapper,
                           ModelConfigMapper modelMapper, ModelProviderMapper providerMapper,
                           AiChatModelFactory chatModelFactory, PlatformTransactionManager transactionManager) {
        this.conversationMapper = conversationMapper;
        this.messageMapper = messageMapper;
        this.executionMapper = executionMapper;
        this.modelMapper = modelMapper;
        this.providerMapper = providerMapper;
        this.chatModelFactory = chatModelFactory;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public Flux<StreamEvent> stream(Long conversationId, long modelId, String rawContent) {
        long userId = StpUtil.getLoginIdAsLong();
        ModelConfig model = requireEnabledModel(modelId);
        ModelProvider provider = requireEnabledProvider(model.getProviderId());
        OpenAiChatModel chatModel = chatModelFactory.create(provider, model);
        String content = rawContent.trim();
        // Flux 在方法返回后才开始订阅，因此不能直接用响应式方法上的 @Transactional 包 JDBC 写入。
        // 这里用同步事务保证会话、用户消息和占位助手消息要么全部写入，要么全部回滚。
        PreparedMessages prepared = transactionTemplate.execute(status -> {
            Conversation conversation = prepareConversation(conversationId, userId, modelId, content);
            ChatMessage userMessage = insertMessage(conversation.getId(), USER, content, COMPLETED);
            ChatMessage assistantMessage = insertMessage(conversation.getId(), ASSISTANT, "", GENERATING);
            return new PreparedMessages(conversation, userMessage, assistantMessage);
        });
        if (prepared == null) throw new IllegalStateException("创建会话失败");
        return streamReply(chatModel, model, prepared);
    }

    @Override
    public Flux<StreamEvent> regenerate(long conversationId) {
        long userId = StpUtil.getLoginIdAsLong();
        Conversation conversation = requireOwnedConversation(conversationId, userId);
        if (conversation.getModelId() == null) {
            throw new ApiException(VALIDATION, HttpStatus.BAD_REQUEST, "当前会话未记录可用模型");
        }
        ModelConfig model = requireEnabledModel(conversation.getModelId());
        ModelProvider provider = requireEnabledProvider(model.getProviderId());
        OpenAiChatModel chatModel = chatModelFactory.create(provider, model);

        // 重用原助手消息 ID，避免已建立的代码运行记录外键失效。
        PreparedMessages prepared = transactionTemplate.execute(status -> prepareRegeneration(conversation));
        if (prepared == null) throw new IllegalStateException("创建重新生成任务失败");
        return streamReply(chatModel, model, prepared);
    }

    private Flux<StreamEvent> streamReply(OpenAiChatModel chatModel, ModelConfig model, PreparedMessages prepared) {
        Conversation conversation = prepared.conversation();
        ChatMessage userMessage = prepared.userMessage();
        ChatMessage assistantMessage = prepared.assistantMessage();
        List<Message> context = promptMessages(conversation.getId());
        StringBuilder answer = new StringBuilder();
        AtomicBoolean finished = new AtomicBoolean();

        // 延迟到订阅时调用模型，连接创建阶段的异常也能进入统一失败收尾。
        Flux<StreamEvent> deltas = Flux.defer(() -> chatModel.stream(new Prompt(context)))
                .mapNotNull(response -> response.getResult() == null ? null : response.getResult().getOutput().getText())
                .filter(delta -> !delta.isEmpty())
                .map(delta -> {
                    answer.append(delta);
                    return event("delta", Map.of("content", delta));
                });

        // meta 先返回持久化 ID；delta 只传增量；终态事件发出前先落库，刷新页面不会丢失结果。
        return Flux.concat(
                        Flux.just(event("meta", Map.of(
                                "conversationId", conversation.getId(),
                                "userMessageId", userMessage.getId(),
                                "assistantMessageId", assistantMessage.getId(),
                                "model", model.getDisplayName()))),
                        deltas,
                        Flux.defer(() -> {
                            finished.set(true);
                            updateMessage(assistantMessage.getId(), answer.toString(), COMPLETED, null);
                            return Flux.just(event("done", Map.of("messageId", assistantMessage.getId())));
                        }))
                .onErrorResume(exception -> {
                    finished.set(true);
                    // 不记录提示词和密钥，只保留定位模型、会话和消息所需的标识。
                    log.error("Model stream failed: modelId={}, conversationId={}, assistantMessageId={}",
                            model.getId(), conversation.getId(), assistantMessage.getId(), exception);
                    updateMessage(assistantMessage.getId(), answer.toString(), FAILED, "模型生成失败");
                    return Flux.just(event("error", Map.of(
                            "messageId", assistantMessage.getId(),
                            "message", "模型生成失败，请稍后重试")));
                })
                .doOnCancel(() -> {
                    // 浏览器 AbortController 会取消订阅，保留已生成内容并记录 CANCELLED。
                    if (finished.compareAndSet(false, true)) {
                        updateMessage(assistantMessage.getId(), answer.toString(), CANCELLED, null);
                    }
                });
    }

    @Override
    public ConversationSummary renameConversation(long conversationId, String rawTitle) {
        Conversation conversation = requireOwnedConversation(conversationId, StpUtil.getLoginIdAsLong());
        conversation.setTitle(rawTitle.trim());
        conversation.setUpdatedAt(LocalDateTime.now());
        conversationMapper.updateById(conversation);
        return new ConversationSummary(conversation.getId(), conversation.getModelId(),
                conversation.getTitle(), conversation.getUpdatedAt());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteConversation(long conversationId) {
        Conversation conversation = requireOwnedConversation(conversationId, StpUtil.getLoginIdAsLong());
        List<Long> messageIds = messageMapper.selectList(new LambdaQueryWrapper<ChatMessage>()
                        .eq(ChatMessage::getConversationId, conversation.getId()))
                .stream().map(ChatMessage::getId).toList();
        // 数据库外键未配置级联删除，必须按运行记录、消息、会话的顺序删除。
        if (!messageIds.isEmpty()) {
            executionMapper.delete(new LambdaQueryWrapper<CodeExecution>()
                    .in(CodeExecution::getMessageId, messageIds));
        }
        messageMapper.delete(new LambdaQueryWrapper<ChatMessage>()
                .eq(ChatMessage::getConversationId, conversation.getId()));
        conversationMapper.deleteById(conversation.getId());
    }

    @Override
    public List<ConversationSummary> listConversations() {
        return conversationMapper.selectList(new LambdaQueryWrapper<Conversation>()
                        .eq(Conversation::getUserId, StpUtil.getLoginIdAsLong())
                        .orderByDesc(Conversation::getUpdatedAt))
                .stream()
                .map(conversation -> new ConversationSummary(conversation.getId(), conversation.getModelId(),
                        conversation.getTitle(), conversation.getUpdatedAt()))
                .toList();
    }

    @Override
    public ConversationDetail getConversation(long conversationId) {
        Conversation conversation = requireOwnedConversation(conversationId, StpUtil.getLoginIdAsLong());
        List<MessageView> messages = messageMapper.selectList(new LambdaQueryWrapper<ChatMessage>()
                        .eq(ChatMessage::getConversationId, conversationId)
                        .orderByAsc(ChatMessage::getId))
                .stream()
                .map(message -> new MessageView(message.getId(), message.getRole(), message.getContent(),
                        message.getStatus(), message.getErrorMessage(), message.getCreatedAt()))
                .toList();
        return new ConversationDetail(conversation.getId(), conversation.getModelId(), conversation.getTitle(), messages);
    }

    private Conversation prepareConversation(Long conversationId, long userId, long modelId, String content) {
        if (conversationId == null) {
            Conversation conversation = new Conversation();
            conversation.setUserId(userId);
            conversation.setModelId(modelId);
            conversation.setTitle(content.length() <= 50 ? content : content.substring(0, 50));
            conversationMapper.insert(conversation);
            return conversation;
        }
        Conversation conversation = requireOwnedConversation(conversationId, userId);
        conversation.setModelId(modelId);
        conversation.setUpdatedAt(LocalDateTime.now());
        conversationMapper.updateById(conversation);
        return conversation;
    }

    private PreparedMessages prepareRegeneration(Conversation conversation) {
        List<ChatMessage> latest = messageMapper.selectList(new LambdaQueryWrapper<ChatMessage>()
                .eq(ChatMessage::getConversationId, conversation.getId())
                .orderByDesc(ChatMessage::getId)
                .last("LIMIT 2"));
        if (latest.size() < 2 || !ASSISTANT.equals(latest.get(0).getRole())
                || !USER.equals(latest.get(1).getRole())) {
            throw new ApiException(VALIDATION, HttpStatus.BAD_REQUEST, "当前会话没有可重新生成的回复");
        }
        ChatMessage assistant = latest.get(0);
        if (GENERATING.equals(assistant.getStatus())) {
            throw new ApiException(VALIDATION, HttpStatus.BAD_REQUEST, "当前回复仍在生成中");
        }
        updateMessage(assistant.getId(), "", GENERATING, null);
        conversation.setUpdatedAt(LocalDateTime.now());
        conversationMapper.updateById(conversation);
        assistant.setContent("");
        assistant.setStatus(GENERATING);
        assistant.setErrorMessage(null);
        return new PreparedMessages(conversation, latest.get(1), assistant);
    }

    private Conversation requireOwnedConversation(long id, long userId) {
        Conversation conversation = conversationMapper.selectOne(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getId, id)
                .eq(Conversation::getUserId, userId));
        if (conversation == null) throw new ApiException(CONVERSATION_NOT_FOUND, HttpStatus.NOT_FOUND, "会话不存在");
        return conversation;
    }

    private ModelConfig requireEnabledModel(long id) {
        ModelConfig model = modelMapper.selectOne(new LambdaQueryWrapper<ModelConfig>()
                .eq(ModelConfig::getId, id)
                .eq(ModelConfig::isEnabled, true));
        if (model == null) throw new ApiException(MODEL_NOT_FOUND, HttpStatus.NOT_FOUND, "模型不存在或未启用");
        return model;
    }

    private ModelProvider requireEnabledProvider(long id) {
        ModelProvider provider = providerMapper.selectOne(new LambdaQueryWrapper<ModelProvider>()
                .eq(ModelProvider::getId, id)
                .eq(ModelProvider::isEnabled, true));
        if (provider == null) throw new ApiException(MODEL_NOT_FOUND, HttpStatus.NOT_FOUND, "模型服务商不存在或未启用");
        return provider;
    }

    private ChatMessage insertMessage(long conversationId, String role, String content, String status) {
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversationId);
        message.setRole(role);
        message.setContent(content);
        message.setStatus(status);
        messageMapper.insert(message);
        return message;
    }

    private List<Message> promptMessages(long conversationId) {
        // SQL 先倒序取最近 N 条以避免全表加载，再恢复为模型需要的时间正序。
        List<ChatMessage> stored = new ArrayList<>(messageMapper.selectList(new LambdaQueryWrapper<ChatMessage>()
                .eq(ChatMessage::getConversationId, conversationId)
                .eq(ChatMessage::getStatus, COMPLETED)
                .in(ChatMessage::getRole, USER, ASSISTANT)
                .orderByDesc(ChatMessage::getId)
                .last("LIMIT " + CONTEXT_MESSAGE_LIMIT)));
        Collections.reverse(stored);
        return stored.stream()
                .map(message -> USER.equals(message.getRole())
                        ? (Message) new UserMessage(message.getContent())
                        : new AssistantMessage(message.getContent()))
                .toList();
    }

    private void updateMessage(long id, String content, String status, String errorMessage) {
        ChatMessage message = new ChatMessage();
        message.setId(id);
        message.setContent(content);
        message.setStatus(status);
        message.setErrorMessage(errorMessage);
        messageMapper.updateById(message);
    }

    private StreamEvent event(String name, Map<String, Object> data) {
        return new StreamEvent(name, data);
    }

    private record PreparedMessages(Conversation conversation, ChatMessage userMessage, ChatMessage assistantMessage) {
    }
}
