package com.codingassistant.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.codingassistant.common.ApiResponse;
import com.codingassistant.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "认证")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/email-code")
    @Operation(summary = "发送邮箱注册验证码",
            description = "仅向未注册邮箱发送六位验证码；验证码 5 分钟有效，同一邮箱 60 秒内不可重复发送，并受来源 IP 限流。")
    public ApiResponse<Void> sendRegistrationCode(@Valid @RequestBody EmailRequest request,
                                                   HttpServletRequest servletRequest) {
        authService.sendRegistrationCode(request.email(), servletRequest.getRemoteAddr());
        return ApiResponse.ok(null);
    }

    @PostMapping("/register")
    @Operation(summary = "邮箱验证码注册",
            description = "验证码通过后固定创建 USER 角色，并直接建立登录会话返回 Token。")
    public ApiResponse<AuthService.LoginResult> register(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.ok(authService.register(request.email(), request.password(), request.code()));
    }

    @PostMapping("/login")
    @Operation(summary = "邮箱密码登录", description = "登录只需要邮箱和密码，不校验邮箱验证码。")
    public ApiResponse<AuthService.LoginResult> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.ok(authService.login(request.email(), request.password()));
    }

    @GetMapping("/me")
    @Operation(summary = "获取当前用户", description = "根据 Bearer Token 返回当前用户及首次改密状态。",
            security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<AuthService.CurrentUser> me() {
        return ApiResponse.ok(authService.currentUser());
    }

    @PostMapping("/password")
    @Operation(summary = "修改当前用户密码", description = "必须提供当前密码；成功后清除初始管理员的首次改密标记。",
            security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<AuthService.CurrentUser> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        return ApiResponse.ok(authService.changePassword(request.currentPassword(), request.newPassword()));
    }

    @PostMapping("/logout")
    @Operation(summary = "退出登录", description = "使当前 Sa-Token 会话失效。",
            security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<Void> logout() {
        StpUtil.logout();
        return ApiResponse.ok(null);
    }

    public record EmailRequest(
            @Schema(description = "作为唯一账号的邮箱地址，服务端会转为小写", example = "user@example.com")
            @NotBlank(message = "邮箱不能为空")
            @Email(message = "邮箱格式不正确")
            @Size(max = 255, message = "邮箱长度不能超过 255 个字符")
            String email) {
    }

    public record RegisterRequest(
            @Schema(description = "已接收注册验证码的邮箱地址", example = "user@example.com")
            @NotBlank(message = "邮箱不能为空")
            @Email(message = "邮箱格式不正确")
            @Size(max = 255, message = "邮箱长度不能超过 255 个字符")
            String email,
            @Schema(description = "密码，按 UTF-8 编码后长度必须为 8 至 72 字节", format = "password")
            @NotBlank(message = "密码不能为空")
            String password,
            @Schema(description = "邮箱收到的六位数字验证码", example = "123456", pattern = "\\d{6}")
            @NotBlank(message = "验证码不能为空")
            @Pattern(regexp = "\\d{6}", message = "验证码必须为 6 位数字")
            String code) {
    }

    public record LoginRequest(
            @Schema(description = "邮箱账号", example = "user@example.com")
            @NotBlank(message = "邮箱不能为空")
            @Email(message = "邮箱格式不正确")
            @Size(max = 255, message = "邮箱长度不能超过 255 个字符")
            String email,
            @Schema(description = "账号密码", format = "password")
            @NotBlank(message = "密码不能为空")
            String password) {
    }

    public record ChangePasswordRequest(
            @Schema(description = "当前密码", format = "password")
            @NotBlank(message = "当前密码不能为空")
            String currentPassword,
            @Schema(description = "新密码，不能与当前密码相同，UTF-8 长度为 8 至 72 字节", format = "password")
            @NotBlank(message = "新密码不能为空")
            String newPassword) {
    }
}
