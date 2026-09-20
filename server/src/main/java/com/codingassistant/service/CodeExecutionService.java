package com.codingassistant.service;

import com.codingassistant.common.BusinessConstants;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.List;

import static com.codingassistant.common.BusinessConstants.CodeLanguage.JAVA;
import static com.codingassistant.common.BusinessConstants.CodeLanguage.JAVASCRIPT;
import static com.codingassistant.common.BusinessConstants.CodeLanguage.PYTHON;

public interface CodeExecutionService {

    /** 校验消息归属后，从持久化 Markdown 中提取原始代码并执行。 */
    ExecutionView execute(long messageId, int codeBlockIndex);

    /** 只返回当前用户的运行记录。 */
    ExecutionView get(long executionId);

    /** 查询当前用户指定会话的全部运行记录。 */
    List<ExecutionView> listForConversation(long conversationId);

    record ExecutionView(
            @Schema(description = "运行记录 ID") Long id,
            @Schema(description = "助手消息 ID") Long messageId,
            @Schema(description = "代码块序号，从 0 开始") Integer codeBlockIndex,
            @Schema(description = "服务端识别的语言", allowableValues = {JAVA, PYTHON, JAVASCRIPT}) String language,
            @Schema(description = "运行状态", allowableValues = {BusinessConstants.ExecutionStatus.RUNNING, BusinessConstants.ExecutionStatus.SUCCEEDED, BusinessConstants.ExecutionStatus.FAILED, BusinessConstants.ExecutionStatus.TIMED_OUT}) String status,
            @Schema(description = "标准输出") String stdout,
            @Schema(description = "标准错误") String stderr,
            @Schema(description = "进程退出码；超时时可为空") Integer exitCode,
            @Schema(description = "执行耗时，毫秒") Long durationMs,
            @Schema(description = "是否超时") boolean timedOut,
            @Schema(description = "创建时间") LocalDateTime createdAt,
            @Schema(description = "结束时间") LocalDateTime finishedAt) {
    }
}
