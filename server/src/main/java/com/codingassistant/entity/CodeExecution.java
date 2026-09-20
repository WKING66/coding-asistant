package com.codingassistant.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@TableName("code_execution")
public class CodeExecution {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long messageId;
    private Integer codeBlockIndex;
    private String language;
    private String status;
    private String stdout;
    private String stderr;
    private Integer exitCode;
    private Long durationMs;
    private boolean timedOut;
    private LocalDateTime createdAt;
    private LocalDateTime finishedAt;
}
