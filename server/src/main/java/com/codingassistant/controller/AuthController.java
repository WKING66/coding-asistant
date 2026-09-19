package com.codingassistant.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.codingassistant.common.ApiResponse;
import com.codingassistant.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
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
    @Operation(summary = "发送邮箱注册验证码")
    public ApiResponse<Void> sendRegistrationCode(@Valid @RequestBody EmailRequest request,
                                                   HttpServletRequest servletRequest) {
        authService.sendRegistrationCode(request.email(), servletRequest.getRemoteAddr());
        return ApiResponse.ok(null);
    }

    @PostMapping("/register")
    @Operation(summary = "邮箱验证码注册")
    public ApiResponse<AuthService.LoginResult> register(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.ok(authService.register(request.email(), request.password(), request.code()));
    }

    @PostMapping("/login")
    @Operation(summary = "邮箱密码登录")
    public ApiResponse<AuthService.LoginResult> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.ok(authService.login(request.email(), request.password()));
    }

    @GetMapping("/me")
    @Operation(summary = "获取当前用户", security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<AuthService.CurrentUser> me() {
        return ApiResponse.ok(authService.currentUser());
    }

    @PostMapping("/password")
    @Operation(summary = "修改当前用户密码", security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<AuthService.CurrentUser> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        return ApiResponse.ok(authService.changePassword(request.currentPassword(), request.newPassword()));
    }

    @PostMapping("/logout")
    @Operation(summary = "退出登录", security = @SecurityRequirement(name = "bearerAuth"))
    public ApiResponse<Void> logout() {
        StpUtil.logout();
        return ApiResponse.ok(null);
    }

    public record EmailRequest(
            @NotBlank(message = "邮箱不能为空")
            @Email(message = "邮箱格式不正确")
            @Size(max = 255, message = "邮箱长度不能超过 255 个字符")
            String email) {
    }

    public record RegisterRequest(
            @NotBlank(message = "邮箱不能为空")
            @Email(message = "邮箱格式不正确")
            @Size(max = 255, message = "邮箱长度不能超过 255 个字符")
            String email,
            @NotBlank(message = "密码不能为空")
            String password,
            @NotBlank(message = "验证码不能为空")
            @Pattern(regexp = "\\d{6}", message = "验证码必须为 6 位数字")
            String code) {
    }

    public record LoginRequest(
            @NotBlank(message = "邮箱不能为空")
            @Email(message = "邮箱格式不正确")
            @Size(max = 255, message = "邮箱长度不能超过 255 个字符")
            String email,
            @NotBlank(message = "密码不能为空")
            String password) {
    }

    public record ChangePasswordRequest(
            @NotBlank(message = "当前密码不能为空")
            String currentPassword,
            @NotBlank(message = "新密码不能为空")
            String newPassword) {
    }
}
