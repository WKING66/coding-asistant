package com.codingassistant.service;

import com.codingassistant.common.BusinessConstants;
import com.codingassistant.entity.AppUser;
import io.swagger.v3.oas.annotations.media.Schema;

public interface AuthService {
    /** 校验邮箱和来源 IP 的频率限制后发送注册验证码。 */
    void sendRegistrationCode(String rawEmail, String sourceIp);
    /** 验证邮箱验证码并创建普通用户。 */
    LoginResult register(String rawEmail, String password, String code);
    /** 使用邮箱和密码建立 Sa-Token 会话。 */
    LoginResult login(String rawEmail, String password);
    /** 查询当前登录用户。 */
    CurrentUser currentUser();
    /** 校验当前密码后修改密码并清除首次改密标记。 */
    CurrentUser changePassword(String currentPassword, String newPassword);
    /** 为 Sa-Token 权限检查查询用户角色。 */
    String role(long userId);

    record CurrentUser(
            @Schema(description = "用户 ID", example = "1") Long id,
            @Schema(description = "邮箱账号", example = "user@example.com") String email,
            @Schema(description = "用户角色", allowableValues = {BusinessConstants.UserRole.USER, BusinessConstants.UserRole.ADMIN}) String role,
            @Schema(description = "是否必须先修改初始密码") boolean mustChangePassword) {
        public static CurrentUser from(AppUser user) {
            return new CurrentUser(user.getId(), user.getEmail(), user.getRole(), user.isMustChangePassword());
        }
    }

    record LoginResult(
            @Schema(description = "用于 Authorization Bearer 的 Sa-Token") String token,
            @Schema(description = "当前登录用户") CurrentUser user) {}
}
