package com.codingassistant.config;

import cn.dev33.satoken.stp.StpInterface;
import com.codingassistant.service.AuthService;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class UserRoleProvider implements StpInterface {

    private final AuthService authService;

    public UserRoleProvider(AuthService authService) {
        this.authService = authService;
    }

    @Override
    public List<String> getPermissionList(Object loginId, String loginType) {
        return List.of();
    }

    @Override
    public List<String> getRoleList(Object loginId, String loginType) {
        String role = authService.role(Long.parseLong(loginId.toString()));
        return role == null ? List.of() : List.of(role);
    }
}
