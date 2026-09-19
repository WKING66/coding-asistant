package com.codingassistant.user;

import com.codingassistant.common.ApiResponse;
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
public class UserAdminController {

    private final UserAdminService userAdminService;

    public UserAdminController(UserAdminService userAdminService) {
        this.userAdminService = userAdminService;
    }

    @GetMapping
    public ApiResponse<UserAdminService.UserPage> list(
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize,
            @RequestParam(defaultValue = "") @Size(max = 255) String keyword) {
        return ApiResponse.ok(userAdminService.list(page, pageSize, keyword));
    }

    @PostMapping("/admins")
    public ApiResponse<UserAdminService.UserSummary> createAdmin(@Valid @RequestBody CreateAdminRequest request) {
        return ApiResponse.ok(userAdminService.createAdmin(request.email(), request.password()));
    }

    @PatchMapping("/{id}/status")
    public ApiResponse<UserAdminService.UserSummary> updateStatus(@PathVariable @Min(1) long id,
                                                                  @Valid @RequestBody StatusRequest request) {
        return ApiResponse.ok(userAdminService.updateStatus(id, request.status()));
    }

    public record CreateAdminRequest(
            @NotBlank @Email @Size(max = 255) String email,
            @NotBlank String password) {
    }

    public record StatusRequest(
            @NotBlank @Pattern(regexp = "ACTIVE|DISABLED", message = "用户状态不正确") String status) {
    }
}
