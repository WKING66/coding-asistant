package com.codingassistant.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

@TableName("model_config")
@Getter
@Setter
public class ModelConfig {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long providerId;
    private String modelName;
    private String displayName;
    private Double temperature;
    private Integer maxOutputTokens;
    private Integer connectTimeoutSeconds;
    private Integer readTimeoutSeconds;
    private boolean enabled;
    @TableField("is_default")
    private boolean defaultModel;

}
