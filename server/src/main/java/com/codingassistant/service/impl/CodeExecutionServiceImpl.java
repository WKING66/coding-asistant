package com.codingassistant.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.codingassistant.common.ApiException;
import com.codingassistant.config.CodeRunnerClient;
import com.codingassistant.entity.ChatMessage;
import com.codingassistant.entity.CodeExecution;
import com.codingassistant.entity.Conversation;
import com.codingassistant.mapper.ChatMessageMapper;
import com.codingassistant.mapper.CodeExecutionMapper;
import com.codingassistant.mapper.ConversationMapper;
import com.codingassistant.service.CodeExecutionService;
import com.codingassistant.util.MarkdownCodeBlockParser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

import static com.codingassistant.common.BusinessConstants.CodeLanguage.*;
import static com.codingassistant.common.BusinessConstants.ErrorCode.CODE_INVALID;
import static com.codingassistant.common.BusinessConstants.ErrorCode.CONVERSATION_NOT_FOUND;
import static com.codingassistant.common.BusinessConstants.ErrorCode.EXECUTION_NOT_FOUND;
import static com.codingassistant.common.BusinessConstants.ExecutionStatus.*;
import static com.codingassistant.common.BusinessConstants.MessageRole.ASSISTANT;
import static com.codingassistant.common.BusinessConstants.MessageStatus.COMPLETED;

@Service
public class CodeExecutionServiceImpl implements CodeExecutionService {

    private static final int MAX_STORED_OUTPUT_CHARS = 1_000_000;
    private final ChatMessageMapper messageMapper;
    private final ConversationMapper conversationMapper;
    private final CodeExecutionMapper executionMapper;
    private final MarkdownCodeBlockParser codeBlockParser;
    private final CodeRunnerClient runnerClient;

    public CodeExecutionServiceImpl(ChatMessageMapper messageMapper, ConversationMapper conversationMapper,
                                    CodeExecutionMapper executionMapper, MarkdownCodeBlockParser codeBlockParser,
                                    CodeRunnerClient runnerClient) {
        this.messageMapper = messageMapper;
        this.conversationMapper = conversationMapper;
        this.executionMapper = executionMapper;
        this.codeBlockParser = codeBlockParser;
        this.runnerClient = runnerClient;
    }

    @Override
    public ExecutionView execute(long messageId, int codeBlockIndex) {
        long userId = StpUtil.getLoginIdAsLong();
        ChatMessage message = requireRunnableMessage(messageId, userId);
        List<MarkdownCodeBlockParser.CodeBlock> blocks = codeBlockParser.parse(message.getContent());
        if (codeBlockIndex >= blocks.size()) {
            throw new ApiException(EXECUTION_NOT_FOUND, HttpStatus.NOT_FOUND, "代码块不存在");
        }
        MarkdownCodeBlockParser.CodeBlock block = blocks.get(codeBlockIndex);
        String language = trustedLanguage(block.language());
        if (block.code().isBlank()) throw new ApiException(CODE_INVALID, HttpStatus.BAD_REQUEST, "代码块为空");

        CodeExecution execution = new CodeExecution();
        execution.setUserId(userId);
        execution.setMessageId(messageId);
        execution.setCodeBlockIndex(codeBlockIndex);
        execution.setLanguage(language);
        execution.setStatus(RUNNING);
        execution.setCreatedAt(LocalDateTime.now());
        executionMapper.insert(execution);

        try {
            CodeRunnerClient.RunnerResult result = runnerClient.run(language, block.code());
            execution.setStdout(limit(result.stdout()));
            execution.setStderr(limit(result.stderr()));
            execution.setExitCode(result.exitCode());
            execution.setDurationMs(result.durationMs());
            execution.setTimedOut(result.timedOut());
            execution.setStatus(result.timedOut() ? TIMED_OUT
                    : result.exitCode() != null && result.exitCode() == 0 && !result.outputLimited()
                    ? SUCCEEDED : FAILED);
            if (result.outputLimited()) execution.setStderr(append(execution.getStderr(), "输出超过限制，运行已终止"));
            execution.setFinishedAt(LocalDateTime.now());
            executionMapper.updateById(execution);
            return view(execution);
        } catch (ApiException exception) {
            execution.setStatus(FAILED);
            execution.setStderr("代码运行服务不可用");
            execution.setFinishedAt(LocalDateTime.now());
            executionMapper.updateById(execution);
            throw exception;
        }
    }

    @Override
    public ExecutionView get(long executionId) {
        CodeExecution execution = executionMapper.selectOne(new LambdaQueryWrapper<CodeExecution>()
                .eq(CodeExecution::getId, executionId)
                .eq(CodeExecution::getUserId, StpUtil.getLoginIdAsLong()));
        if (execution == null) throw new ApiException(EXECUTION_NOT_FOUND, HttpStatus.NOT_FOUND, "运行记录不存在");
        return view(execution);
    }

    @Override
    public List<ExecutionView> listForConversation(long conversationId) {
        long userId = StpUtil.getLoginIdAsLong();
        Conversation conversation = conversationMapper.selectOne(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getId, conversationId)
                .eq(Conversation::getUserId, userId));
        if (conversation == null) throw new ApiException(CONVERSATION_NOT_FOUND, HttpStatus.NOT_FOUND, "会话不存在");
        List<Long> messageIds = messageMapper.selectList(new LambdaQueryWrapper<ChatMessage>()
                        .eq(ChatMessage::getConversationId, conversationId)
                        .eq(ChatMessage::getRole, ASSISTANT))
                .stream().map(ChatMessage::getId).toList();
        if (messageIds.isEmpty()) return List.of();
        return executionMapper.selectList(new LambdaQueryWrapper<CodeExecution>()
                        .eq(CodeExecution::getUserId, userId)
                        .in(CodeExecution::getMessageId, messageIds)
                        .orderByAsc(CodeExecution::getId))
                .stream().map(this::view).toList();
    }

    private ChatMessage requireRunnableMessage(long messageId, long userId) {
        ChatMessage message = messageMapper.selectById(messageId);
        if (message == null || !ASSISTANT.equals(message.getRole()) || !COMPLETED.equals(message.getStatus())) {
            throw new ApiException(EXECUTION_NOT_FOUND, HttpStatus.NOT_FOUND, "可运行的助手消息不存在");
        }
        Conversation conversation = conversationMapper.selectOne(new LambdaQueryWrapper<Conversation>()
                .eq(Conversation::getId, message.getConversationId())
                .eq(Conversation::getUserId, userId));
        if (conversation == null) {
            throw new ApiException(EXECUTION_NOT_FOUND, HttpStatus.NOT_FOUND, "可运行的助手消息不存在");
        }
        return message;
    }

    private String trustedLanguage(String language) {
        return switch (language) {
            case JAVA -> JAVA;
            case PYTHON, PYTHON_ALIAS -> PYTHON;
            case JAVASCRIPT, JAVASCRIPT_ALIAS, NODE_ALIAS -> JAVASCRIPT;
            default -> throw new ApiException(CODE_INVALID, HttpStatus.BAD_REQUEST, "不支持该代码语言");
        };
    }

    private String limit(String output) {
        if (output == null || output.length() <= MAX_STORED_OUTPUT_CHARS) return output;
        return output.substring(0, MAX_STORED_OUTPUT_CHARS);
    }

    private String append(String original, String message) {
        return original == null || original.isBlank() ? message : limit(original + System.lineSeparator() + message);
    }

    private ExecutionView view(CodeExecution execution) {
        return new ExecutionView(execution.getId(), execution.getMessageId(), execution.getCodeBlockIndex(),
                execution.getLanguage(), execution.getStatus(), execution.getStdout(), execution.getStderr(),
                execution.getExitCode(), execution.getDurationMs(), execution.isTimedOut(), execution.getCreatedAt(),
                execution.getFinishedAt());
    }
}
