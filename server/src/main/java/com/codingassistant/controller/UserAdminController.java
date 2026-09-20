package com.codingassistant.controller;

import com.codingassistant.common.BusinessConstants;
import com.codingassistant.common.ApiResponse;
import com.codingassistant.service.UserAdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/admin/users")
@Tag(name = "管理员－用户管理")
@SecurityRequirement(name = "bearerAuth")
public class UserAdminController {

    private final UserAdminService userAdminService;

    public UserAdminController(UserAdminService userAdminService) {
        this.userAdminService = userAdminService;
    }

    @GetMapping
    @Operation(summary = "分页查询用户", description = "按创建时间倒序返回用户；keyword 按规范化后的邮箱模糊匹配。")
    public ApiResponse<UserAdminService.UserPage> list(
            @Parameter(description = "页码，从 1 开始", example = "1")
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @Parameter(description = "每页数量，范围 1 至 100", example = "20")
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize,
            @Parameter(description = "邮箱关键字；留空查询全部", example = "example.com")
            @RequestParam(defaultValue = "") @Size(max = 255) String keyword) {
        return ApiResponse.ok(userAdminService.list(page, pageSize, keyword));
    }

    @PostMapping("/admins")
    @Operation(summary = "创建管理员", description = "只能由现有管理员创建；新管理员首次登录后必须修改初始密码。")
    public ApiResponse<UserAdminService.UserSummary> createAdmin(@Valid @RequestBody CreateAdminRequest request) {
        return ApiResponse.ok(userAdminService.createAdmin(request.email(), request.password()));
    }

    @PatchMapping("/{id}/status")
    @Operation(summary = "启用或禁用普通用户",
            description = "仅允许修改 USER；禁用后立即注销该用户的现有会话。")
    public ApiResponse<UserAdminService.UserSummary> updateStatus(
                                                                  @Parameter(description = "普通用户 ID", example = "12")
                                                                  @PathVariable @Min(1) long id,
                                                                  @Valid @RequestBody StatusRequest request) {
        return ApiResponse.ok(userAdminService.updateStatus(id, request.status()));
    }

    public record CreateAdminRequest(
            @Schema(description = "新管理员邮箱", example = "admin@example.com")
            @NotBlank @Email @Size(max = 255) String email,
            @Schema(description = "初始密码，UTF-8 长度为 8 至 72 字节", format = "password")
            @NotBlank String password) {
    }

    public record StatusRequest(
            @Schema(description = "目标状态", allowableValues = {BusinessConstants.UserStatus.ACTIVE, BusinessConstants.UserStatus.DISABLED}, example = BusinessConstants.UserStatus.DISABLED)
            @NotBlank @Pattern(regexp = "ACTIVE|DISABLED", message = "用户状态不正确") String status) {
    }
}
