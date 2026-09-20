package com.codingassistant.common;

import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.exception.NotRoleException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import static com.codingassistant.common.BusinessConstants.ErrorCode.FORBIDDEN;
import static com.codingassistant.common.BusinessConstants.ErrorCode.INTERNAL_ERROR;
import static com.codingassistant.common.BusinessConstants.ErrorCode.UNAUTHORIZED;
import static com.codingassistant.common.BusinessConstants.ErrorCode.VALIDATION;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiResponse<Void>> handleApiException(ApiException exception, HttpServletRequest request) {
        // 业务失败记录错误码和 HTTP 状态即可，避免把请求体中的密码、验证码或密钥写入日志。
        logBusinessFailure(request, exception.getCode(), exception.getStatus(), exception.getMessage());
        return ResponseEntity.status(exception.getStatus())
                .body(ApiResponse.error(exception.getCode(), exception.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException exception,
                                                               HttpServletRequest request) {
        String message = exception.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(DefaultMessageSourceResolvable::getDefaultMessage)
                .orElse("请求参数不正确");
        logBusinessFailure(request, VALIDATION, HttpStatus.BAD_REQUEST, message);
        return ResponseEntity.badRequest().body(ApiResponse.error(VALIDATION, message));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraintViolation(ConstraintViolationException exception,
                                                                        HttpServletRequest request) {
        String message = exception.getConstraintViolations().stream()
                .findFirst()
                .map(ConstraintViolation::getMessage)
                .orElse("请求参数不正确");
        logBusinessFailure(request, VALIDATION, HttpStatus.BAD_REQUEST, message);
        return ResponseEntity.badRequest().body(ApiResponse.error(VALIDATION, message));
    }

    @ExceptionHandler(NotLoginException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotLogin(HttpServletRequest request) {
        logBusinessFailure(request, UNAUTHORIZED, HttpStatus.UNAUTHORIZED, "请先登录");
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiResponse.error(UNAUTHORIZED, "请先登录"));
    }

    @ExceptionHandler({NotRoleException.class, NotPermissionException.class})
    public ResponseEntity<ApiResponse<Void>> handleForbidden(HttpServletRequest request) {
        logBusinessFailure(request, FORBIDDEN, HttpStatus.FORBIDDEN, "无权访问");
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiResponse.error(FORBIDDEN, "无权访问"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception exception, HttpServletRequest request) {
        log.error("Unhandled API exception: method={}, path={}", request.getMethod(), request.getRequestURI(), exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error(INTERNAL_ERROR, "服务暂时不可用"));
    }

    private void logBusinessFailure(HttpServletRequest request, int code, HttpStatus status, String message) {
        log.warn("Business request failed: method={}, path={}, code={}, status={}, message={}",
                request.getMethod(), request.getRequestURI(), code, status.value(), message);
    }
}
