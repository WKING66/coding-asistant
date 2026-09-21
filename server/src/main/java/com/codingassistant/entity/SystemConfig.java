package com.codingassistant.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@TableName("system_config")
@Getter
@Setter
public class SystemConfig {
    @TableId(value = "config_key", type = IdType.INPUT)
    private String configKey;
    private String configValue;
    private boolean encrypted;
    private Long updatedBy;
    private LocalDateTime updatedAt;
}
