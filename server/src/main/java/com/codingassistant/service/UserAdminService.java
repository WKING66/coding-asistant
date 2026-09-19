package com.codingassistant.service;

import com.codingassistant.entity.AppUser;

import java.time.LocalDateTime;
import java.util.List;

public interface UserAdminService {
    UserPage list(int page, int pageSize, String rawKeyword);
    UserSummary createAdmin(String rawEmail, String password);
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
