package com.codingassistant.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@TableName("model_provider")
@Getter
@Setter
public class ModelProvider {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private String providerType;
    private String baseUrl;
    private String apiKeyCiphertext;
    private boolean enabled;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

}
