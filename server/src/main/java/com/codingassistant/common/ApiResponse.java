package com.codingassistant.common;

import io.swagger.v3.oas.annotations.media.Schema;

public record ApiResponse<T>(
        @Schema(description = "业务码；0 表示成功") int code,
        @Schema(description = "面向用户的结果说明") String message,
        @Schema(description = "业务数据；失败时为空") T data) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(0, "ok", data);
    }

    public static ApiResponse<Void> error(int code, String message) {
        return new ApiResponse<>(code, message, null);
    }
}
