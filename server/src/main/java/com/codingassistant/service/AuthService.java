package com.codingassistant.service;

import com.codingassistant.entity.AppUser;

public interface AuthService {
    void sendRegistrationCode(String rawEmail, String sourceIp);
    LoginResult register(String rawEmail, String password, String code);
    LoginResult login(String rawEmail, String password);
    CurrentUser currentUser();
    CurrentUser changePassword(String currentPassword, String newPassword);
    String role(long userId);

    record CurrentUser(Long id, String email, String role, boolean mustChangePassword) {
        public static CurrentUser from(AppUser user) {
            return new CurrentUser(user.getId(), user.getEmail(), user.getRole(), user.isMustChangePassword());
        }
    }

    record LoginResult(String token, CurrentUser user) {}
}
