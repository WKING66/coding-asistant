package com.codingassistant.service;

import com.codingassistant.common.BusinessConstants;
import com.codingassistant.entity.AppUser;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.List;

public interface UserAdminService {
    /** 使用 MyBatis-Plus 分页查询用户。 */
    UserPage list(int page, int pageSize, String rawKeyword);
    /** 创建必须在首次登录后修改密码的管理员。 */
    UserSummary createAdmin(String rawEmail, String password);
    /** 启用或禁用普通用户，并在禁用时注销其现有会话。 */
    UserSummary updateStatus(long id, String status);

    record UserPage(
            @Schema(description = "当前页用户") List<UserSummary> items,
            @Schema(description = "符合条件的用户总数") long total,
            @Schema(description = "当前页码") int page,
            @Schema(description = "每页数量") int pageSize) {}

    record UserSummary(
                       @Schema(description = "用户 ID") Long id,
                       @Schema(description = "邮箱账号") String email,
                       @Schema(description = "角色", allowableValues = {BusinessConstants.UserRole.USER, BusinessConstants.UserRole.ADMIN}) String role,
                       @Schema(description = "账号状态", allowableValues = {BusinessConstants.UserStatus.ACTIVE, BusinessConstants.UserStatus.DISABLED}) String status,
                       @Schema(description = "是否必须修改初始密码") boolean mustChangePassword,
                       @Schema(description = "创建时间") LocalDateTime createdAt) {
        public static UserSummary from(AppUser user) {
            return new UserSummary(user.getId(), user.getEmail(), user.getRole(), user.getStatus(),
                    user.isMustChangePassword(), user.getCreatedAt());
        }
    }
}
