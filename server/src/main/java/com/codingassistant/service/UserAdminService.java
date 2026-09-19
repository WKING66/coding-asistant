package com.codingassistant.service;

import com.codingassistant.entity.AppUser;

import java.time.LocalDateTime;
import java.util.List;

public interface UserAdminService {
    /** 使用 MyBatis-Plus 分页查询用户。 */
    UserPage list(int page, int pageSize, String rawKeyword);
    /** 创建必须在首次登录后修改密码的管理员。 */
    UserSummary createAdmin(String rawEmail, String password);
    /** 启用或禁用普通用户，并在禁用时注销其现有会话。 */
    UserSummary updateStatus(long id, String status);

    record UserPage(List<UserSummary> items, long total, int page, int pageSize) {}

    record UserSummary(Long id, String email, String role, String status,
                       boolean mustChangePassword, LocalDateTime createdAt) {
        public static UserSummary from(AppUser user) {
            return new UserSummary(user.getId(), user.getEmail(), user.getRole(), user.getStatus(),
                    user.isMustChangePassword(), user.getCreatedAt());
        }
    }
}
